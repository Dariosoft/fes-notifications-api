# UML 008 — Emails transaccionales de cuenta por RabbitMQ

El flujo principal muestra el consumo asíncrono desde RabbitMQ, la validación, la idempotencia por
`messageId` en la base `notifications`, el envío por el puerto `EmailSender` y los caminos de
mensaje inválido, duplicado, reintento y DLQ. No existe endpoint HTTP `POST /notifications/emails`;
la topología `accounts` / `account.email` / `account.email.retry` / `account.email.dlq` pertenece a
`fes-infra` y no se declara en el servicio.

## Secuencia del flujo principal

```mermaid
sequenceDiagram
  participant AccountApi as fes-account-api
  participant Exchange as RabbitMQ accounts (routing key account.email)
  participant Queue as Cola account.email
  participant Listener as AccountEmailListener
  participant Service as AccountEmailService
  participant Codec as AccountEmailMessageCodec
  participant DB as PostgreSQL notifications
  participant Renderer as AccountEmailTemplateRenderer
  participant Sender as EmailSender
  participant SMTP as Servidor SMTP
  participant Retry as account.email.retry (TTL 30 s)
  participant DLQ as account.email.dlq

  AccountApi->>Exchange: publica JSON {messageId, template, to, variables{actionUrl, expiresInMinutes, recipientName}}
  Exchange->>Queue: binding/routing key account.email
  Queue->>Listener: entrega mensaje (ACK manual)
  Listener->>Service: process(body)

  Service->>Codec: decode(body)
  alt mensaje inválido
    Codec-->>Service: InvalidAccountEmailMessageException
    Service-->>Listener: excepción
    Listener->>DLQ: moveAccountEmailToDeadLetter(message)
    Listener->>Queue: basicAck(original)
  else mensaje válido
    Codec-->>Service: AccountEmailMessage
    Service->>DB: INSERT account_email_deliveries ON CONFLICT (message_id) DO NOTHING
    alt insert = 0 (messageId ya enviado o reclamado)
      DB-->>Service: 0
      Service-->>Listener: retorno sin envío
      Listener->>Queue: basicAck(original)
    else insert = 1
      DB-->>Service: 1 (fila sin commit)
      Service->>Renderer: render(message)
      Renderer-->>Service: EmailMessage(to, subject, body)
      Service->>Sender: send(EmailMessage)
      alt SMTP acepta
        Sender->>SMTP: envío SMTP con configuración existente
        SMTP-->>Sender: OK
        Sender-->>Service: retorno
        Service->>DB: commit (messageId persistido como SENT)
        Service-->>Listener: retorno
        Listener->>Queue: basicAck(original)
      else SMTP o procesamiento falla
        SMTP-->>Sender: error
        Sender-->>Service: MailException / RuntimeException
        Service->>DB: rollback (no queda envío registrado)
        Service-->>Listener: excepción
        Listener->>Listener: attempt = RetryAttempts.currentAttempt(message, "account.email.retry")
        alt attempt < 5
          Listener->>Retry: publish clon del mensaje
          Retry-->>Queue: al vencer TTL 30 s vuelve a account.email
          Listener->>Queue: basicAck(original)
        else attempt >= 5
          Listener->>DLQ: moveAccountEmailToDeadLetter(message)
          Listener->>Queue: basicAck(original)
        end
        opt falla publicación en retry o DLQ
          Listener->>Queue: basicNack(requeue=true)
        end
      end
    end
  end
```

## Estructura

