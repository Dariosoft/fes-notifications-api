# Tasks 010 — Notificación automática del pedido al vendedor por WhatsApp o email

Alcance: consumidor `seller.notify` para `order.placed`, contrato `OrderPlacedMessage` con
`orderNumber` y `totalsByCurrency`, consulta de `shop_specs` (objeto único por tienda), envío real
por WhatsApp Cloud API o SMTP existente según `contactMethod`, idempotencia por `messageId` en
`deliveries`, intento fallido y DLQ directo para
ausencias no transitorias, reintentos existentes, configuración fail-fast y documentación manual de
WhatsApp. Sin nuevos endpoints HTTP, sin cambios en `fes-account-api`/`fes-order-api`, sin tocar el
feed ni la topología RabbitMQ. Implementar con `/spring-boot-project-creator` Layered,
`/spring-boot-layered-template` y `/clean-code-guard`.

## Fase A — Contrato, codec y configuración fail-fast

- [x] **T1. Crear DTO `OrderPlacedMessage`, excepción de mensaje inválido y codec.** Cubre RF-1,
  RF-2, RF-3, RF-30, RF-31, RF-32, RF-33.
  Done when: existen `messaging/rabbit/model/dto/OrderPlacedMessage.java` con `eventId`, `eventType`,
  `occurredAt`, `orderId`, `tenantId`, `items`, `totalsByCurrency` (`[{currency,total}]`),
  `orderNumber` y los campos legados `total`/`currency` solo para pedidos de una única moneda,
  `exception/InvalidSellerNotificationException.java` y
  `messaging/rabbit/codec/OrderPlacedMessageCodec.java`; el codec devuelve vacío si `eventType !=
  "order.placed"`, normaliza `orderNumber` al formato visible `#xxxxxx`, y lanza
  `InvalidSellerNotificationException` ante JSON inválido o falta/invalidez de `orderId`, `tenantId`
  u `orderNumber`; `./mvnw compile` pasa.

- [x] **T2. Probar `OrderPlacedMessageCodec`.** Cubre RF-1, RF-2, RF-3, RF-30, RF-31, RF-32, RF-33.
  Done when: `OrderPlacedMessageCodecTest` acepta el contrato completo con `orderNumber` y
  `totalsByCurrency` (incluido el caso sin `total`/`currency` legados), normaliza `#xxxxxx`, ignora
  otros `eventType` y rechaza con
  `InvalidSellerNotificationException` JSON malformado/no objeto y falta o invalidez de `orderId`,
  `tenantId` y `orderNumber`; el test queda verde sin conexiones externas.

- [x] **T3. Crear `NotificationProperties` con validación fail-fast y bindings en
  `application.yaml`.** Cubre RF-15, RF-16, RF-39.
  Done when: `config/NotificationProperties.java` enlaza `app.notifications.*` con
  `WHATSAPP_API_BASE_URL`, `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`,
  `WHATSAPP_TEMPLATE_NAME`, `WHATSAPP_TEMPLATE_LANGUAGE`, `ACCOUNT_API_BASE_URL` y
  `PUBLIC_STORE_BASE_URL` sin valores por defecto; la validación exige no vacíos y URLs `http/https`
  absolutas, y lanza `IllegalStateException` nombrando la variable inválida sin incluir el valor del
  token; `application.yaml` conserva las variables existentes y `./mvnw compile` pasa.

- [x] **T4. Probar la validación de arranque de configuración.** Cubre RF-15, RF-16.
  Done when: `NotificationPropertiesTest` comprueba que valores válidos pasan y que cada variable
  ausente, vacía o con URL inválida falla con mensaje visible que nombra la variable y nunca expone
  `WHATSAPP_ACCESS_TOKEN`; el test queda verde.

## Fase B — Clientes externos

- [x] **T5. Crear `ShopSpec`, `ShopSpecsNotFoundException` y `AccountShopSpecsClient`.** Cubre RF-4,
  RF-8, RF-23, RF-25.
  Done when: existen `client/ShopSpec.java` con `id`, `shopId`, `whatsappPhone`, `contactEmail` y
  `contactMethod`, `exception/ShopSpecsNotFoundException.java` y
  `client/AccountShopSpecsClient.java` que ejecuta
  `GET {ACCOUNT_API_BASE_URL}/accounts/shop-specs/by-account/{accountId}` con `RestClient`, parsea
  el objeto único (no lista), lanza `ShopSpecsNotFoundException` en 404 y excepción transitoria en
  5xx/red/respuesta ilegible; no escribe nada; `./mvnw compile` pasa.

