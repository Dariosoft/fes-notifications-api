# Tasks 008 — Emails transaccionales de cuenta por RabbitMQ

Alcance: consumidor RabbitMQ `account.email`, validación, plantillas neutrales, envío por
`EmailSender`, idempotencia en `notifications`, reintentos y DLQ. No se expone endpoint HTTP, no se
toca `seller.notify`, Kafka ni la topología de `fes-infra`.

## Fase A — Contrato del mensaje y validación

- [x] **T1. Crear el enum y los DTO del mensaje de cuenta.** Cubre RF-3, RF-4, RF-5.
  Done when: existen `model/enums/AccountEmailTemplate.java` con `ACCOUNT_VERIFICATION` y
  `PASSWORD_RESET`, `messaging/rabbit/model/dto/AccountEmailMessage.java` con `messageId`,
  `template`, `to`, `variables`, y `AccountEmailVariables.java` con `actionUrl`, `expiresInMinutes`
  y `recipientName`; `./mvnw compile` pasa.
- [x] **T2. Crear `exception/InvalidAccountEmailMessageException.java`.** Cubre RF-14, RF-15, RF-16,
  RF-17, RF-18, RF-19.
  Done when: la excepción extiende `RuntimeException` con constructores de mensaje y causa, y
  `./mvnw compile` pasa.
- [x] **T3. Implementar `AccountEmailMessageCodec`.** Cubre RF-3, RF-4, RF-5, RF-12, RF-14, RF-15,
  RF-16, RF-17, RF-18, RF-19.
  Done when: `decode(String body)` parsea JSON objeto con `JsonMapper`, exige `messageId` no vacío
  de hasta 100 caracteres, `template` admitido, `to` con sintaxis válida, `variables` objeto,
  `actionUrl` absoluto HTTP/HTTPS (tienda o panel), `expiresInMinutes` entero JSON positivo y
  `recipientName` no vacío; cualquier caso inválido lanza `InvalidAccountEmailMessageException` y
  `./mvnw compile` pasa.
- [x] **T4. Probar el codec con mensajes válidos.** Cubre RF-3, RF-4, RF-5, RF-12.
  Done when: `AccountEmailMessageCodecTest` acepta ambos templates y URLs HTTP/HTTPS hacia tienda o
  panel, y el test queda verde sin abrir conexiones.
- [x] **T5. Probar el codec con mensajes inválidos.** Cubre RF-14, RF-15, RF-16, RF-17, RF-18,
  RF-19.
  Done when: `AccountEmailMessageCodecTest` cubre JSON malformado o no objeto, `messageId`
  ausente/vacío/largo, template ausente/desconocido, `to` ausente/inválido, variables ausente/no
  objeto, `actionUrl` ausente/malformado/no HTTP(S), `expiresInMinutes` ausente/decimal/cero/negativo
  y `recipientName` ausente/vacío, esperando siempre `InvalidAccountEmailMessageException`.

## Fase B — Plantillas, persistencia e idempotencia

- [x] **T6. Crear migración `V2`, entidad y repositorio de idempotencia.** Cubre RF-26, RF-27,
  RF-28.
  Done when: `V2__create_account_email_deliveries.sql` crea `account_email_deliveries` con
  `message_id` PK, `template`, `recipient`, `status` y `created_at`; `AccountEmailDelivery` y
  `AccountEmailDeliveryRepository.insertIfAbsent(...)` usan `ON CONFLICT (message_id) DO NOTHING`
  sin editar `V1`; `./mvnw compile` pasa.
- [x] **T7. Implementar `AccountEmailTemplateRenderer`.** Cubre RF-6, RF-7, RF-8, RF-9, RF-10,
  RF-11, RF-13.
  Done when: `render(AccountEmailMessage)` devuelve `EmailMessage` con asunto y cuerpo neutrales en
  español para ambos templates, saludo con `recipientName`, `actionUrl` y vigencia en
  `expiresInMinutes` minutos incluidos, sin tienda ni tema de vendedor; `./mvnw compile` pasa.
- [x] **T8. Probar el renderizador.** Cubre RF-6, RF-7, RF-8, RF-9, RF-10, RF-11.
  Done when: `AccountEmailTemplateRendererTest` verifica asunto y cuerpo en español de ambos
  templates, saludo personalizado, `actionUrl` literal y `expiresInMinutes` en minutos.
- [x] **T9. Implementar `AccountEmailService`.** Cubre RF-6, RF-7, RF-8, RF-9, RF-10, RF-11, RF-13,
  RF-21, RF-22, RF-26, RF-27, RF-28, RF-29, RF-30, RF-31, RF-32.
  Done when: `@Transactional process(String body)` decodifica, inserta el `messageId` con
  `insertIfAbsent`, retorna sin enviar si el insert es 0, renderiza y llama a `EmailSender.send`
  propagando excepciones para revertir la transacción, sin consultar ni modificar cuentas, tokens ni
  sesiones; `./mvnw compile` pasa.
