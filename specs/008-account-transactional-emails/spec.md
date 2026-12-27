# Spec 008 — Emails transaccionales de verificación de cuenta y recuperación de contraseña

## Contexto y objetivo

`fes-account-api` necesita enviar correos de verificación de cuenta y de recuperación de contraseña
sin conocer el proveedor ni el detalle del protocolo SMTP. Este servicio ya dispone del puerto
`EmailSender` y su adaptador SMTP, pero no ofrece plantillas ni un consumidor para procesar esas
solicitudes. Esta iteración consume de forma asíncrona los pedidos publicados en RabbitMQ con los
dos correos transaccionales, usando plantillas neutrales en español y el link que construye
`fes-account-api`. El servicio no conoce cuentas, tokens ni pantallas; garantiza idempotencia por
`messageId` y aplica reintentos finitos con cola de descarte sin afectar la operación de cuenta.

## Usuarios / actores

- `fes-account-api`, que publica las solicitudes de envío de los correos de verificación y
  recuperación sin esperar el resultado SMTP ni revertir la operación de cuenta si falla.
- Persona destinataria, que recibe un correo neutral en español con un link de acción.
- Equipo de operaciones e infraestructura, que mantiene el SMTP y la topología RabbitMQ
  (`accounts`, `account.email`, `account.email.retry` y `account.email.dlq`).

## Historias de usuario

- H1: Como `fes-account-api` quiero publicar la solicitud de un correo de verificación de cuenta
  para que la persona confirme su email sin bloquear ni revertir la operación de cuenta.
- H2: Como `fes-account-api` quiero publicar la solicitud de un correo de recuperación de
  contraseña para que la persona pueda restablecerla sin bloquear ni revertir la operación de
  cuenta.
- H3: Como persona destinataria quiero recibir un correo claro en español con el link y la vigencia
  del enlace.
- H4: Como operador quiero que los fallos de envío se reintenten hasta cinco intentos y terminen en
  la cola de descarte sin afectar la cuenta ni la operación de `fes-account-api`.
- H5: Como operador quiero que una reentrega del mismo mensaje no provoque un segundo correo.

## Requisitos funcionales (criterios de aceptación en EARS)

- RF-1: EL SISTEMA consumirá la cola `account.email` alimentada por el exchange `accounts` (topic
  durable) con routing key `account.email`.
- RF-2: EL SISTEMA procesará el envío de correos de cuenta de forma asíncrona sin exponer un
  endpoint HTTP para solicitarlo.
- RF-3: EL SISTEMA aceptará en cada mensaje los campos `messageId`, `template`, `to` y `variables`.
- RF-4: EL SISTEMA aceptará los valores `ACCOUNT_VERIFICATION` y `PASSWORD_RESET` en `template`.
- RF-5: EL SISTEMA aceptará en `variables` los campos `actionUrl`, `expiresInMinutes` y
  `recipientName`.
- RF-6: CUANDO reciba un mensaje válido con `template` `ACCOUNT_VERIFICATION`, EL SISTEMA enviará
  al destinatario un correo con una plantilla neutral en español de verificación de cuenta (salida:
  correo enviado por el puerto SMTP existente).
- RF-7: CUANDO reciba un mensaje válido con `template` `PASSWORD_RESET`, EL SISTEMA enviará al
  destinatario un correo con una plantilla neutral en español de recuperación de contraseña
  (salida: correo enviado por el puerto SMTP existente).
- RF-8: EL SISTEMA incluirá en el cuerpo del correo el `actionUrl` recibido como enlace de acción.
- RF-9: EL SISTEMA incluirá en el cuerpo del correo la vigencia indicada por `expiresInMinutes` en
  minutos.
- RF-10: EL SISTEMA usará `recipientName` como saludo personalizado en el correo.
- RF-11: EL SISTEMA usará el asunto y el cuerpo de la plantilla correspondiente y los mostrará en
  español.
- RF-12: EL SISTEMA aceptará cualquier `actionUrl` HTTP o HTTPS recibido, ya apunte a la tienda de
  un vendedor o al panel.
- RF-13: EL SISTEMA enviará el correo a través del puerto `EmailSender` existente y la configuración
  SMTP vigente.
- RF-14: SI `template` falta o no es uno de los valores admitidos, ENTONCES EL SISTEMA rechazará el
  mensaje sin enviar correo.
- RF-15: SI falta `messageId`, `to`, `actionUrl`, `expiresInMinutes` o `recipientName`, ENTONCES EL
  SISTEMA rechazará el mensaje sin enviar correo.
- RF-16: SI `to` no es una dirección de correo válida, ENTONCES EL SISTEMA rechazará el mensaje sin
  enviar correo.
- RF-17: SI `expiresInMinutes` no es un número entero positivo, ENTONCES EL SISTEMA rechazará el
  mensaje sin enviar correo.
