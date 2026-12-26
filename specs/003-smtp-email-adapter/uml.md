# UML 003 — Puerto de envío de emails y adaptador SMTP configurable

El diagrama de secuencia muestra el flujo principal de envío a través del puerto `EmailSender` y el
adaptador `SmtpEmailSender`. El diagrama de estructura refleja la organización Layered del plan:
puerto y DTO en `client/`, adaptador en `client/email/` y configuración en `config/`.

## Secuencia del flujo principal

```mermaid
sequenceDiagram
  participant Caller as Funcionalidad futura
  participant Port as EmailSender
  participant Adapter as SmtpEmailSender
  participant Props as SmtpProperties
  participant Mail as JavaMailSender
  participant SMTP as Servidor SMTP

  Note over Props,SMTP: Arranque: SmtpMailConfig crea JavaMailSenderImpl<br/>sin testConnection() ni conexión SMTP
  Note over Props: app.smtp en application.yaml<br/>SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD,<br/>SMTP_FROM, SMTP_FROM_NAME, SMTP_STARTTLS
  Caller->>Port: send(EmailMessage(to, subject, body))
  Port->>Adapter: send(message)
  Adapter->>Props: leer from y fromName
  Props-->>Adapter: valores configurados
  Adapter->>Adapter: SimpleMailMessage + InternetAddress(from, fromName, UTF-8)
  Adapter->>Mail: send(SimpleMailMessage)
  Mail->>SMTP: envío SMTP (host, port, STARTTLS y auth opcional)
  alt envío aceptado
    SMTP-->>Mail: OK
    Mail-->>Adapter: retorno
    Adapter-->>Port: retorno
    Port-->>Caller: retorno
  else rechazo o servidor no disponible
    SMTP-->>Mail: error
    Mail-->>Adapter: MailException
    Adapter-->>Port: propaga MailException
    Port-->>Caller: error visible sin éxito
  end
```

## Estructura

```mermaid
classDiagram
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
  class SmtpEmailSender {
    -JavaMailSender javaMailSender
    -SmtpProperties properties
    +send(EmailMessage message) void
  }
  class SmtpProperties {
    +String host
    +int port
    +String username
    +String password
    +String from
    +String fromName
    +boolean starttls
  }
  class SmtpMailConfig {
    +JavaMailSender javaMailSender(SmtpProperties properties)
  }
  class JavaMailSender {
    <<interface>>
  }
  class JavaMailSenderImpl

  SmtpEmailSender ..|> EmailSender
  EmailSender ..> EmailMessage
  SmtpEmailSender --> JavaMailSender
  SmtpEmailSender --> SmtpProperties
  SmtpMailConfig ..> SmtpProperties
  SmtpMailConfig ..> JavaMailSenderImpl : crea bean
  JavaMailSenderImpl ..|> JavaMailSender

  note for EmailSender "src/main/java/com/friendlyeshop/notifications/client/EmailSender.java"
  note for EmailMessage "src/main/java/com/friendlyeshop/notifications/client/EmailMessage.java"
  note for SmtpEmailSender "src/main/java/com/friendlyeshop/notifications/client/email/SmtpEmailSender.java"
  note for SmtpProperties "src/main/java/com/friendlyeshop/notifications/config/SmtpProperties.java<br/>@ConfigurationProperties(prefix = app.smtp)<br/>SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD,<br/>SMTP_FROM, SMTP_FROM_NAME, SMTP_STARTTLS"
  note for SmtpMailConfig "src/main/java/com/friendlyeshop/notifications/config/SmtpMailConfig.java<br/>@EnableConfigurationProperties(SmtpProperties.class)<br/>JavaMailSenderImpl con auth y STARTTLS condicionales,<br/>sin testConnection()"
```

`pom.xml` agrega solo `org.springframework.boot:spring-boot-starter-mail`. `application.yaml` aporta
`app.smtp` con defaults locales (`localhost`, `1025`, `no-reply@friendly-e-shop.cloud`,
`Friendly E-Shop`, STARTTLS `false`). `seller.notify`, `LoggingOutOfBandSender`,
`OutOfBandSender`, `OutOfBandNotification`, `/notifications`, Actuator y los manifiestos de
`fes-infra` quedan fuera de este cambio.
