# Plan 010 — Notificación automática del pedido al vendedor por WhatsApp o email

## 1. Resumen y enfoque

Se reaprovecha el consumidor RabbitMQ de `seller.notify` y su política existente de reintentos/DLQ
para reemplazar la entrega de log `OUT_OF_BAND` de `order.placed` por un envío real. El servicio
decodifica el contrato `OrderPlacedMessage` (con `orderNumber` y `totalsByCurrency` agregados),
resuelve el método de contacto de la tienda consultando `fes-account-api`
(`GET /accounts/shop-specs/by-account/{accountId}`, un único objeto `shop_specs`) y envía por
WhatsApp Cloud API a `whatsappPhone` cuando `contactMethod` es `whatsapp`, o por el puerto
`EmailSender`/SMTP existente a `contactEmail` cuando `contactMethod` es `email`. Registra
una única `Delivery` por `messageId` con el canal real usado (`WHATSAPP` o `EMAIL`), es idempotente
por `messageId` y distingue fallos transitorios (reintento hasta 5 intentos y DLQ) de ausencias no
transitorias de contacto o 404 (intento fallido registrado y DLQ directo sin reintentos). La
configuración de WhatsApp, account API y public store URL se valida al arranque con fallo rápido.
Se respeta la arquitectura Layered del proyecto (`/spring-boot-project-creator` Layered y
`/spring-boot-layered-template`) y se mantiene documentación técnica en `docs/whatsapp-cloud-api.md`.
Cubre RF-1 … RF-42.

## 2. Contrato RabbitMQ y mensaje `OrderPlacedMessage` (RF-1, RF-2, RF-3, RF-30, RF-31, RF-32, RF-33, RF-34, RF-35, RF-38, RF-39)

- Se conserva `@RabbitListener(queues = "seller.notify")` con ACK manual y sin declarar topología
  RabbitMQ (`orders`, `seller.notify`, `seller.notify.retry`, `seller.notify.dlq` son de `fes-infra`).
- Contrato JSON del cuerpo de `seller.notify` para `order.placed`:
  ```json
  {
    "eventId": "uuid",
    "eventType": "order.placed",
    "occurredAt": "2026-12-31T12:00:00Z",
    "orderId": "uuid",
    "tenantId": "uuid",
    "items": [],
    "totalsByCurrency": [{ "currency": "COP", "total": 100.0 }],
    "total": 100.0,
    "currency": "COP",
    "orderNumber": "123456"
  }
  ```
- `messaging/rabbit/model/dto/OrderPlacedMessage.java`: record/DTO con `eventId`, `eventType`,
  `occurredAt`, `orderId`, `tenantId`, `items`, `totalsByCurrency` (`[{currency,total}]`),
  `orderNumber` (6 dígitos visibles) y los campos legados `total`/`currency` presentes solo para
  pedidos de una única moneda. Solo se usan `eventId` (fallback de `messageId`), `orderId`,
  `tenantId` y `orderNumber`; el resto se acepta en el contrato sin procesarse. `totalsByCurrency` y
  los campos legados son opcionales para el consumidor (no bloquean el envío).
- `messaging/rabbit/codec/OrderPlacedMessageCodec.java`:
  - acepta cuerpo JSON objeto; si es nulo, vacío, no JSON o no objeto lanza
    `exception/InvalidSellerNotificationException` (RF-30);
  - lee `eventType` como texto; si no es exactamente `order.placed` devuelve
    `Optional.empty()` para ignorar el mensaje (RF-2, RF-3);
  - para `order.placed` exige `orderId` UUID utilizable, `tenantId` UUID utilizable y `orderNumber`
    no vacío (texto o entero JSON; se normaliza al formato visible `#xxxxxx` anteponiendo un único
    `#` si falta); si falta alguno lanza `InvalidSellerNotificationException` (RF-31, RF-32, RF-33).
- El `messageId` idempotente se resuelve como hoy: header AMQP `messageId` si está presente y no
  vacío; si no, `eventId` del cuerpo; si ninguno es utilizable se trata como mensaje inválido.