- RF-18: SI `actionUrl` no es una URL HTTP o HTTPS válida, ENTONCES EL SISTEMA rechazará el mensaje
  sin enviar correo.
- RF-19: SI el mensaje no es JSON válido o no cumple la estructura esperada, ENTONCES EL SISTEMA
  rechazará el mensaje sin enviar correo.
- RF-20: CUANDO un mensaje sea inválido, EL SISTEMA lo moverá a `account.email.dlq` sin
  reintentarlo.
- RF-21: SI el servidor SMTP rechaza el envío o no está disponible, ENTONCES EL SISTEMA no
  registrará el correo como enviado.
- RF-22: SI el procesamiento del mensaje falla, ENTONCES EL SISTEMA no confirmará el mensaje como
  procesado.
- RF-23: CUANDO falle el envío SMTP o el procesamiento y queden intentos disponibles, EL SISTEMA
  programará un nuevo intento a través de `account.email.retry` con un TTL de 30 segundos.
- RF-24: EL SISTEMA permitirá un máximo de 5 intentos totales de procesamiento por mensaje.
- RF-25: CUANDO se agoten los 5 intentos totales, EL SISTEMA moverá el mensaje a `account.email.dlq`.
- RF-26: EL SISTEMA identificará cada envío por el campo `messageId` del mensaje.
- RF-27: SI llega una reentrega de un mensaje cuyo `messageId` ya fue enviado, ENTONCES EL SISTEMA
  no enviará un segundo correo y confirmará el mensaje.
- RF-28: EL SISTEMA conservará en su propia base `notifications` el registro de los `messageId`
  enviados para sostener la idempotencia ante reentregas y reinicios.
- RF-29: SI falla el envío SMTP o el procesamiento del mensaje, ENTONCES EL SISTEMA no revertirá ni
  modificará la cuenta ni la operación de `fes-account-api`.
- RF-30: EL SISTEMA no generará ni validará tokens.
- RF-31: EL SISTEMA no construirá los `actionUrl` ni conocerá su destino.
- RF-32: EL SISTEMA no consultará ni modificará cuentas, contraseñas ni sesiones.
- RF-33: EL SISTEMA conservará `/notifications/feed`, las variables de entorno existentes, los
  health checks y las métricas.
- RF-34: EL SISTEMA no agregará secretos nuevos.
- RF-35: EL SISTEMA no usará Kafka para este flujo.

## Requisitos no funcionales

- Las plantillas son neutrales en español y no dependen de la tienda ni del tema del vendedor.
- Los mensajes visibles al usuario están en español.
- El procesamiento es asíncrono: `fes-account-api` publica y continúa sin esperar el envío SMTP.
- El envío reutiliza la configuración SMTP existente sin secretos nuevos.
- Las credenciales SMTP y el contenido del correo no se registran en logs.
- La topología RabbitMQ (`accounts`, `account.email`, `account.email.retry` con TTL de 30 segundos
  y `account.email.dlq` con retención de 14 días) pertenece a `fes-infra`; el servicio la respeta y
  no la declara.
- Las pruebas automatizadas no abren conexiones ni contactan un servidor SMTP real ni un broker
  RabbitMQ real.

## Casos límite

- `template` ausente o distinto de `ACCOUNT_VERIFICATION` y `PASSWORD_RESET`: se rechaza sin envío
  y se mueve a `account.email.dlq` sin reintentos.
- `messageId` ausente o vacío: se rechaza sin envío y se mueve a `account.email.dlq` sin reintentos.
- `to` ausente o con formato inválido: se rechaza sin envío y se mueve a `account.email.dlq` sin
  reintentos.
- `actionUrl` ausente, no HTTP/HTTPS o malformado: se rechaza sin envío y se mueve a
  `account.email.dlq` sin reintentos.
- `expiresInMinutes` ausente, cero, negativo, decimal o no entero: se rechaza sin envío y se mueve a
  `account.email.dlq` sin reintentos.
- `recipientName` ausente o vacío: se rechaza sin envío y se mueve a `account.email.dlq` sin
  reintentos.
- Cuerpo que no es JSON o mensaje con estructura distinta a la esperada: se rechaza sin envío y se
  mueve a `account.email.dlq` sin reintentos.
- `actionUrl` hacia la tienda de un vendedor o hacia el panel: se envía el mismo correo neutral.
- Un fallo SMTP o de procesamiento en los intentos 1 a 4: no se registra el envío y se programa el
  siguiente intento a los 30 segundos por `account.email.retry`.
- Un fallo en el quinto intento: no se registra el envío y el mensaje se mueve a `account.email.dlq`.
- Una reentrega del mismo `messageId` ya enviado, incluso concurrente: no produce un segundo correo y
  el mensaje se confirma.
- Si falla la publicación en `account.email.retry` o `account.email.dlq`, el mensaje no se pierde:
  no se confirma y queda disponible para reentrega del broker.
