# WhatsApp Cloud API setup

This service sends the seller's new-order notification through WhatsApp Cloud API when the store's
`shop_specs.contact_method` is `whatsapp`. The notification is triggered by `order.placed` messages
consumed from the RabbitMQ queue `seller.notify`. Nothing in this repository creates orders,
accounts, or `shop_specs`; those remain owned by `fes-order-api` and `fes-account-api`.

## Required environment variables

The service validates these variables at startup and fails fast, with the invalid variable name in
the pod logs, when any value is missing or malformed. Do not commit their values to the repository.

| Variable | Purpose |
| --- | --- |
| `WHATSAPP_API_BASE_URL` | Absolute `http(s)` base URL of the Cloud API, for example `https://graph.facebook.com/v21.0`. |
| `WHATSAPP_PHONE_NUMBER_ID` | ID of the approved sender phone number in WhatsApp Business Manager. |
| `WHATSAPP_ACCESS_TOKEN` | Bearer token used in `Authorization` for every Cloud API request. Never logged. |
| `WHATSAPP_TEMPLATE_NAME` | Name of the approved message template. |
| `WHATSAPP_TEMPLATE_LANGUAGE` | Language code of the approved template, for example `es`. |
| `ACCOUNT_API_BASE_URL` | Base URL of `fes-account-api`, used to read `shop_specs` for the event tenant. |
| `PUBLIC_STORE_BASE_URL` | Public store base URL used to build `{base}/pedidos/{orderId}`. |

## 1. Create the Meta app and WABA

1. In Meta for Developers, create or select the business app that will own the WhatsApp sender.
2. Add the WhatsApp product and connect it to the WhatsApp Business Account (WABA) that represents
   Friendly E-Shop.
3. Complete business verification and display-name review for the WABA when Meta requires it.
4. Under WhatsApp > API Setup, collect the **Phone number ID** of the sender number and set it as
   `WHATSAPP_PHONE_NUMBER_ID`. Use the numeric ID, not the phone number itself.
5. Set `WHATSAPP_API_BASE_URL` to the Graph API base URL for the WABA version in use (for example
   `https://graph.facebook.com/v21.0`).

The sender number must be registered and able to send template messages to the seller phone stored
in `shop_specs.whatsapp_phone` (E.164 format, for example `+573001234567`).

## 2. Generate and handle the access token

1. Create a system user for the WABA with access to the app and the WhatsApp Business Account.
2. Assign the WhatsApp messaging permissions needed to send templates (`whatsapp_business_messaging`
   and `whatsapp_business_management`) to the system user.
3. Generate a system-user token and set it as `WHATSAPP_ACCESS_TOKEN` through the deployment secret
   mechanism owned by `fes-infra`.
4. Keep the token out of source control, logs, tickets, and shell history. The service never logs
   the token and does not expose it in error messages.

## 3. Create and approve the order template

Create one approved template in WhatsApp Business Manager and reference its name and language with
`WHATSAPP_TEMPLATE_NAME` and `WHATSAPP_TEMPLATE_LANGUAGE`.

The service sends the template with a single body component containing two text parameters in this
exact order:

| Parameter | Value |
| --- | --- |
| `{{1}}` | Visible order number with `#` prefix, for example `#123456`. |
| `{{2}}` | Order URL `{PUBLIC_STORE_BASE_URL}/pedidos/{orderId}`. |

The approved template must have both variables in its body and/or a dynamic URL button:

- Body example: `Tienes un nuevo pedido {{1}}. Puedes verlo en {{2}}`.
- If a URL button is used, configure a dynamic URL suffix whose variable is `{{2}}` and point the
  static part to the public store order view.

The payload sent by the service is a `template` message with
`template.name = WHATSAPP_TEMPLATE_NAME`, `template.language.code = WHATSAPP_TEMPLATE_LANGUAGE`,
and `template.components[0]` of type `body` with the two text parameters in the order above.

## 4. Verify the integration

1. Publish an `order.placed` message to `seller.notify` for a store whose `contact_method` is
   `whatsapp` and whose `whatsapp_phone` is a valid E.164 number.
2. Confirm in the pod logs that the message was consumed without a transient error and check the
   `notifications` database: the `deliveries` row for the message `message_id` must have channel
   `WHATSAPP` and status `SENT`.
3. Confirm that the seller phone received the approved template with `{{1}}` equal to `#xxxxxx`
   and `{{2}}` equal to the order URL.
4. Re-publish the same `message_id` and confirm that no second WhatsApp message is sent and no new
   delivery is created.
5. Simulate a transient WhatsApp failure and confirm retries through `seller.notify.retry` up to 5
   attempts and then movement to `seller.notify.dlq`. A store with an invalid phone, unknown
   `contact_method`, or a 404 from `fes-account-api` must record a `FAILED` attempt and move directly
   to `seller.notify.dlq`.
6. Restart the service with each required variable missing or malformed and confirm that the pod
   fails to start with an error naming the invalid variable.

## Email channel

The `EMAIL` channel does not need manual setup here and does not reuse WhatsApp configuration. It
reuses the existing SMTP adapter and the existing `SMTP_*` configuration
(`SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM`, `SMTP_FROM_NAME`,
`SMTP_STARTTLS`) without new secrets or additional manual steps. The email is a simple message with
subject `Nuevo pedido #xxxxxx` and a body containing the order number and the order URL.