- [x] **T6. Probar `AccountShopSpecsClient`.** Cubre RF-4, RF-8, RF-23, RF-25.
  Done when: `AccountShopSpecsClientTest` con servidor HTTP simulado verifica la ruta y parseo del
  objeto `{id, shopId, whatsappPhone, contactEmail, contactMethod}`, 404 →
  `ShopSpecsNotFoundException` y 5xx/error de red → excepción transitoria, sin red real ni
  escrituras.

- [x] **T7. Implementar `WhatsAppCloudApiClient`.** Cubre RF-9, RF-10, RF-11, RF-12, RF-13, RF-21.
  Done when: `client/WhatsAppCloudApiClient.java` hace
  `POST {WHATSAPP_API_BASE_URL}/{WHATSAPP_PHONE_NUMBER_ID}/messages` con
  `Authorization: Bearer {WHATSAPP_ACCESS_TOKEN}` y cuerpo de plantilla `messaging_product:
  "whatsapp"`, `to`, `type: "template"`, `template.name`, `template.language.code` y componente
  `body` con parámetros `{{1}}` = `#xxxxxx` y `{{2}}` = URL del pedido; lanza excepción transitoria
  en status no 2xx/red y no registra el token; `./mvnw compile` pasa.

- [x] **T8. Probar `WhatsAppCloudApiClient`.** Cubre RF-9, RF-10, RF-11, RF-12, RF-13, RF-21.
  Done when: `WhatsAppCloudApiClientTest` con servidor HTTP simulado verifica URL, header Bearer,
  payload de plantilla con nombre/idioma y orden de parámetros `#xxxxxx` y URL, y que 4xx/5xx/red
  lanzan excepción transitoria sin exponer el token en logs; el test queda verde.

## Fase C — Resolución de contacto y correo

- [x] **T9. Crear `DeliveryChannel` y `ShopContactResolver`.** Cubre RF-5, RF-6, RF-7, RF-8, RF-24,
  RF-26.
  Done when: existen `model/enums/DeliveryChannel.java` con `WHATSAPP`, `EMAIL` y `UNKNOWN`, y
  `service/ShopContactResolver.java` que lee `contactMethod` (`email`/`whatsapp`), usa
  `whatsappPhone` (valida E.164) para WhatsApp o `contactEmail` (valida email) para email, y
  devuelve resultado no disponible si `contactMethod` es inválido o el dato requerido es
  nulo/vacío/inválido; `./mvnw compile` pasa.

- [x] **T10. Probar `ShopContactResolver`.** Cubre RF-5, RF-6, RF-7, RF-8, RF-24, RF-26.
  Done when: `ShopContactResolverTest` cubre `contactMethod` `whatsapp` con `whatsappPhone`,
  `contactMethod` `email` con `contactEmail`, valores válidos e inválidos, dato requerido
  nulo/vacío y `contactMethod` ausente/desconocido devolviendo no disponible.

- [x] **T11. Crear `OrderPlacedEmailRenderer`.** Cubre RF-14.
  Done when: `service/OrderPlacedEmailRenderer.java` construye un `EmailMessage` con destinatario
  `contactEmail`, asunto `Nuevo pedido #xxxxxx` y cuerpo simple en español con número de pedido y
  URL del pedido; `./mvnw compile` pasa.

- [x] **T12. Probar `OrderPlacedEmailRenderer`.** Cubre RF-14.
  Done when: `OrderPlacedEmailRendererTest` verifica destinatario, asunto exacto `Nuevo pedido
  #xxxxxx` y cuerpo con número de pedido y URL.

## Fase D — Orquestación, idempotencia y consumidor

- [x] **T13. Implementar en `SellerNotificationService` el filtrado, idempotencia por `messageId`,
  consulta de `shop_specs`, resolución de contacto y registro de `Delivery`.** Cubre RF-3, RF-17,
  RF-18, RF-19, RF-23, RF-24, RF-25, RF-26, RF-36, RF-37.
  Done when: `process(...)` devuelve resultados `DELIVERED`, `DUPLICATE`, `IGNORED`,
  `CONTACT_UNAVAILABLE`; ignora `eventType != "order.placed"` sin registrar; corta duplicados por
  `existsByMessageId`/`insertIfAbsent`; registra intento fallido `FAILED` con canal conocido o
  `UNKNOWN` ante 404 o contacto no disponible sin lanzar excepción; registra `Delivery` `SENT` con
  canal real antes del envío; propaga fallos transitorios para rollback; solo usa
  `deliveries` de `notifications`; `./mvnw compile` pasa.