- No se usa Kafka para este flujo ni se toca `/notifications/feed`; Kafka sigue solo para el feed en
  vivo y `seller.notify` para la notificación del pedido (RF-34, RF-35, RF-38, RF-39).

## 3. Configuración y validación al arranque (RF-15, RF-16, RF-39, RF-42)

- Se agregan en `src/main/resources/application.yaml` bindings sin valor por defecto para:
  ```yaml
  app:
    notifications:
      whatsapp:
        api-base-url: ${WHATSAPP_API_BASE_URL}
        phone-number-id: ${WHATSAPP_PHONE_NUMBER_ID}
        access-token: ${WHATSAPP_ACCESS_TOKEN}
        template-name: ${WHATSAPP_TEMPLATE_NAME}
        template-language: ${WHATSAPP_TEMPLATE_LANGUAGE}
      account-api-base-url: ${ACCOUNT_API_BASE_URL}
      public-store-base-url: ${PUBLIC_STORE_BASE_URL}
  ```
- `config/NotificationProperties.java`: `@ConfigurationProperties(prefix = "app.notifications")`
  con getters/setters (patrón de `SmtpProperties`) y validación fail-fast en `@PostConstruct` (o
  `InitializingBean`):
  - exige no vacíos: `apiBaseUrl`, `phoneNumberId`, `accessToken`, `templateName`,
    `templateLanguage`, `accountApiBaseUrl`, `publicStoreBaseUrl`;
  - valida que las tres URLs sean absolutas con esquema `http` o `https` y host no vacío;
  - cualquier fallo lanza `IllegalStateException` con el nombre de la variable inválida (sin incluir
    el valor del token), de modo que el contexto no arranca y el error queda visible en el pod
    (RF-16).
- `config/NotificationClientConfig.java` habilita `NotificationProperties` y crea los clientes HTTP
  (`RestClient`) con la base URL correspondiente; no se añaden dependencias nuevas a `pom.xml`
  (`RestClient` ya viene en `spring-boot-starter-web`).
- La configuración SMTP existente (`app.smtp` / `SMTP_*`, `SmtpProperties`, `SmtpMailConfig`,
  `SmtpEmailSender`) no cambia ni agrega secretos o variables (RF-42).
- Se conservan todas las variables de entorno existentes y las de base/Rabbit/Kafka (RF-39).

## 4. Clientes externos (RF-4, RF-8, RF-9, RF-10, RF-11, RF-12, RF-13, RF-21, RF-23, RF-25)

- `client/ShopSpec.java`: record/DTO con `id`, `shopId`, `whatsappPhone`, `contactEmail` y
  `contactMethod`, reflejando la única fila `shop_specs` por tienda con columnas `id`, `shop_id`,
  `whatsapp_phone`, `contact_email` y `contact_method` (RF-4, RF-8).
- `client/AccountShopSpecsClient.java`:
  - usa `RestClient` con `accountApiBaseUrl` y ejecuta
    `GET /accounts/shop-specs/by-account/{accountId}` con el `tenantId` del evento;
  - devuelve un único `ShopSpec` (objeto JSON, no lista) parseado con `JsonMapper`;
  - respuesta 404 lanza `exception/ShopSpecsNotFoundException` (no transitoria, RF-25);
  - otros status no 2xx, timeout, error de red o respuesta ilegible lanzan `RuntimeException`
    (transitoria, RF-23);
  - es de solo lectura: nunca escribe `shop_specs` ni cuentas (RF-36).
- `client/WhatsAppCloudApiClient.java`:
  - usa `RestClient` con `whatsapp.apiBaseUrl` y ejecuta
    `POST /{WHATSAPP_PHONE_NUMBER_ID}/messages` con header `Authorization: Bearer {WHATSAPP_ACCESS_TOKEN}`;
  - cuerpo de plantilla con `messaging_product: "whatsapp"`, `to` (E.164), `type: "template"`,
    `template.name` = `WHATSAPP_TEMPLATE_NAME`, `template.language.code` =
    `WHATSAPP_TEMPLATE_LANGUAGE`, y componente `body` con dos parámetros de texto en orden:
    `{{1}}` = `orderNumber` visible `#xxxxxx` y `{{2}}` = URL del pedido (RF-9, RF-10, RF-11,
    RF-12, RF-13);
  - respuesta 2xx = aceptado; cualquier status no 2xx, timeout o error de red lanza `RuntimeException`
    transitoria para no registrar la entrega (RF-21);
  - nunca registra el token ni el cuerpo completo en logs.
