# Plan 008 — Emails transaccionales de cuenta por RabbitMQ

## 1. Resumen y enfoque

Se reemplaza la idea de un endpoint HTTP por un consumidor RabbitMQ asíncrono. `notifications-api`
consume `account.email` (exchange `accounts`, topic durable, routing key `account.email`), valida el
mensaje, renderiza una plantilla neutral en español y envía el correo con el puerto `EmailSender` y
el adaptador SMTP existentes. La idempotencia por `messageId` se apoya en una tabla propia de la
base `notifications`. Los fallos de SMTP o de procesamiento se reintentan hasta 5 intentos totales a
través de `account.email.retry` (TTL 30 s) y luego se mueven a `account.email.dlq` (retención 14
días); los mensajes inválidos van directo a DLQ. La topología pertenece a `fes-infra` y no se declara
en este servicio. Cubre RF-1 … RF-35.

## 2. Contrato RabbitMQ y configuración (RF-1, RF-2, RF-3, RF-4, RF-5, RF-33, RF-34, RF-35)

- No se agregan dependencias a `pom.xml`: ya están `spring-boot-starter-amqp`,
  `spring-boot-starter-mail`, JPA y Flyway.
- `src/main/resources/application.yaml` no cambia: ya aporta `spring.rabbitmq` con
  `acknowledge-mode: manual`, `default-requeue-rejected: false`, y `app.smtp`. No se agregan
  variables de entorno ni secretos (RF-33, RF-34).
- Sin configuración de Kafka nueva ni consumidor Kafka para este flujo (RF-35).
- No se crean beans `Queue`, `Exchange`, `Binding`, `RabbitAdmin` ni declaraciones de topología: la
  topología `accounts` / `account.email` / `account.email.retry` / `account.email.dlq` es contrato
  de `fes-infra` (RF-1).
- No se crea `controller/` ni mapping HTTP para correos de cuenta; `POST /notifications/emails` no
  existe (RF-2). `/notifications/feed` y Actuator quedan intactos (RF-33).
- Contrato del mensaje JSON en el cuerpo (RF-3, RF-4, RF-5):
  ```json
  {
    "messageId": "uuid-o-identificador-estable",
    "template": "ACCOUNT_VERIFICATION",
    "to": "persona@example.com",
    "variables": {
      "actionUrl": "https://...",
      "expiresInMinutes": 30,
      "recipientName": "Nombre"
    }
  }
  ```
- Modelos de transporte en `messaging/rabbit/model/dto/`:
  - `AccountEmailMessage.java`: record `AccountEmailMessage(String messageId, AccountEmailTemplate
    template, String to, AccountEmailVariables variables)`.
  - `AccountEmailVariables.java`: record `AccountEmailVariables(String actionUrl, int
    expiresInMinutes, String recipientName)`.
  - `model/enums/AccountEmailTemplate.java`: enum con `ACCOUNT_VERIFICATION` y `PASSWORD_RESET`.
- `AccountEmailListener` usa `@RabbitListener(queues = "account.email")` con ACK manual
  (`com.rabbitmq.client.Channel`) y `message.getBody()` en UTF-8. No se usa el header AMQP como
  sustituto de `messageId`: el identificador canónico es el campo `messageId` del cuerpo (RF-26).

## 3. Decodificación y validación del mensaje (RF-3, RF-4, RF-5, RF-14, RF-15, RF-16, RF-17, RF-18, RF-19)

- `messaging/rabbit/codec/AccountEmailMessageCodec.java` con `JsonMapper` (misma librería Jackson 3
  ya usada por `SellerNotificationService`) expone `AccountEmailMessage decode(String body)`.
- Reglas de validación estructural y semántica (todas lanzan
  `exception/InvalidAccountEmailMessageException`, sin enviar correo):
  - cuerpo nulo, vacío, no JSON o que no sea objeto JSON (RF-19);
  - `messageId` ausente, no textual, vacío o de longitud mayor a 100 (alineado a la columna);
  - `template` ausente, no textual o distinto de `ACCOUNT_VERIFICATION` y `PASSWORD_RESET` (RF-14);
  - `to` ausente, no textual, vacío o con sintaxis inválida según `InternetAddress` en modo estricto
    y sin dirección visible extra (RF-15, RF-16);
  - `variables` ausente o que no sea objeto JSON (RF-15, RF-19);
  - `actionUrl` ausente, no textual, vacío, malformado, no absoluto o con esquema distinto de
    `http`/`https`; se acepta cualquier host HTTP/HTTPS, sea tienda o panel (RF-12, RF-15, RF-18);
  - `expiresInMinutes` ausente, no entero JSON, decimal, cadena, cero o negativo (RF-15, RF-17);
  - `recipientName` ausente, no textual o vacío (RF-15).