- Un fallo de SMTP o de procesamiento no revierte la cuenta ni la operación de `fes-account-api`.

## Fuera de alcance

- Exponer `POST /notifications/emails` o cualquier endpoint HTTP para solicitar correos de cuenta.
- Generar, almacenar, validar o expirar tokens de verificación o recuperación.
- Construir links, rutas o `return_to`; `fes-account-api` entrega el `actionUrl`.
- Conocer cuentas, contraseñas, sesiones, login con Google o estado de verificación.
- Implementar o modificar pantallas web, el proxy del panel o la lógica de redirección.
- Exponer historial, consultas o reintentos manuales de correos; solo se persiste lo necesario para
  la idempotencia por `messageId`.
- Cambiar plantillas o asuntos por tienda, aplicar temas de vendedor o incluir imágenes de marca.
- Agregar canales de notificación nuevos o conectar el puerto de email con `seller.notify`.
- Cambiar la configuración SMTP, sus variables de entorno o secretos.
- Declarar o modificar la topología RabbitMQ (`accounts`, `account.email`, `account.email.retry`,
  `account.email.dlq`, TTL o retención); pertenece a `fes-infra`.
- Usar Kafka para este flujo o cambiar el contrato existente de `/notifications/feed`.
- Enviar correos reales durante las pruebas automatizadas.

## Criterios de finalización

- Todos los RF con test automatizado en verde y `./mvnw verify` en verde.
- Demo manual: publicar en el exchange `accounts` con routing key `account.email` un mensaje válido
  de cada template y ver ambos correos en Mailpit.
- Demo manual: publicar un mensaje inválido y comprobar que no hay correo y que queda en
  `account.email.dlq`; apagar el SMTP y comprobar los reintentos por `account.email.retry` a los
  30 segundos hasta agotar 5 intentos y terminar en `account.email.dlq`.
- Demo manual: reentregar el mismo `messageId` y comprobar que no se envía un segundo correo.
- Comprobar que el endpoint `POST /notifications/emails` no existe y que `/notifications/feed` y los
  endpoints de Actuator no cambiaron.

## Decisiones resueltas

- ~~¿el endpoint `POST /notifications/emails` requiere autenticación entre servicios o basta con la
  restricción de red del namespace?~~ → Se elimina el endpoint HTTP; el envío es asíncrono por
  RabbitMQ y no aplica autenticación HTTP.
- ~~¿qué códigos y cuerpo de respuesta HTTP espera `fes-account-api` para el envío exitoso, la
  solicitud inválida y el fallo SMTP?~~ → No existe contrato HTTP ni códigos de respuesta; el
  resultado se maneja en el broker con confirmación, reintentos y cola de descarte.
- ~~¿cómo se solicita el envío y qué contrato tiene el mensaje?~~ → `notifications-api` consume la
  cola RabbitMQ `account.email` del exchange `accounts` (topic durable) con binding/routing key
  `account.email`; el mensaje contiene `messageId`, `template` (`ACCOUNT_VERIFICATION` o
  `PASSWORD_RESET`), `to` y `variables` (`actionUrl`, `expiresInMinutes`, `recipientName`).
- ~~¿qué puerto y plantillas se usan?~~ → Se usa el puerto `EmailSender` SMTP existente y
  plantillas neutrales en español con el mismo contenido y reglas de la spec para ambos templates.
- ~~¿cómo se reintentan los fallos y cuándo se descarta un mensaje?~~ → Reintentos y DLQ con la
  topología declarada por `fes-infra`: `account.email.retry` (TTL 30 s, máximo 5 intentos totales) y
  `account.email.dlq` (retención 14 días). Ante fallo de SMTP o procesamiento no se confirma mientras
  queden intentos; agotados los 5 intentos se mueve a DLQ. Un mensaje inválido no se envía y se mueve
  a DLQ sin reintentos.
- ~~¿cómo se evita un doble envío por reentrega?~~ → Idempotencia por `messageId` con persistencia
  propia en la base `notifications`; una reentrega del mismo mensaje no provoca un segundo envío.
- ~~¿qué ocurre con la cuenta y la operación de `fes-account-api` si falla el SMTP o
  `notifications-api`?~~ → No se revierte ni modifica la cuenta ni la operación; solo se reintenta el
  mensaje y termina en DLQ al agotar los intentos.
- ~~¿qué se conserva y qué tecnología no se usa?~~ → Se conservan el feed `/notifications/feed`,
  SMTP, variables existentes, health checks y métricas. Sin secretos nuevos y sin Kafka para este
  flujo.
- ~~¿`recipientName` era opcional por RF-9 y obligatorio por RF-14?~~ → Se mantiene obligatorio, ya
  que su ausencia es un mensaje inválido que se mueve a DLQ; por eso se usa siempre como saludo
  personalizado.

## Dudas abiertas

Ninguna.
