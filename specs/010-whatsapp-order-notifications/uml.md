# UML 010 — Notificación automática del pedido al vendedor por WhatsApp o email

El flujo principal muestra el consumo asíncrono desde RabbitMQ `seller.notify`, el filtrado por
`eventType == "order.placed"`, la consulta de `shop_specs` en `fes-account-api`, la resolución del
método de contacto, la idempotencia por `messageId` en la tabla `deliveries` de la base
`notifications`, el envío real por WhatsApp Cloud API o por el SMTP existente, y los caminos de
mensaje ignorado, inválido, duplicado, intento fallido con DLQ directo, reintento y DLQ agotado. No
hay endpoints HTTP nuevos; la topología RabbitMQ y Kafka existente no se declara ni se modifica.

## Secuencia del flujo principal

```mermaid
sequenceDiagram
  participant OrderApi as fes-order-api
  participant Exchange as RabbitMQ orders (routing key seller.notify)
  participant Queue as Cola seller.notify
  participant Listener as SellerNotificationListener
  participant Codec as OrderPlacedMessageCodec
  participant Service as SellerNotificationService
  participant DB as PostgreSQL notifications (deliveries)
  participant AccountApi as fes-account-api
  participant Resolver as ShopContactResolver
  participant WA as WhatsAppCloudApiClient
  participant WAAPI as WhatsApp Cloud API
  participant Renderer as OrderPlacedEmailRenderer
  participant Sender as EmailSender (SmtpEmailSender)
  participant SMTP as Servidor SMTP existente
  participant Retry as seller.notify.retry
  participant DLQ as seller.notify.dlq

  OrderApi->>Exchange: publica OrderPlacedMessage {eventId, eventType, occurredAt, orderId, tenantId, items, totalsByCurrency, orderNumber} (+ total/currency solo si es moneda única)
  Exchange->>Queue: entrega mensaje (ACK manual)
  Queue->>Listener: onSellerNotification(message, channel)

  Listener->>Service: process(messageIdHeader, body)
  Service->>Codec: decode(body)
  alt JSON inválido o falta orderId/tenantId/orderNumber o messageId
    Codec-->>Service: InvalidSellerNotificationException
    Service-->>Listener: excepción
    Listener->>DLQ: deadLetterPublisher.moveToDeadLetter(message)
    Listener->>Queue: basicAck(original)
  else eventType != "order.placed"
    Codec-->>Service: Optional.empty()
    Service-->>Listener: IGNORED (sin registrar entrega)
    Listener->>Queue: basicAck(original)
  else eventType == "order.placed"
    Codec-->>Service: OrderPlacedMessage (orderNumber normalizado #xxxxxx)
    Service->>DB: existsByMessageId(messageId)
    alt messageId ya registrado
      DB-->>Service: true
      Service-->>Listener: DUPLICATE
      Listener->>Queue: basicAck(original)
    else messageId nuevo
      Service->>AccountApi: GET {ACCOUNT_API_BASE_URL}/accounts/shop-specs/by-account/{tenantId}
      alt 404
        AccountApi-->>Service: 404
        Service->>DB: insertIfAbsent(messageId, orderId, tenantId, UNKNOWN, FAILED)
        Service-->>Listener: CONTACT_UNAVAILABLE
        Listener->>DLQ: moveToDeadLetter(message)
        Listener->>Queue: basicAck(original)
      else 5xx, timeout o error de red
        AccountApi-->>Service: error transitorio
        Service->>DB: rollback (sin Delivery SENT)
        Service-->>Listener: RuntimeException
        Listener->>Listener: attempt = RetryAttempts.currentAttempt(message)
        alt attempt < 5
          Listener->>Retry: moveToRetry(message)
          Retry-->>Queue: vuelve según TTL de fes-infra
          Listener->>Queue: basicAck(original)
        else attempt >= 5
          Listener->>DLQ: moveToDeadLetter(message)
          Listener->>Queue: basicAck(original)
        end
      else 200 objeto único {id, shopId, whatsappPhone, contactEmail, contactMethod}
        AccountApi-->>Service: ShopSpec
        Service->>Resolver: resolve(spec)
        alt contactMethod inválido, dato requerido nulo/vacío o valor inválido
          Resolver-->>Service: no disponible (canal conocido o UNKNOWN)
          Service->>DB: insertIfAbsent(messageId, orderId, tenantId, canal/UNKNOWN, FAILED)
          Service-->>Listener: CONTACT_UNAVAILABLE
          Listener->>DLQ: moveToDeadLetter(message)
          Listener->>Queue: basicAck(original)
        else contacto resuelto (WHATSAPP phone E.164 o EMAIL email)
          Resolver-->>Service: ResolvedContact(channel, recipient)
          Service->>DB: insertIfAbsent(messageId, orderId, tenantId, channel, SENT)
          alt insert = 0 (duplicado concurrente)
            DB-->>Service: 0
            Service-->>Listener: DUPLICATE
            Listener->>Queue: basicAck(original)
          else insert = 1
            DB-->>Service: 1 (fila sin commit)
            alt channel == WHATSAPP
              Service->>WA: sendTemplate(phone, templateName, language, "#xxxxxx", url)
              WA->>WAAPI: POST {WHATSAPP_API_BASE_URL}/{WHATSAPP_PHONE_NUMBER_ID}/messages (Bearer token)
              alt 2xx
                WAAPI-->>WA: aceptado
                WA-->>Service: retorno
                Service->>DB: commit Delivery WHATSAPP SENT
                Service-->>Listener: DELIVERED
                Listener->>Queue: basicAck(original)
              else no 2xx / error de red
                WAAPI-->>WA: error
                WA-->>Service: RuntimeException transitoria
                Service->>DB: rollback (no queda Delivery SENT)
                Service-->>Listener: excepción
                Listener->>Listener: attempt = RetryAttempts.currentAttempt(message)
                alt attempt < 5
                  Listener->>Retry: moveToRetry(message)
                  Retry-->>Queue: vuelve según TTL de fes-infra
                  Listener->>Queue: basicAck(original)
                else attempt >= 5
                  Listener->>DLQ: moveToDeadLetter(message)
                  Listener->>Queue: basicAck(original)
                end
              end
            else channel == EMAIL
              Service->>Renderer: render(to, "#xxxxxx", url)
              Renderer-->>Service: EmailMessage(asunto "Nuevo pedido #xxxxxx", cuerpo con número y URL)
              Service->>Sender: send(EmailMessage)
              Sender->>SMTP: SMTP con configuración existente SMTP_*
              alt SMTP acepta
                SMTP-->>Sender: OK
                Sender-->>Service: retorno
                Service->>DB: commit Delivery EMAIL SENT
                Service-->>Listener: DELIVERED
                Listener->>Queue: basicAck(original)
              else SMTP rechaza o no disponible
                SMTP-->>Sender: MailException
                Sender-->>Service: RuntimeException
                Service->>DB: rollback (no queda Delivery SENT)
                Service-->>Listener: excepción
                Listener->>Listener: attempt = RetryAttempts.currentAttempt(message)
                alt attempt < 5
                  Listener->>Retry: moveToRetry(message)
                  Retry-->>Queue: vuelve según TTL de fes-infra
                  Listener->>Queue: basicAck(original)
                else attempt >= 5
                  Listener->>DLQ: moveToDeadLetter(message)
                  Listener->>Queue: basicAck(original)
                end
              end
            end
          end
        end
      end
    end
  end

  opt falla publicación en seller.notify.retry o seller.notify.dlq
    Listener->>Queue: basicNack(requeue=true)
  end
```