- La URL del pedido se construye con `publicStoreBaseUrl` sin doble barra final:
  `{PUBLIC_STORE_BASE_URL}/pedidos/{orderId}` (RF-12, RF-13).

## 5. Resolución de contacto y composición de canales (RF-5, RF-6, RF-7, RF-8, RF-14, RF-24, RF-26)

- `service/ShopContactResolver.java` recibe el `ShopSpec` único y devuelve un resultado con canal y
  destinatario, o marca contacto no disponible:
  - lee `contactMethod` normalizado (`email`/`whatsapp`, ignorando mayúsculas y espacios
    exteriores); si es nulo o no admitido, resultado no disponible (RF-5, RF-26);
  - si es `whatsapp`, usa `whatsappPhone` como teléfono; exige no vacío y formato E.164 (`+` y
    dígitos) y devuelve canal `WHATSAPP`; si es nulo/vacío o inválido, resultado no disponible
    (RF-6, RF-24);
  - si es `email`, usa `contactEmail`; valida sintaxis con `InternetAddress` en modo estricto
    (patrón de `AccountEmailMessageCodec`) y devuelve canal `EMAIL`; si es nulo/vacío o inválido,
    resultado no disponible (RF-7, RF-24).
- `service/OrderPlacedEmailRenderer.java`: construye un `client/EmailMessage` con destinatario
  `contactEmail`, asunto `Nuevo pedido #xxxxxx` (mismo `orderNumber` visible) y cuerpo simple en
  español con el número de pedido `#xxxxxx` y la URL del pedido (RF-14). No se agrega motor de
  plantillas ni configuración SMTP nueva.
- `model/enums/DeliveryChannel.java` (o constantes equivalentes): `WHATSAPP`, `EMAIL` y valor
  interno `UNKNOWN` solo para registrar intentos fallidos cuando no se pudo resolver canal.
- La resolución no implementa `fes-account-api`: solo consume el contrato descrito; la única fila
  inicial de la tienda (`contact_email` con el email del vendedor, `contact_method` en `email`,
  `whatsapp_phone` nulo) es responsabilidad de `fes-account-api` (RF-8).

## 6. Orquestación, idempotencia y registro de entrega (RF-17, RF-18, RF-19, RF-20, RF-21, RF-22, RF-24, RF-25, RF-26, RF-27, RF-36, RF-37)

- Se modifica `service/SellerNotificationService.java`. `process(String messageIdHeader, String body)`
  es `@Transactional` y devuelve un resultado interno
  (`DELIVERED`, `DUPLICATE`, `IGNORED`, `CONTACT_UNAVAILABLE`):
  1. Decodifica con `OrderPlacedMessageCodec`: `Optional.empty()` → `IGNORED` sin consultar la base
     ni registrar entrega; inválido → propaga `InvalidSellerNotificationException`.
  2. Resuelve `messageId` (header o `eventId`); si `deliveryRepository.existsByMessageId(messageId)`
     devuelve `DUPLICATE` sin enviar (RF-18, RF-19).
  3. Consulta `AccountShopSpecsClient.findByAccountId(tenantId)`:
     - `ShopSpecsNotFoundException` (404) → registra intento fallido con estado `FAILED` y canal
       `UNKNOWN` mediante `insertIfAbsent` y devuelve `CONTACT_UNAVAILABLE` (RF-25);
     - error transitorio se propaga para rollback y reintento del listener (RF-23).
  4. Resuelve contacto con `ShopContactResolver` a partir del `ShopSpec` único
     (`contactMethod`, `whatsappPhone`, `contactEmail`):
     - contacto no disponible (`contactMethod` inválido o dato requerido nulo/vacío/inválido) →
       registra intento fallido con estado `FAILED` y canal resuelto si se conoce
       (`WHATSAPP`/`EMAIL`) o `UNKNOWN` con `insertIfAbsent`, y devuelve `CONTACT_UNAVAILABLE`
       (RF-24, RF-26);
     - si `insertIfAbsent` devuelve `0` (duplicado concurrente) devuelve `DUPLICATE`.
  5. Registra la entrega con `insertIfAbsent(messageId, orderId, tenantId, canalReal, "SENT")`; si
     devuelve `0` devuelve `DUPLICATE` (RF-17, RF-18, RF-19).
  6. Envía según canal:
     - `WHATSAPP`: `WhatsAppCloudApiClient.sendTemplate(telefono, templateName, templateLanguage,
       "#xxxxxx", url)` (RF-9 … RF-13);
     - `EMAIL`: `EmailSender.send(OrderPlacedEmailRenderer.render(...))` con el SMTP existente
       (RF-14, RF-42).
     Si el envío falla, la excepción revierte la transacción y no queda la `Delivery` como realizada
     (RF-21, RF-22); si es aceptado, el commit deja la única `Delivery` con canal `WHATSAPP` o `EMAIL`
     en la base `notifications` (RF-17, RF-37).