- [x] **T10. Probar idempotencia y fallos del servicio.** Cubre RF-6, RF-7, RF-13, RF-21, RF-22,
  RF-26, RF-27, RF-28, RF-29.
  Done when: `AccountEmailServiceTest` con repositorio y `EmailSender` simulados comprueba que se
  inserta antes de enviar, que `insertIfAbsent == 0` no envía, que `MailException` se propaga sin
  reportar éxito y que un mensaje inválido del codec no toca la base ni envía.

## Fase C — Consumidor RabbitMQ, reintentos y DLQ

- [x] **T11. Extender `RetryAttempts` para colas de retry configurables.** Cubre RF-23, RF-24,
  RF-25.
  Done when: `currentAttempt(Message, String retryQueue)` cuenta `x-death` de la cola indicada y
  devuelve `min(retryDeaths + 1, Integer.MAX_VALUE)`; `currentAttempt(Message)` sigue delegando a
  `seller.notify.retry`; `MAX_ATTEMPTS` sigue en 5; `RetryAttemptsTest` conserva seller y agrega
  `account.email.retry`, ignorando muertes de otras colas.
- [x] **T12. Extender `DeadLetterPublisher` para `account.email`.** Cubre RF-20, RF-23, RF-25.
  Done when: `moveAccountEmailToRetry(Message)` y `moveAccountEmailToDeadLetter(Message)` publican
  por exchange por defecto en `account.email.retry` y `account.email.dlq` con clon del mensaje y
  headers; `moveToRetry`/`moveToDeadLetter` de seller quedan intactos;
  `DeadLetterPublisherTest` cubre ambos pares de métodos.
- [x] **T13. Implementar `AccountEmailListener`.** Cubre RF-1, RF-2, RF-13, RF-20, RF-21, RF-22,
  RF-23, RF-24, RF-25, RF-34.
  Done when: `@RabbitListener(queues = "account.email")` usa ACK manual; éxito o duplicado confirma;
  `InvalidAccountEmailMessageException` mueve a `account.email.dlq` y confirma sin reintento;
  `RuntimeException` calcula intento con `account.email.retry`, mueve a retry si `< 5` o a DLQ si
  `>= 5` y confirma; si falla la publicación hace NACK con requeue; no registra credenciales ni
  cuerpo del correo.
- [x] **T14. Probar el listener en éxito y mensaje inválido.** Cubre RF-1, RF-2, RF-20.
  Done when: `AccountEmailListenerTest` con `Channel`, servicio y publisher simulados verifica ACK
  en éxito, publicación en `account.email.dlq` con ACK y sin reintento ante
  `InvalidAccountEmailMessageException`, y NACK con requeue si falla la publicación en DLQ.
- [x] **T15. Probar el listener en reintentos, DLQ y fallo de publicación.** Cubre RF-21, RF-22,
  RF-23, RF-24, RF-25.
  Done when: `AccountEmailListenerTest` verifica que los intentos 1 a 4 publican en
  `account.email.retry` con ACK consultando `currentAttempt(message, "account.email.retry")`, que el
  intento 5 publica en `account.email.dlq` con ACK y que un fallo al publicar en retry o DLQ hace
  NACK con requeue.

## Fase D — Cierre y verificación

- [x] **T16. Revisar alcance, aplicar `/clean-code-guard` y ejecutar `./mvnw verify`.** Cubre RF-2,
  RF-29, RF-33, RF-34, RF-35.
  Done when: el diff solo contiene los archivos del plan; no existe `POST /notifications/emails` ni
  cambios en `client/`, `config/`, `application.yaml`, `pom.xml`, `FeedController`,
  `SellerNotificationListener`, `SellerNotificationService`, Kafka ni topología RabbitMQ declarada;
  guard-pass sin pendientes y `./mvnw verify` en verde con Checkstyle, tests y JaCoCo.
- [ ] **T17. Demo manual con RabbitMQ y Mailpit.** Cubre RF-1, RF-6, RF-7, RF-14, RF-20, RF-23,
  RF-24, RF-25, RF-27, RF-29.
  Done when: publicar un mensaje válido de cada template en exchange `accounts` con routing key
  `account.email` y ver ambos correos en Mailpit; publicar un duplicado del mismo `messageId` y ver
  un solo correo; publicar un inválido y verlo en `account.email.dlq` sin envío; con SMTP apagado
  observar los reintentos cada 30 s por `account.email.retry` hasta llegar a `account.email.dlq` al
  quinto intento sin afectar la operación de cuenta.