- El codec no consulta ni modifica cuentas, tokens ni sesiones (RF-30, RF-31, RF-32).

## 4. Plantillas, envío SMTP e idempotencia (RF-6, RF-7, RF-8, RF-9, RF-10, RF-11, RF-12, RF-13, RF-21, RF-22, RF-26, RF-27, RF-28, RF-29, RF-30, RF-31, RF-32)

- `service/AccountEmailTemplateRenderer.java` construye un `client/EmailMessage` con asunto y cuerpo
  en español para cada `AccountEmailTemplate`:
  - `ACCOUNT_VERIFICATION`: asunto de verificación de cuenta y cuerpo que saluda con
    `recipientName`, explica la verificación e incluye `actionUrl` y la vigencia en
    `expiresInMinutes` minutos.
  - `PASSWORD_RESET`: asunto de recuperación de contraseña y cuerpo que saluda con
    `recipientName`, explica el restablecimiento e incluye `actionUrl` y la vigencia en
    `expiresInMinutes` minutos.
  - Ambos textos son neutrales, sin marca de tienda, tema de vendedor ni imágenes; mencionan que se
    ignore el correo si no se solicitó (RF-6 … RF-11).
- `service/AccountEmailService.java`:
  - recibe `AccountEmailMessageCodec`, `AccountEmailTemplateRenderer`,
    `AccountEmailDeliveryRepository` y `EmailSender`.
  - `@Transactional public void process(String body)`:
    1. `AccountEmailMessage message = codec.decode(body)`; si es inválido, la excepción
       `InvalidAccountEmailMessageException` sube antes de tocar la base.
    2. Inserta el registro de idempotencia con `insertIfAbsent(message.messageId(), ...)` y estado
       `SENT` mediante `ON CONFLICT (message_id) DO NOTHING`.
    3. Si el insert devuelve `0`, el `messageId` ya fue enviado o está siendo reclamado por otra
       transacción concurrente: retorna sin enviar y el listener confirma el mensaje (RF-27).
    4. Renderiza el `EmailMessage` y llama a `EmailSender.send(...)` sin capturar la excepción
       (RF-13, RF-21, RF-22). Si SMTP lanza `MailException` u otra `RuntimeException`, la transacción
       se revierte y no queda registro de envío, por lo que el reintento vuelve a intentar el envío.
    5. Si el envío termina bien, el commit deja persistido el `messageId` en
       `account_email_deliveries` (RF-26, RF-28).
  - La transacción con `INSERT ... ON CONFLICT` serializa reentregas concurrentes del mismo
    `messageId`: la segunda espera el resultado de la primera y no envía un segundo correo (RF-27).
  - Un fallo de SMTP o procesamiento no ejecuta compensaciones sobre cuentas ni conoce su estado; la
    operación de `fes-account-api` queda fuera de esta transacción (RF-29 … RF-32).
- El envío usa el `EmailSender` existente; `SmtpEmailSender` y `SmtpMailConfig` no cambian. No se
  registran credenciales SMTP ni el cuerpo del correo en logs (RF-13, RF-34).

## 5. Consumidor, reintentos y DLQ (RF-1, RF-2, RF-20, RF-21, RF-22, RF-23, RF-24, RF-25)

- `messaging/rabbit/listener/AccountEmailListener.java`:
  - `@RabbitListener(queues = "account.email")` con `onAccountEmail(Message message, Channel
    channel)`; obtiene `deliveryTag` y el cuerpo UTF-8.
  - Camino feliz y duplicado: `service.process(body)` y `channel.basicAck(deliveryTag, false)`.
  - `catch (InvalidAccountEmailMessageException)`: log sin contenido sensible, publicación a
    `account.email.dlq` con `DeadLetterPublisher` y ACK; no cuenta intentos ni reintenta (RF-14 …
    RF-20).
  - `catch (RuntimeException)`: fallo de SMTP o procesamiento:
    - calcula `attempt = retryAttempts.currentAttempt(message, "account.email.retry")`;
    - si `attempt < RetryAttempts.MAX_ATTEMPTS` (5), publica en `account.email.retry` y confirma el
      original; la cola de retry tiene TTL 30 s y devuelve el mensaje a `account.email` (RF-23,
      RF-24);
    - si `attempt >= 5`, publica en `account.email.dlq` y confirma el original (RF-25);
    - si la publicación en retry o DLQ falla, hace `channel.basicNack(deliveryTag, false, true)` para
      no perder el mensaje.
