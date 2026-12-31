# Spec 010 — Notificación automática del pedido al vendedor por WhatsApp o email

## Contexto y objetivo

Cuando un comprador realiza un pedido, el vendedor necesita recibir un aviso fuera de la aplicación
con el número de pedido y el enlace para verlo. Este servicio ya consume la cola RabbitMQ
`seller.notify` para la notificación out-of-band y ya dispone de configuración de cuenta y tienda en
`fes-account-api`. Esta iteración reemplaza la entrega de log `OUT_OF_BAND` de `order.placed` por un
envío real según el método de contacto configurado en la tienda: WhatsApp Cloud API al teléfono de la
tienda o email simple por el SMTP existente a `contact_email`. Registra una única entrega
idempotente por `messageId` con el canal real usado, aplica la política existente de reintentos de
`seller.notify` y documenta la configuración manual de WhatsApp Cloud API. El servicio sigue siendo
un consumidor de solo lectura: no crea pedidos, no administra cuentas ni tiendas, no modifica
`fes-account-api` ni `fes-order-api` y no construye la pantalla del pedido.

## Usuarios / actores

- Vendedor, que recibe el aviso del pedido en su WhatsApp o en su email y puede abrir el enlace del
  pedido.
- `fes-order-api`, que publica `order.placed` en `seller.notify` con el contrato `OrderPlacedMessage`
  (`eventId`, `eventType`, `occurredAt`, `orderId`, `tenantId`, `items`, `totalsByCurrency`,
  `orderNumber` y, solo para pedidos de una única moneda, `total` y `currency`).
- `fes-account-api`, que expone la lectura interna
  `GET /accounts/shop-specs/by-account/{accountId}` con la única fila `shop_specs` de la tienda
  (`id`, `shop_id`, `whatsapp_phone`, `contact_email`, `contact_method`) y que crea esa fila al crear
  la tienda.
- WhatsApp Cloud API, proveedor que acepta o rechaza el envío de la plantilla.
- Servidor SMTP existente, que acepta o rechaza el correo del pedido.
- Equipo de operaciones e infraestructura, que configura la app/WABA, el número emisor, el token, la
  plantilla aprobada, las variables de entorno y el SMTP existente.

## Historias de usuario

- H1: Como vendedor quiero recibir un aviso automático del pedido por el canal configurado en mi
  tienda para enterarme sin abrir el panel.
- H2: Como vendedor quiero que el aviso incluya el número de pedido visible y el enlace para ver el
  pedido.
- H3: Como operador quiero que una reentrega del mismo mensaje no provoque un segundo aviso.
- H4: Como operador quiero que los fallos transitorios se reintenten con la política existente y
  terminen en la cola de descarte.
- H5: Como operador quiero que una tienda sin el dato de contacto requerido o inexistente termine en
  la cola de descarte sin reintentos.
- H6: Como operador quiero disponer de documentación para configurar manualmente app/WABA, número
  emisor, token, plantilla y verificación en WhatsApp Cloud API, sabiendo que el canal de email
  reutiliza el SMTP existente.

## Requisitos funcionales (criterios de aceptación en EARS)

- RF-1: EL SISTEMA consumirá los mensajes publicados en la cola RabbitMQ `seller.notify` del exchange
  `orders` aceptando en el cuerpo el contrato `OrderPlacedMessage` con `eventId`, `eventType`,
  `occurredAt`, `orderId`, `tenantId`, `items`, `totalsByCurrency` (`[{currency,total}]`),
  `orderNumber` y, solo para pedidos de una única moneda, los campos legados `total` y `currency`.
- RF-2: CUANDO reciba un mensaje de `seller.notify`, EL SISTEMA solo procesará la notificación del
  pedido cuando `eventType` sea exactamente `order.placed`.
- RF-3: SI el `eventType` del mensaje de `seller.notify` no es `order.placed`, ENTONCES EL SISTEMA no
  enviará WhatsApp ni email, no registrará entrega y confirmará el mensaje.
- RF-4: CUANDO reciba un `order.placed`, EL SISTEMA consultará
  `GET {ACCOUNT_API_BASE_URL}/accounts/shop-specs/by-account/{accountId}` usando el `tenantId` del
  evento como `accountId` (salida: un único objeto con `id`, `shopId`, `whatsappPhone`,
  `contactEmail` y `contactMethod`).