- [x] **T14. Conectar envíos reales de WhatsApp y email en `SellerNotificationService` y retirar la
  entrega `OUT_OF_BAND` de log.** Cubre RF-9, RF-10, RF-11, RF-12, RF-13, RF-14, RF-20, RF-21,
  RF-22.
  Done when: el servicio envía la plantilla con `WhatsAppCloudApiClient` si el canal es `WHATSAPP` y
  el correo con `OrderPlacedEmailRenderer` + `EmailSender` existente si es `EMAIL`; se eliminan
  `client/LoggingOutOfBandSender.java`, `client/OutOfBandSender.java`,
  `client/OutOfBandNotification.java` y `LoggingOutOfBandSenderTest` por quedar sin uso; no se
  duplica la notificación; `./mvnw compile` pasa.

- [x] **T15. Probar el camino feliz, idempotencia y canales de `SellerNotificationService`.** Cubre
  RF-9, RF-10, RF-11, RF-12, RF-13, RF-14, RF-17, RF-18, RF-19, RF-20, RF-26, RF-37.
  Done when: `SellerNotificationServiceTest` con repositorio, clientes y `EmailSender` simulados
  verifica que WhatsApp registra `WHATSAPP`/`SENT` y envía `#xxxxxx` + URL; email registra
  `EMAIL`/`SENT` con asunto/cuerpo; duplicado por `messageId` no envía; `insertIfAbsent == 0` no
  envía; `eventType` distinto no registra ni envía; no hay entrega `OUT_OF_BAND`.

- [x] **T16. Probar fallos del `SellerNotificationService`.** Cubre RF-21, RF-22, RF-23, RF-24,
  RF-25, RF-26, RF-27.
  Done when: `SellerNotificationServiceTest` comprueba que 404 y contacto no disponible registran
  `Delivery` `FAILED` y devuelven `CONTACT_UNAVAILABLE`; que fallos de WhatsApp, SMTP o `shop_specs`
  transitorio propagan excepción y no dejan entrega `SENT`; y que no se escribe en pedidos, cuentas
  ni `shop_specs`.

- [x] **T17. Actualizar `SellerNotificationListener` para resultados, DLQ directo y reintentos.**
  Cubre RF-3, RF-19, RF-24, RF-25, RF-26, RF-27, RF-28, RF-29, RF-30, RF-31, RF-32, RF-33.
  Done when: `DELIVERED`/`DUPLICATE`/`IGNORED` hacen ACK; `CONTACT_UNAVAILABLE` e
  `InvalidSellerNotificationException` publican en `seller.notify.dlq` y hacen ACK sin reintentos;
  fallo transitorio en intentos 1..4 publica en `seller.notify.retry` y confirma; intento 5 publica
  en DLQ y confirma; fallo al publicar en retry o DLQ hace NACK con requeue; `RetryAttempts` y
  `DeadLetterPublisher` se conservan sin cambios; `./mvnw compile` pasa.

- [x] **T18. Probar `SellerNotificationListener`.** Cubre RF-3, RF-19, RF-24, RF-25, RF-26, RF-27,
  RF-28, RF-29, RF-30, RF-31, RF-32, RF-33.
  Done when: `SellerNotificationListenerTest` con `Channel`, servicio, `RetryAttempts` y
  `DeadLetterPublisher` simulados cubre ACK en éxito/duplicado/ignorado, DLQ+ACK sin reintento para
  inválido y contacto no disponible, retry+ACK en intentos 1..4, DLQ+ACK en intento 5 y NACK con
  requeue si falla publicar.

## Fase E — Documentación y verificación

- [x] **T19. Crear `docs/whatsapp-cloud-api.md`.** Cubre RF-40, RF-41, RF-42.
  Done when: el documento describe app/WABA, número emisor y `WHATSAPP_PHONE_NUMBER_ID`, generación y
  manejo de `WHATSAPP_ACCESS_TOKEN`, plantilla aprobada con `{{1}}` = `#xxxxxx` y `{{2}}` = URL del
  pedido en cuerpo y/o botón URL (`WHATSAPP_TEMPLATE_NAME`, `WHATSAPP_TEMPLATE_LANGUAGE`), variables
  de entorno requeridas, verificación de la integración, fallo rápido de arranque y que `EMAIL`
  reutiliza la configuración SMTP existente `SMTP_*` sin secretos ni pasos manuales nuevos.

- [x] **T20. Aplicar `/clean-code-guard` y ejecutar la verificación completa.** Cubre RF-34, RF-35,
  RF-36, RF-37, RF-38, RF-39.
  Done when: `./mvnw verify` queda en verde (Checkstyle, tests y JaCoCo), no hay controllers ni
  endpoints HTTP nuevos, `/notifications/feed` y Actuator/health/métricas y variables de entorno
  existentes no cambiaron, no se declara topología RabbitMQ, no se usa Kafka para la notificación y
  las pruebas no contactan WhatsApp, SMTP, `fes-account-api` ni RabbitMQ reales.