- No se requiere migración Flyway nueva: `deliveries` ya tiene `message_id` PK, `order_id`,
  `tenant_id`, `channel` (20) y `status` (20), suficientes para `WHATSAPP`, `EMAIL`, `UNKNOWN`,
  `SENT` y `FAILED`. Se reutiliza `DeliveryRepository.insertIfAbsent` con
  `ON CONFLICT (message_id) DO NOTHING` para idempotencia y concurrencia.
- `OUT_OF_BAND` deja de usarse en `order.placed`: se elimina el uso de `LoggingOutOfBandSender` y se
  retiran `client/LoggingOutOfBandSender.java`, `client/OutOfBandSender.java`,
  `client/OutOfBandNotification.java` y su test al quedar sin uso, sin entregar dos notificaciones
  (RF-20).
- El servicio sigue sin escribir pedidos, pagos, productos, cuentas ni `shop_specs` (RF-36).

## 7. Consumidor, reintentos y DLQ (RF-3, RF-19, RF-24, RF-25, RF-26, RF-27, RF-28, RF-29, RF-30, RF-31, RF-32, RF-33)

- Se modifica `messaging/rabbit/listener/SellerNotificationListener.java` con el patrón de
  publicación-y-ACK de `AccountEmailListener`:
  - `outcome` `DELIVERED`, `DUPLICATE` o `IGNORED` → `basicAck`.
  - `CONTACT_UNAVAILABLE` → log de advertencia sin datos sensibles,
    `deadLetterPublisher.moveToDeadLetter(message)` y `basicAck` sin reintentos; si falla la
    publicación, `basicNack(..., true)`.
  - `InvalidSellerNotificationException` (JSON inválido o falta `orderId`/`tenantId`/`orderNumber` o
    identificador estable) → log de advertencia, `moveToDeadLetter(message)` y `basicAck` sin
    reintentos; si falla la publicación, `basicNack(..., true)` (RF-30 … RF-33).
  - `RuntimeException` transitoria (account API 5xx/red, WhatsApp, SMTP, procesamiento) → se
    conserva la lógica actual con `RetryAttempts.currentAttempt(message)` sobre
    `seller.notify.retry`: si `attempt < 5` publica en `seller.notify.retry` y confirma; si
    `attempt >= 5` mueve a `seller.notify.dlq` y confirma; si falla publicar, `basicNack` para no
    perder el mensaje (RF-27, RF-28, RF-29).
- `RetryAttempts` y `DeadLetterPublisher` mantienen su comportamiento actual para `seller.notify`
  (sin cambios de topología ni de TTL; pertenecen a `fes-infra`).

## 8. Documentación (RF-40, RF-41, RF-42)