- RF-5: EL SISTEMA elegirá el canal según el campo `contactMethod` del objeto `shop_specs`
  (`whatsapp` o `email`).
- RF-6: DONDE `contactMethod` sea `whatsapp`, EL SISTEMA usará `whatsappPhone` como teléfono
  destinatario de la tienda.
- RF-7: DONDE `contactMethod` sea `email`, EL SISTEMA usará `contactEmail` como dirección
  destinataria.
- RF-8: EL SISTEMA reflejará el contrato consumido de `shop_specs`: una única fila por tienda con
  columnas `id`, `shop_id`, `whatsapp_phone`, `contact_email` y `contact_method`, creada por
  `fes-account-api` al crear la tienda con `contact_email` igual al email del vendedor,
  `contact_method` en `email` y `whatsapp_phone` nulo; no implementará cambios en `fes-account-api`.
- RF-9: DONDE el método de contacto sea `whatsapp`, EL SISTEMA enviará por WhatsApp Cloud API la
  plantilla aprobada al teléfono destinatario usando `WHATSAPP_PHONE_NUMBER_ID` como número emisor
  (salida: mensaje aceptado por WhatsApp Cloud API).
- RF-10: EL SISTEMA usará la plantilla aprobada indicada por `WHATSAPP_TEMPLATE_NAME` en el idioma
  indicado por `WHATSAPP_TEMPLATE_LANGUAGE`.
- RF-11: EL SISTEMA usará en `{{1}}` de la plantilla el `orderNumber` visible con formato `#xxxxxx`
  incluido en `OrderPlacedMessage`.
- RF-12: EL SISTEMA usará en `{{2}}` de la plantilla la URL
  `{PUBLIC_STORE_BASE_URL}/pedidos/{orderId}`.
- RF-13: EL SISTEMA construirá la URL del pedido como
  `{PUBLIC_STORE_BASE_URL}/pedidos/{orderId}` con el `orderId` del mensaje.
- RF-14: DONDE `contactMethod` sea `email`, EL SISTEMA enviará por el SMTP existente un correo
  simple a `contactEmail` con asunto `Nuevo pedido #xxxxxx` y cuerpo con el número de pedido y la URL
  del pedido (salida: correo aceptado por el servidor SMTP).
- RF-15: EL SISTEMA obtendrá la configuración de WhatsApp Cloud API desde `WHATSAPP_API_BASE_URL`,
  `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_TEMPLATE_NAME` y
  `WHATSAPP_TEMPLATE_LANGUAGE`, la de cuentas desde `ACCOUNT_API_BASE_URL` y la de tienda pública
  desde `PUBLIC_STORE_BASE_URL`.
- RF-16: SI falta o es inválida alguna variable `WHATSAPP_API_BASE_URL`,
  `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_TEMPLATE_NAME`,
  `WHATSAPP_TEMPLATE_LANGUAGE`, `ACCOUNT_API_BASE_URL` o `PUBLIC_STORE_BASE_URL`, ENTONCES EL SISTEMA
  no iniciará y dejará el error visible en el pod.
- RF-17: CUANDO el envío por WhatsApp Cloud API o por SMTP sea aceptado, EL SISTEMA registrará una
  única `Delivery` para el `messageId` con el canal real usado `WHATSAPP` o `EMAIL`.
- RF-18: EL SISTEMA mantendrá la idempotencia de la notificación por `messageId` en su base
  `notifications`.
- RF-19: SI llega una reentrega de un `order.placed` cuyo `messageId` ya tiene una entrega registrada,
  ENTONCES EL SISTEMA no enviará una segunda notificación y confirmará el mensaje.
- RF-20: EL SISTEMA reemplazará para `order.placed` la entrega `OUT_OF_BAND` de log
  (`LoggingOutOfBandSender`) por el envío real de WhatsApp o email, sin duplicar la notificación.
- RF-21: SI WhatsApp Cloud API rechaza el envío o no está disponible, ENTONCES EL SISTEMA no
  registrará la entrega como realizada.