## Estructura Layered

```mermaid
classDiagram
  namespace config {
    class NotificationProperties {
      +String apiBaseUrl
      +String phoneNumberId
      +String accessToken
      +String templateName
      +String templateLanguage
      +String accountApiBaseUrl
      +String publicStoreBaseUrl
      +validate() void
    }
    class NotificationClientConfig {
      +accountShopSpecsClient() AccountShopSpecsClient
      +whatsAppCloudApiClient() WhatsAppCloudApiClient
    }
    class SmtpProperties
    class SmtpMailConfig
  }

  namespace messaging_rabbit {
    class SellerNotificationListener {
      +onSellerNotification(Message, Channel) void
    }
    class OrderPlacedMessageCodec {
      +decode(String body) Optional~OrderPlacedMessage~
    }
    class CurrencyTotal {
      +String currency
      +BigDecimal total
    }
    class OrderPlacedMessage {
      +String eventId
      +String eventType
      +String occurredAt
      +UUID orderId
      +UUID tenantId
      +Object items
      +List~CurrencyTotal~ totalsByCurrency
      +BigDecimal total
      +String currency
      +String orderNumber
    }
    class RetryAttempts {
      +currentAttempt(Message) int
    }
    class DeadLetterPublisher {
      +moveToRetry(Message) void
      +moveToDeadLetter(Message) void
    }
  }

  namespace client {
    class AccountShopSpecsClient {
      +findByAccountId(UUID accountId) ShopSpec
    }
    class ShopSpec {
      +String id
      +String shopId
      +String whatsappPhone
      +String contactEmail
      +String contactMethod
    }
    class WhatsAppCloudApiClient {
      +sendTemplate(String phone, String templateName, String language, String orderNumber, String url) void
    }
    class EmailSender {
      <<interface>>
      +send(EmailMessage) void
    }
    class EmailMessage {
      +String to
      +String subject
      +String body
    }
  }

  namespace service {
    class SellerNotificationService {
      +process(String messageIdHeader, String body) NotificationOutcome
    }
    class ShopContactResolver {
      +resolve(ShopSpec spec) ContactResolution
    }
    class OrderPlacedEmailRenderer {
      +render(String to, String orderNumber, String url) EmailMessage
    }
    class NotificationOutcome {
      <<enumeration>>
      DELIVERED
      DUPLICATE
      IGNORED
      CONTACT_UNAVAILABLE
    }
    class DeliveryChannel {
      <<enumeration>>
      WHATSAPP
      EMAIL
      UNKNOWN
    }
    class ContactResolution {
      +boolean available
      +DeliveryChannel channel
      +String recipient
    }
  }

  namespace repository_model {
    class DeliveryRepository {
      +existsByMessageId(String) boolean
      +insertIfAbsent(String, UUID, UUID, String, String) int
    }
    class Delivery {
      +String messageId
      +UUID orderId
      +UUID tenantId
      +String channel
      +String status
      +Instant createdAt
    }
  }

  namespace exception {
    class InvalidSellerNotificationException
    class ShopSpecsNotFoundException
  }

  SellerNotificationListener --> SellerNotificationService
  SellerNotificationListener --> RetryAttempts
  SellerNotificationListener --> DeadLetterPublisher
  SellerNotificationListener ..> InvalidSellerNotificationException

  SellerNotificationService --> OrderPlacedMessageCodec
  SellerNotificationService --> DeliveryRepository
  SellerNotificationService --> AccountShopSpecsClient
  SellerNotificationService --> ShopContactResolver
  SellerNotificationService --> WhatsAppCloudApiClient
  SellerNotificationService --> OrderPlacedEmailRenderer
  SellerNotificationService --> EmailSender
  SellerNotificationService ..> NotificationOutcome
  SellerNotificationService ..> DeliveryChannel

  OrderPlacedMessageCodec ..> OrderPlacedMessage
  OrderPlacedMessageCodec ..> InvalidSellerNotificationException
  AccountShopSpecsClient ..> ShopSpec
  AccountShopSpecsClient ..> ShopSpecsNotFoundException
  AccountShopSpecsClient --> NotificationProperties
  WhatsAppCloudApiClient --> NotificationProperties
  ShopContactResolver ..> ShopSpec
  ShopContactResolver ..> ContactResolution
  ShopContactResolver ..> DeliveryChannel
  OrderPlacedEmailRenderer ..> EmailMessage
  DeliveryRepository --> Delivery
  NotificationClientConfig ..> NotificationProperties
  NotificationClientConfig ..> AccountShopSpecsClient
  NotificationClientConfig ..> WhatsAppCloudApiClient
  SmtpMailConfig ..> SmtpProperties
```