- Se crea `docs/whatsapp-cloud-api.md` (documentación técnica en el idioma del proyecto) con:
  - creación/configuración de app y WABA en Meta, número emisor y `WHATSAPP_PHONE_NUMBER_ID`;
  - generación y manejo del token `WHATSAPP_ACCESS_TOKEN` con las variables de entorno requeridas;
  - plantilla aprobada con nombre/idioma (`WHATSAPP_TEMPLATE_NAME`, `WHATSAPP_TEMPLATE_LANGUAGE`) y
    variables `{{1}}` = `#xxxxxx` y `{{2}}` = `{PUBLIC_STORE_BASE_URL}/pedidos/{orderId}` en cuerpo
    y/o botón URL;
  - verificación manual del envío y comprobación de arranque fallido si falta o es inválida alguna
    variable;
  - nota explícita de que el canal `EMAIL` reutiliza la configuración SMTP existente (`SMTP_HOST`,
    `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM`, `SMTP_FROM_NAME`,
    `SMTP_STARTTLS`) sin secretos ni pasos manuales nuevos.
- No se modifica documentación de infraestructura ni manifiestos/secretos (fuera de alcance).

## 9. Paquetes Layered y archivos

- Nuevos:
  - `config/NotificationProperties.java`
  - `config/NotificationClientConfig.java`
  - `client/ShopSpec.java` (objeto único `{id, shopId, whatsappPhone, contactEmail, contactMethod}`)
  - `client/AccountShopSpecsClient.java`
  - `client/WhatsAppCloudApiClient.java`
  - `messaging/rabbit/model/dto/OrderPlacedMessage.java`
  - `messaging/rabbit/codec/OrderPlacedMessageCodec.java`
  - `exception/InvalidSellerNotificationException.java`
  - `exception/ShopSpecsNotFoundException.java`
  - `model/enums/DeliveryChannel.java`
  - `service/ShopContactResolver.java`
  - `service/OrderPlacedEmailRenderer.java`
  - `docs/whatsapp-cloud-api.md`
- Modificados:
  - `service/SellerNotificationService.java`
  - `messaging/rabbit/listener/SellerNotificationListener.java`
  - `src/main/resources/application.yaml`
- Eliminados por reemplazo de `OUT_OF_BAND`:
  - `client/LoggingOutOfBandSender.java`
  - `client/OutOfBandSender.java`
  - `client/OutOfBandNotification.java`
  - `test/.../client/LoggingOutOfBandSenderTest.java`
- Sin cambios: `SellerNotificationListener`'s `RetryAttempts`, `DeadLetterPublisher`, migraciones
  existentes, `SmtpProperties`, `SmtpMailConfig`, `SmtpEmailSender`, `FeedController`, `FeedService`,
  `AccountEmail*`, `pom.xml` (no se agregan dependencias).
- Estilo y convenciones: Java 25, Spring Boot 4.1, paquete
  `com.friendlyeshop.notifications`, Layered con `controller/` sin nuevos endpoints, separación
  transporte broker vs entrega, Checkstyle (4 espacios, líneas ≤120, imports explícitos) y
  `/clean-code-guard` antes de finalizar.

## 10. Pruebas (RF-1 … RF-42)

- `OrderPlacedMessageCodecTest`: acepta contrato completo con `orderNumber` y `totalsByCurrency`
  (incluido el caso sin `total`/`currency` legados); normaliza `#xxxxxx`; devuelve vacío/ignorado
  para `eventType` distinto; rechaza JSON malformado/no objeto y falta o invalidez de `orderId`,
  `tenantId` y `orderNumber`.
- `NotificationPropertiesTest`: contexto/validación falla con error visible si falta o es inválida
  cada variable de WhatsApp, `ACCOUNT_API_BASE_URL` y `PUBLIC_STORE_BASE_URL`; acepta valores
  válidos; nunca incluye el token en el mensaje de error.
- `AccountShopSpecsClientTest` (con servidor HTTP simulado/MockRestServiceServer, sin red real):
  parsea el objeto único `{id, shopId, whatsappPhone, contactEmail, contactMethod}`; 404 lanza
  `ShopSpecsNotFoundException`; 5xx/error de red lanza excepción transitoria; no escribe nada.