- RF-22: SI el servidor SMTP rechaza el envío o no está disponible, ENTONCES EL SISTEMA no registrará
  la entrega como realizada.
- RF-23: SI la consulta de `shop_specs` falla por indisponibilidad o error transitorio, ENTONCES EL
  SISTEMA no registrará la entrega como realizada y programará un nuevo intento.
- RF-24: SI `contactMethod` es `whatsapp` y `whatsappPhone` es nulo/vacío o no utilizable, o si
  `contactMethod` es `email` y `contactEmail` es nulo/vacío o no utilizable, ENTONCES EL SISTEMA no
  enviará la notificación, registrará el intento fallido, confirmará el mensaje y lo publicará
  directamente en `seller.notify.dlq` sin reintentos.
- RF-25: SI `GET /accounts/shop-specs/by-account/{accountId}` responde 404, ENTONCES EL SISTEMA no
  enviará la notificación, registrará el intento fallido, confirmará el mensaje y lo publicará
  directamente en `seller.notify.dlq` sin reintentos.
- RF-26: SI `contactMethod` no es un valor válido (`whatsapp` o `email`), ENTONCES EL SISTEMA no
  enviará la notificación, registrará el intento fallido, confirmará el mensaje y lo publicará
  directamente en `seller.notify.dlq` sin reintentos.
- RF-27: SI el procesamiento falla de forma transitoria y quedan intentos disponibles, ENTONCES EL
  SISTEMA no confirmará el mensaje hasta programar un nuevo intento con la política existente de
  `seller.notify`.
- RF-28: EL SISTEMA permitirá un máximo de 5 intentos totales de procesamiento por mensaje.
- RF-29: CUANDO se agoten los 5 intentos totales, EL SISTEMA moverá el mensaje a `seller.notify.dlq`
  y confirmará la recepción.
- RF-30: SI el mensaje de `seller.notify` no es JSON válido, ENTONCES EL SISTEMA no enviará
  notificación y lo moverá a `seller.notify.dlq` sin reintentos.
- RF-31: SI el mensaje `order.placed` carece de un `orderId` utilizable, ENTONCES EL SISTEMA no
  enviará notificación y lo moverá a `seller.notify.dlq` sin reintentos.
- RF-32: SI el mensaje `order.placed` carece de un `tenantId` utilizable, ENTONCES EL SISTEMA no
  enviará notificación y lo moverá a `seller.notify.dlq` sin reintentos.
- RF-33: SI el mensaje `order.placed` carece de un `orderNumber` utilizable, ENTONCES EL SISTEMA no
  enviará notificación y lo moverá a `seller.notify.dlq` sin reintentos.
- RF-34: EL SISTEMA no entregará la misma notificación por Kafka y por RabbitMQ: el feed en vivo
  seguirá saliendo de Kafka y la notificación del pedido de `seller.notify`.
- RF-35: EL SISTEMA no usará Kafka para enviar la notificación del pedido.
- RF-36: EL SISTEMA no escribirá ni modificará pedidos, pagos, productos, cuentas ni `shop_specs`.
- RF-37: EL SISTEMA registrará las entregas únicamente en su base `notifications`.
- RF-38: EL SISTEMA no expondrá endpoints HTTP nuevos de ventas ni de notificaciones por WhatsApp o
  email.
- RF-39: EL SISTEMA conservará `/notifications/feed`, las variables de entorno existentes, los health
  checks y las métricas.
- RF-40: EL SISTEMA añadirá la documentación de configuración manual en `docs/whatsapp-cloud-api.md`.
- RF-41: La documentación describirá la configuración de app/WABA, el número emisor, el token, la
  plantilla aprobada con las variables `{{1}}` y `{{2}}` en cuerpo y/o botón URL, las variables de
  entorno y la verificación de la integración.
- RF-42: La documentación indicará que el canal `EMAIL` reutiliza la configuración SMTP existente
  (`SMTP_*`) sin secretos ni pasos manuales nuevos para SMTP.

## Requisitos no funcionales

- Las pruebas automatizadas no realizan llamadas reales a WhatsApp Cloud API, a `fes-account-api`, a
  un servidor SMTP real ni a un broker RabbitMQ real.