- `messaging/rabbit/RetryAttempts.java` (helper compartido en la raíz de `messaging/rabbit/`):
  - se agrega `public int currentAttempt(Message message, String retryQueue)` que cuenta los
    `x-death` cuyo `queue` coincide con el nombre recibido y suma sus `count`, devolviendo
    `min(retryDeaths + 1, Integer.MAX_VALUE)`.
  - se conserva `currentAttempt(Message message)` delegando a `seller.notify.retry` para no alterar
    `SellerNotificationListener`; `MAX_ATTEMPTS = 5` sigue siendo la constante compartida.
  - con `account.email.retry`, la primera entrega vale 1, cada vuelta por retry suma 1 y el quinto
    fallo produce `attempt == 5`, que se envía a DLQ.
- `messaging/rabbit/publisher/DeadLetterPublisher.java`:
  - se conservan `moveToRetry` y `moveToDeadLetter` para `seller.notify`.
  - se agregan constantes `ACCOUNT_EMAIL_RETRY = "account.email.retry"` y
    `ACCOUNT_EMAIL_DLQ = "account.email.dlq"`, y métodos `moveAccountEmailToRetry(Message)` y
    `moveAccountEmailToDeadLetter(Message)` que reutilizan el envío actual por exchange por defecto
    con clon del mensaje original (conserva cuerpo y headers `x-death`).
  - los logs de DLQ registran cola y `messageId`, nunca el cuerpo del correo (RF-34).
- No se modifica `SellerNotificationListener`, `SellerNotificationService`,
  `LoggingOutOfBandSender` ni el flujo `seller.notify` (RF-33).

## 6. Esquema Flyway y persistencia (RF-26, RF-27, RF-28)

- Nueva migración `src/main/resources/db/migration/V2__create_account_email_deliveries.sql` (no se
  edita `V1`):
  ```sql
  CREATE TABLE account_email_deliveries (
      message_id VARCHAR(100) PRIMARY KEY,
      template VARCHAR(30) NOT NULL,
      recipient VARCHAR(320) NOT NULL,
      status VARCHAR(20) NOT NULL,
      created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
  );
  ```
- `model/AccountEmailDelivery.java`: entidad JPA `@Entity @Table(name =
  "account_email_deliveries")` con `@Getter`, campos `messageId`, `template`, `recipient`, `status`,
  `createdAt` y factory estático `of(...)`, siguiendo el patrón de `Delivery`.
- `repository/AccountEmailDeliveryRepository.java`: `JpaRepository<AccountEmailDelivery, String>`
  con query nativa `INSERT ... ON CONFLICT (message_id) DO NOTHING` que devuelve el número de filas
  insertadas, siguiendo `DeliveryRepository`.
- Esta tabla es la persistencia propia del servicio en la base `notifications`; no se expone
  historial ni consultas por API (RF-28).

## 7. Paquetes (Layered) y estilo

- Nuevos en producción:
  - `messaging/rabbit/listener/AccountEmailListener.java`
  - `messaging/rabbit/model/dto/AccountEmailMessage.java`
  - `messaging/rabbit/model/dto/AccountEmailVariables.java`
  - `messaging/rabbit/codec/AccountEmailMessageCodec.java`
  - `model/enums/AccountEmailTemplate.java`
  - `model/AccountEmailDelivery.java`
  - `repository/AccountEmailDeliveryRepository.java`
  - `service/AccountEmailService.java`
  - `service/AccountEmailTemplateRenderer.java`
  - `exception/InvalidAccountEmailMessageException.java`
  - `src/main/resources/db/migration/V2__create_account_email_deliveries.sql`
- Modificados: `messaging/rabbit/RetryAttempts.java` y
  `messaging/rabbit/publisher/DeadLetterPublisher.java`.
- Sin nuevos `controller/`, sin cambios en `client/`, `config/`, `application.yaml`, `pom.xml`,
  `FeedController`, `FeedService`, `SellerNotificationService` ni `SellerNotificationListener`.
- Respetar `checkstyle.xml` (4 espacios, líneas ≤120, imports explícitos) y `clean-code-guard`
  (responsabilidades separadas, sin capturas amplias, nombres con intención). Mensajes visibles en
  español; código y documentación técnica en inglés.