## Notas de contrato y configuración

- Endpoint consumido: `GET {ACCOUNT_API_BASE_URL}/accounts/shop-specs/by-account/{accountId}`
  devuelve un único objeto `{id, shopId, whatsappPhone, contactEmail, contactMethod}` (una fila
  `shop_specs` por tienda con `id`, `shop_id`, `whatsapp_phone`, `contact_email`, `contact_method`).
  El canal se elige con `contactMethod`: `whatsapp` envía al `whatsappPhone` (E.164) y `email` envía
  a `contactEmail`. La fila inicial de la tienda tiene `contact_email` = email del vendedor,
  `contact_method` = `email` y `whatsapp_phone` = `null`.
- Contrato `OrderPlacedMessage`: incluye `orderNumber` (6 dígitos visibles) y `totalsByCurrency`
  (`[{currency,total}]`) además de `eventId`, `eventType`, `occurredAt`, `orderId`, `tenantId` e
  `items`; `total` y `currency` legados solo aparecen en pedidos de una única moneda.
- Plantilla WhatsApp: variables en orden `{{1}}` = `orderNumber` visible `#xxxxxx` y `{{2}}` =
  `{PUBLIC_STORE_BASE_URL}/pedidos/{orderId}`. El cliente hace
  `POST {WHATSAPP_API_BASE_URL}/{WHATSAPP_PHONE_NUMBER_ID}/messages` con
  `Authorization: Bearer {WHATSAPP_ACCESS_TOKEN}` y `template.name`/`template.language.code` desde
  `WHATSAPP_TEMPLATE_NAME`/`WHATSAPP_TEMPLATE_LANGUAGE`.
- Email del pedido: reutiliza `EmailSender` (`SmtpEmailSender`) y `SMTP_*` existentes; asunto
  `Nuevo pedido #xxxxxx` y cuerpo con número de pedido y URL del pedido.
- Persistencia: `deliveries` en la base `notifications` con `message_id` PK, `channel`
  (`WHATSAPP`/`EMAIL` en envío aceptado; `UNKNOWN` o canal conocido en intento fallido) y `status`
  (`SENT`/`FAILED`). No hay migración nueva.
- Arranque fail-fast: `NotificationProperties` valida al iniciar `WHATSAPP_API_BASE_URL`,
  `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_TEMPLATE_NAME`,
  `WHATSAPP_TEMPLATE_LANGUAGE`, `ACCOUNT_API_BASE_URL` y `PUBLIC_STORE_BASE_URL`; si falta o es
  inválida alguna, el contexto no arranca y el error queda visible en el pod.
- `LoggingOutOfBandSender`, `OutOfBandSender` y `OutOfBandNotification` se retiran al reemplazar la
  entrega `OUT_OF_BAND` de `order.placed` por el envío real; no se duplica la notificación.