- El `WHATSAPP_ACCESS_TOKEN` y las credenciales SMTP no se registran en logs ni se muestran en
  respuestas.
- Los mensajes visibles al usuario están en español; la documentación técnica del repositorio sigue
  la convención de idioma del proyecto.
- El envío es asíncrono: `fes-order-api` publica `order.placed` y no espera la respuesta de WhatsApp
  Cloud API ni del SMTP.
- La configuración de WhatsApp, de `fes-account-api` y de la tienda pública se valida al arranque y
  falla de forma rápida con un error visible en el pod si falta o es inválida.
- La topología RabbitMQ (`orders`, `seller.notify`, `seller.notify.retry`, `seller.notify.dlq`)
  pertenece a `fes-infra`; el servicio la respeta y no la declara.
- La integración con WhatsApp Cloud API usa la configuración de entorno indicada y no introduce
  secretos en el repositorio.
- El canal `EMAIL` reutiliza el puerto `EmailSender` y la configuración SMTP existente sin secretos ni
  variables SMTP nuevas.
- La aplicación mantiene la verificación completa, los health checks y la telemetría vigentes.

## Casos límite

- Mensaje de `seller.notify` con `eventType` distinto de `order.placed`: no se envía notificación, no
  se registra entrega y se confirma el mensaje.
- Mensaje que no es JSON válido: se rechaza sin envío y se mueve a `seller.notify.dlq` sin
  reintentos.
- `orderId` ausente o no utilizable: se rechaza sin envío y se mueve a `seller.notify.dlq` sin
  reintentos.
- `tenantId` ausente o no utilizable: se rechaza sin envío y se mueve a `seller.notify.dlq` sin
  reintentos.
- `orderNumber` ausente o no utilizable: se rechaza sin envío y se mueve a `seller.notify.dlq` sin
  reintentos.
- Tienda inexistente (`GET /accounts/shop-specs/by-account/{accountId}` responde 404): se registra el
  intento fallido, se mueve a `seller.notify.dlq` sin reintentos y se confirma.
- Tienda con `contactMethod` ausente o inválido (distinto de `whatsapp` o `email`): se registra el
  intento fallido, se mueve a `seller.notify.dlq` sin reintentos y se confirma.
- Tienda con `contactMethod == "whatsapp"` y `whatsappPhone` nulo, vacío o inválido: se registra el
  intento fallido, se mueve a `seller.notify.dlq` sin reintentos y se confirma.
- Tienda con `contactMethod == "email"` y `contactEmail` nulo, vacío o inválido: se registra el
  intento fallido, se mueve a `seller.notify.dlq` sin reintentos y se confirma.
- Fallo transitorio o indisponibilidad de `GET /accounts/shop-specs/by-account/{accountId}` (5xx,
  timeout, red): no se registra la entrega como realizada y se reintenta según la política existente.
- Fallo o indisponibilidad de WhatsApp Cloud API en los intentos 1 a 4: no se registra la entrega y
  se programa el siguiente intento por `seller.notify.retry`.
- Fallo o indisponibilidad del SMTP en los intentos 1 a 4: no se registra la entrega y se programa el
  siguiente intento por `seller.notify.retry`.
- Fallo en el quinto intento: no se registra la entrega y el mensaje se mueve a `seller.notify.dlq`.
- Reentrega del mismo `messageId` ya entregado, incluso concurrente: no produce un segundo envío y el
  mensaje se confirma.
- Si falla la publicación en `seller.notify.retry` o `seller.notify.dlq`, el mensaje no se pierde: no
  se confirma y queda disponible para reentrega del broker.
- Variables `WHATSAPP_API_BASE_URL`, `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`,
  `WHATSAPP_TEMPLATE_NAME`, `WHATSAPP_TEMPLATE_LANGUAGE`, `ACCOUNT_API_BASE_URL` o
  `PUBLIC_STORE_BASE_URL` ausentes o inválidas: el servicio no arranca y el error queda visible en el
  pod.
- Plantilla aprobada con variables `{{1}}` (`#xxxxxx`) y `{{2}}` (URL del pedido) en cuerpo y/o botón
  URL: el envío respeta ese orden y formato.

## Fuera de alcance