```mermaid
classDiagram
  class AccountEmailListener {
    -AccountEmailService accountEmailService
    -RetryAttempts retryAttempts
    -DeadLetterPublisher deadLetterPublisher
    +onAccountEmail(Message message, Channel channel) void
  }
  class AccountEmailService {
    -AccountEmailMessageCodec codec
    -AccountEmailTemplateRenderer renderer
    -AccountEmailDeliveryRepository deliveryRepository
    -EmailSender emailSender
    +process(String body) void
  }
  class AccountEmailMessageCodec {
    -JsonMapper jsonMapper
    +decode(String body) AccountEmailMessage
  }
  class AccountEmailTemplateRenderer {
    +render(AccountEmailMessage message) EmailMessage
  }
  class AccountEmailDeliveryRepository {
    <<interface>>
    +insertIfAbsent(messageId, template, recipient, status) int
  }
  class AccountEmailDelivery {
    <<entity>>
    +String messageId
    +String template
    +String recipient
    +String status
    +Instant createdAt
  }
  class AccountEmailMessage {
    <<record>>
    +String messageId
    +AccountEmailTemplate template
    +String to
    +AccountEmailVariables variables
  }
  class AccountEmailVariables {
    <<record>>
    +String actionUrl
    +int expiresInMinutes
    +String recipientName
  }
  class AccountEmailTemplate {
    <<enumeration>>
    ACCOUNT_VERIFICATION
    PASSWORD_RESET
  }
  class InvalidAccountEmailMessageException
  class RetryAttempts {
    +int MAX_ATTEMPTS
    +currentAttempt(Message message, String retryQueue) int
  }
  class DeadLetterPublisher {
    +moveAccountEmailToRetry(Message original) void
    +moveAccountEmailToDeadLetter(Message original) void
  }
  class EmailSender {
    <<interface>>
    +send(EmailMessage message) void
  }
  class EmailMessage {
    <<record>>
    +String to
    +String subject
    +String body
  }
  class SmtpEmailSender

  AccountEmailListener --> AccountEmailService
  AccountEmailListener --> RetryAttempts
  AccountEmailListener --> DeadLetterPublisher
  AccountEmailService --> AccountEmailMessageCodec
  AccountEmailService --> AccountEmailTemplateRenderer
  AccountEmailService --> AccountEmailDeliveryRepository
  AccountEmailService --> EmailSender
  AccountEmailMessageCodec ..> AccountEmailMessage
  AccountEmailMessageCodec ..> InvalidAccountEmailMessageException
  AccountEmailMessage --> AccountEmailVariables
  AccountEmailMessage --> AccountEmailTemplate
  AccountEmailTemplateRenderer ..> EmailMessage
  EmailSender ..> EmailMessage
  SmtpEmailSender ..|> EmailSender
  AccountEmailDeliveryRepository --> AccountEmailDelivery

  note for AccountEmailListener "src/main/java/com/friendlyeshop/notifications/messaging/rabbit/listener/AccountEmailListener.java<br/>@RabbitListener(queues = account.email), ACK manual"
  note for AccountEmailMessageCodec "src/main/java/com/friendlyeshop/notifications/messaging/rabbit/codec/AccountEmailMessageCodec.java<br/>valida JSON, template, to, actionUrl HTTP(S), expiresInMinutes entero positivo, recipientName"
  note for AccountEmailService "src/main/java/com/friendlyeshop/notifications/service/AccountEmailService.java<br/>@Transactional; insertIfAbsent antes de EmailSender.send"
  note for AccountEmailDelivery "tabla account_email_deliveries (V2__create_account_email_deliveries.sql)<br/>message_id PK, template, recipient, status, created_at"
  note for DeadLetterPublisher "src/main/java/com/friendlyeshop/notifications/messaging/rabbit/publisher/DeadLetterPublisher.java<br/>account.email.retry y account.email.dlq por exchange por defecto"
  note for RetryAttempts "src/main/java/com/friendlyeshop/notifications/messaging/rabbit/RetryAttempts.java<br/>cuenta x-death de la cola de retry indicada; máximo 5 intentos"
```

`application.yaml` conserva `spring.rabbitmq` con ACK manual y `app.smtp`; no se agregan variables de
entorno, secretos, dependencias, topología RabbitMQ ni consumidores Kafka. `POST
/notifications/emails` no existe, y `/notifications/feed`, `seller.notify`, los health checks y las
métricas quedan sin cambios.