## 8. Pruebas (RF-3 … RF-28, RF-33, RF-35)

- `messaging/rabbit/codec/AccountEmailMessageCodecTest`: mensajes válidos para ambos templates y
  `actionUrl` HTTP/HTTPS hacia tienda o panel; rechazo con `InvalidAccountEmailMessageException`
  para JSON malformado o no objeto, `messageId` ausente/vacío/largo, `template` ausente/desconocido,
  `to` ausente/inválido, `variables` ausente/no objeto, `actionUrl` ausente/malformado/esquema no
  HTTP(S), `expiresInMinutes` ausente/decimal/cero/negativo/no entero y `recipientName`
  ausente/vacío.
- `service/AccountEmailTemplateRendererTest`: asunto y cuerpo en español para los dos templates,
  saludo con `recipientName`, inclusión literal de `actionUrl` y de `expiresInMinutes` en minutos,
  contenido neutral sin tienda ni tema.
- `service/AccountEmailServiceTest` (con repositorio y `EmailSender` simulados): inserta el
  `messageId` antes de enviar y delega en `EmailSender` con el `EmailMessage` renderizado; si
  `insertIfAbsent` devuelve `0` no envía; si `EmailSender` lanza `MailException` la excepción se
  propaga sin reportar éxito; el mensaje inválido del codec no toca la base ni envía.
- `messaging/rabbit/listener/AccountEmailListenerTest` (con `Channel`, servicio, `RetryAttempts` y
  `DeadLetterPublisher` simulados): éxito hace ACK; `InvalidAccountEmailMessageException` publica en
  `account.email.dlq` y hace ACK sin reintento; fallo con intento 1..4 publica en
  `account.email.retry` y hace ACK; fallo con intento 5 publica en `account.email.dlq` y hace ACK;
  fallo al publicar en retry o DLQ hace NACK con requeue; verifica que se consulta el retry queue
  `account.email.retry`.
- `messaging/rabbit/RetryAttemptsTest`: conserva cobertura de `seller.notify.retry` y agrega
  `account.email.retry` con `x-death` de 0..4 vueltas, ignorando muertes de otras colas.
- `messaging/rabbit/publisher/DeadLetterPublisherTest`: conserva cobertura de seller y agrega
  `moveAccountEmailToRetry` / `moveAccountEmailToDeadLetter` publicando en
  `account.email.retry` / `account.email.dlq` por exchange por defecto con clon del mensaje.
- No se contacta SMTP real, RabbitMQ real ni Kafka real en las pruebas (mocks y objetos `Message` /
  `Channel` simulados).

## 9. Verificación y alcance no modificado (RF-2, RF-29, RF-33, RF-34, RF-35)

- `./mvnw verify` en verde (Checkstyle, tests y JaCoCo).
- Comprobar que no existe mapping `POST /notifications/emails` y que `/notifications/feed` y los
  endpoints de Actuator y health checks siguen iguales.
- Revisar que no se agregaron variables de entorno, secretos, dependencias, beans de topología
  RabbitMQ ni configuración Kafka para este flujo.
- Demo manual con RabbitMQ y Mailpit: publicar en `accounts` con routing key `account.email` un
  mensaje válido de cada template y ver ambos correos; publicar duplicado del mismo `messageId` y ver
  un solo correo; publicar mensaje inválido y verlo en `account.email.dlq` sin envío; apagar SMTP y
  comprobar las vueltas por `account.email.retry` cada 30 s hasta DLQ al quinto intento.

## 10. Trazabilidad RF → plan

| RF | Sección |
|---|---|
| RF-1, RF-2 | §2, §5, §9 |
| RF-3, RF-4, RF-5 | §2, §3 |
| RF-6, RF-7, RF-8, RF-9, RF-10, RF-11 | §4, §8 |
| RF-12 | §3, §4 |
| RF-13 | §4, §8 |
| RF-14, RF-15, RF-16, RF-17, RF-18, RF-19 | §3, §5 |
| RF-20 | §3, §5 |
| RF-21, RF-22 | §4, §5 |
| RF-23, RF-24, RF-25 | §5 |
| RF-26, RF-27, RF-28 | §2, §4, §6 |
| RF-29, RF-30, RF-31, RF-32 | §3, §4, §9 |
| RF-33, RF-34 | §2, §4, §5, §8, §9 |
| RF-35 | §2, §8, §9 |