- Crear pedidos, decidir estados, timeline, totales, ítems o stock (`fes-order-api`).
- Implementar o modificar el contrato de `fes-order-api`; solo se consume `OrderPlacedMessage` con
  `orderNumber` agregado.
- Implementar o modificar `fes-account-api` o la creación y valores por defecto de `shop_specs`; solo
  se refleja el contrato consumido.
- Administrar direcciones, cuentas ni configurar `shop_specs` (`fes-account-api`, `fes-panel-api`,
  `fes-panel-web`).
- Construir o servir la pantalla del pedido (`fes-client-web`).
- Exponer endpoints de ventas o de notificaciones por WhatsApp o email.
- Declarar o modificar la topología RabbitMQ (`orders`, `seller.notify`, `seller.notify.retry`,
  `seller.notify.dlq`); pertenece a `fes-infra`.
- Definir o aprobar la plantilla en WhatsApp Business Manager; la plantilla se configura manualmente
  fuera del código.
- Enviar plantillas distintas según tienda, idioma o tipo de evento, o incluir imágenes, documentos o
  adjuntos.
- Crear plantillas de email configurables o un motor de plantillas de email; el correo del pedido es
  un mensaje simple fijo.
- Gestionar webhooks de estado de entrega, lectura o rebotes de WhatsApp Cloud API.
- Cambiar la configuración SMTP existente, agregar secretos SMTP nuevos o agregar pasos manuales
  nuevos para SMTP.
- Administrar secretos, manifiestos o la documentación de infraestructura; pertenecen a `fes-infra`.
- Cambiar el contrato existente de `/notifications/feed`, las variables de entorno existentes, los
  health checks o las métricas.
- Usar Kafka para el envío de la notificación del pedido.
- Enviar mensajes reales a WhatsApp, SMTP, `fes-account-api` o RabbitMQ durante las pruebas
  automatizadas.

## Criterios de finalización

- Todos los RF con test automatizado en verde y `./mvnw verify` en verde.
- Demo manual WhatsApp: publicar un `order.placed` válido para una tienda con `contactMethod`
  `whatsapp` y `whatsappPhone` válido, y comprobar que se consulta `shop_specs` y se envía la
  plantilla por WhatsApp Cloud API al teléfono de la tienda con `{{1}}` igual a `#xxxxxx` y `{{2}}`
  igual a la URL del pedido.
- Demo manual email: publicar un `order.placed` válido para una tienda con `contactMethod` `email`
  y comprobar que se envía por el SMTP existente un correo con asunto `Nuevo pedido #xxxxxx`, número
  de pedido y URL del pedido, y que se registra `Delivery` con canal `EMAIL`.
- Demo manual: reenviar el mismo `messageId` y comprobar que no se envía una segunda notificación.
- Demo manual: simular fallo transitorio de WhatsApp Cloud API, del SMTP o de `shop_specs` y
  comprobar los reintentos por `seller.notify.retry` hasta agotar 5 intentos y terminar en
  `seller.notify.dlq`.
- Demo manual: publicar un `order.placed` para una tienda inexistente (404), con `contactMethod`
  inválido o sin el dato de contacto requerido (`whatsappPhone`/`contactEmail`) y comprobar que se
  registra el intento fallido y termina en `seller.notify.dlq` sin reintentos.
- Demo manual: publicar un mensaje inválido o sin `orderId`/`tenantId`/`orderNumber` y comprobar que
  no hay envío y que queda en `seller.notify.dlq` sin reintentos.
- Comprobar que el servicio no arranca con error visible ante la ausencia o invalidez de alguna
  variable de WhatsApp, `ACCOUNT_API_BASE_URL` o `PUBLIC_STORE_BASE_URL`.
- Comprobar que `docs/whatsapp-cloud-api.md` existe y cubre app/WABA, número emisor, token, plantilla
  aprobada con `{{1}}` y `{{2}}`, variables, verificación y reutilización del SMTP existente para
  email.
- Comprobar que `/notifications/feed`, los endpoints de Actuator y las variables de entorno existentes
  no cambiaron.

## Decisiones resueltas