- `WhatsAppCloudApiClientTest`: verifica URL, Bearer token, payload de plantilla con nombre/idioma y
  parámetros `{{1}}` `#xxxxxx` y `{{2}}` URL; respuesta no 2xx/error lanza excepción transitoria; no
  registra token.
- `ShopContactResolverTest`: `contactMethod` `whatsapp` usa `whatsappPhone` y valida E.164;
  `contactMethod` `email` usa `contactEmail` y valida email; `contactMethod` ausente/desconocido,
  dato requerido nulo/vacío o valor inválido devuelven no disponible.
- `OrderPlacedEmailRendererTest`: asunto `Nuevo pedido #xxxxxx`, cuerpo con número de pedido y URL,
  destinatario correcto.
- `SellerNotificationServiceTest` (repositorio, clientes, `EmailSender` y `EmailSender` simulados):
  no `order.placed` no envía ni registra; `messageId` duplicado no envía; 404 y contacto no
  disponible registran `Delivery` `FAILED` y devuelven `CONTACT_UNAVAILABLE`; WhatsApp exitoso
  registra `WHATSAPP` `SENT`; email exitoso registra `EMAIL` `SENT` y usa el asunto/cuerpo; fallo de
  WhatsApp/SMTP/account API transitorio propaga excepción y revierte sin dejar entrega `SENT`;
  `insertIfAbsent` concurrente devuelve `0` y no envía.
- `SellerNotificationListenerTest`: éxito/duplicado/ignorado hace ACK; `CONTACT_UNAVAILABLE` y
  `InvalidSellerNotificationException` publican en `seller.notify.dlq` y hacen ACK sin reintentos;
  fallo transitorio en intentos 1..4 publica en `seller.notify.retry` y hace ACK; intento 5 publica
  en DLQ y hace ACK; fallo de publicación en retry/DLQ hace NACK con requeue.
- Pruebas existentes: se actualizan las que dependían de `SellerNotificationService`/`OUT_OF_BAND` y
  se elimina `LoggingOutOfBandSenderTest`.
- Ninguna prueba contacta WhatsApp Cloud API, `fes-account-api`, SMTP real, RabbitMQ real ni Kafka
  real (RF-30, RF-34, RF-35, RF-39).

## 11. Verificación y alcance no modificado

- `./mvnw verify` en verde (Checkstyle, tests y JaCoCo) tras aplicar `/clean-code-guard`.
- Comprobar que no hay controllers ni mappings HTTP nuevos (RF-38), que `/notifications/feed`,
  Actuator, health checks, métricas y variables existentes no cambiaron (RF-39), que no se declaró
  topología RabbitMQ, que no se usa Kafka para la notificación y que no se agregaron secretos (RF-34,
  RF-35).
- Comprobar que solo se escribe en `deliveries` de la base `notifications` (RF-36, RF-37) y que
  `docs/whatsapp-cloud-api.md` cubre app/WABA, número emisor, token, plantilla, variables,
  verificación y reutilización de SMTP (RF-40, RF-41, RF-42).
- Demos manuales descritas en los criterios de finalización de `spec.md`.

## 12. Trazabilidad RF → plan

| RF | Sección del plan |
|---|---|
| RF-1, RF-2, RF-3 | §2, §6, §7, §10 |
| RF-4, RF-8 | §4, §5, §10 |
| RF-5, RF-6, RF-7 | §5, §10 |
| RF-9, RF-10, RF-11, RF-12, RF-13 | §4, §6, §10 |
| RF-14 | §5, §6, §10 |
| RF-15, RF-16 | §3, §10 |
| RF-17, RF-18, RF-19, RF-20 | §6, §7, §9, §10 |
| RF-21, RF-22, RF-23 | §4, §6, §7, §10 |
| RF-24, RF-25, RF-26 | §5, §6, §7, §10 |
| RF-27, RF-28, RF-29 | §6, §7, §10 |
| RF-30, RF-31, RF-32, RF-33 | §2, §7, §10 |
| RF-34, RF-35 | §2, §11 |
| RF-36, RF-37 | §4, §6, §11 |
| RF-38, RF-39 | §2, §3, §9, §11 |
| RF-40, RF-41, RF-42 | §8, §10, §11 |