- ~~¿qué campo o cabecera del mensaje de `seller.notify` identifica que el evento es `order.placed` y
  qué campos exactos trae el contrato `OrderPlacedMessage`?~~ → Se usa `OrderPlacedMessage` con
  `eventId`, `eventType`, `occurredAt`, `orderId`, `tenantId`, `items`, `orderNumber` (6 dígitos
  visibles) y `totalsByCurrency` (`[{currency,total}]`); los campos legados `total` y `currency` solo
  están presentes para pedidos de una única moneda. Se filtra por `eventType == "order.placed"`.
- ~~si la tienda no tiene `whatsappPhone` o `GET /accounts/shop-specs/by-account/{accountId}`
  responde 404, ¿el mensaje se mueve a `seller.notify.dlq` sin reintentos o se reintenta hasta agotar
  los 5 intentos?~~ → La ausencia no es transitoria: se registra el intento fallido, se confirma el
  mensaje y se publica directo en `seller.notify.dlq` sin reintentos. `account-api` crea una única
  fila `shop_specs` por tienda con `contact_email` igual al email del vendedor, `contact_method` en
  `email` y `whatsapp_phone` nulo; WhatsApp es opcional en E.164.
- ~~¿el número de pedido de la plantilla es el `orderNumber` visible generado por `fes-order-api`
  (incluido en el mensaje `OrderPlacedMessage`) o el `orderId`, y en qué orden y formato espera la
  plantilla aprobada sus variables?~~ → `{{1}}` es el `orderNumber` visible con formato `#xxxxxx`
  (incluido en `OrderPlacedMessage`) y `{{2}}` es la URL
  `{PUBLIC_STORE_BASE_URL}/pedidos/{orderId}`. La plantilla aprobada tendrá cuerpo con ambas
  variables y/o botón URL.
- ~~para un `order.placed`, ¿se conserva además la entrega existente del canal `OUT_OF_BAND` con
  `LoggingOutOfBandSender` o se reemplaza por la entrega del canal `WHATSAPP`?~~ → Se reemplaza la
  entrega `OUT_OF_BAND` de log (`LoggingOutOfBandSender`) por el envío real; se registra una única
  `Delivery` con el canal real usado (`WHATSAPP` o `EMAIL`), idempotente por `messageId`; no se
  duplica la notificación.
- ~~si falta o es inválida alguna variable `WHATSAPP_API_BASE_URL`, `WHATSAPP_PHONE_NUMBER_ID`,
  `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_TEMPLATE_NAME`, `WHATSAPP_TEMPLATE_LANGUAGE`,
  `ACCOUNT_API_BASE_URL` o `PUBLIC_STORE_BASE_URL`, ¿el servicio debe fallar al arrancar o registrar
  la entrega como fallida y reintentar por `seller.notify.retry` hasta la DLQ?~~ → Si falta o es
  inválida alguna variable de WhatsApp, account o public URL, el servicio no arranca y el error queda
  visible en el pod.
- ~~¿cómo se identifica el teléfono de WhatsApp en `shop_specs`?~~ → `GET
  /accounts/shop-specs/by-account/{accountId}` devuelve un único objeto
  `{id, shopId, whatsappPhone, contactEmail, contactMethod}` (una fila `shop_specs` por tienda con
  `id`, `shop_id`, `whatsapp_phone`, `contact_email`, `contact_method`); el teléfono es
  `whatsappPhone`.
- ~~¿el `contactMethod` condiciona el envío y cómo se elige el canal?~~ → Sí: se lee el campo
  `contactMethod` (`whatsapp` o `email`). Si es `whatsapp`, se envía WhatsApp Cloud API al
  `whatsappPhone`. Si es `email`, se usa el SMTP existente para enviar a `contactEmail` un email
  simple con asunto `Nuevo pedido #xxxxxx` y cuerpo con número de pedido y URL del pedido, registrando
  `Delivery` con canal `EMAIL`.
- ~~¿la documentación técnica requiere configuración manual nueva para SMTP?~~ → No; el canal
  `EMAIL` reutiliza el SMTP existente y sus variables `SMTP_*`. Solo se documenta la configuración
  manual de WhatsApp Cloud API en `docs/whatsapp-cloud-api.md`, indicando la reutilización del SMTP
  existente.

## Dudas abiertas

Ninguna.
