# Spec 003 — Puerto de envío de emails y adaptador SMTP configurable

## Contexto y objetivo

El servicio todavía no dispone de una capacidad propia para enviar correos electrónicos. Esta
iteración define un puerto de envío de emails y un adaptador SMTP configurable por variables de
entorno, de modo que una funcionalidad posterior pueda solicitar el envío sin conocer el proveedor
ni el detalle del protocolo. El envío queda listo para usarse con Mailpit en local y con Brevo en
producción, sin conectar flujos de notificación ni enviar correos reales en esta entrega.

## Usuarios / actores

- Funcionalidades futuras de notificaciones que consumirán el puerto de envío de emails.
- Equipo de operaciones e infraestructura que configura host, puerto, credenciales, remitente y
  STARTTLS por variables de entorno.
- Equipo de desarrollo que valida el adaptador con pruebas automatizadas sin un servidor SMTP real.
- `fes-infra`, que provee Mailpit en local, los secretos SMTP y los manifiestos de configuración.

## Historias de usuario

- H1: Como desarrollador de una funcionalidad futura quiero enviar un email a través de un puerto
  de envío para desacoplar la lógica de notificaciones del proveedor SMTP.
- H2: Como operador quiero configurar el envío SMTP por variables de entorno para usar Mailpit en
  local y Brevo en producción sin cambiar código.
- H3: Como desarrollador quiero probar el adaptador SMTP sin abrir conexiones reales para mantener
  las pruebas rápidas y aisladas.

## Requisitos funcionales (criterios de aceptación en EARS)

- RF-1: EL SISTEMA expondrá el puerto `com.friendlyeshop.notifications.client.EmailSender` con la
  operación `send(EmailMessage)`.
- RF-2: EL SISTEMA dispondrá del DTO `EmailMessage` con los campos `to`, `subject` y `body`.
- RF-3: EL SISTEMA implementará el puerto `EmailSender` con un adaptador SMTP.
- RF-4: CUANDO se invoque el puerto con un `EmailMessage`, EL SISTEMA enviará el mensaje por SMTP
  al destinatario usando el remitente configurado.
- RF-5: EL SISTEMA obtendrá el host, puerto, usuario, contraseña, remitente, nombre del remitente y
  uso de STARTTLS desde las variables de entorno `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`,
  `SMTP_PASSWORD`, `SMTP_FROM`, `SMTP_FROM_NAME` y `SMTP_STARTTLS`.
- RF-6: DONDE no se definan las variables SMTP, EL SISTEMA usará los valores por defecto locales:
  host `localhost`, puerto `1025`, remitente `no-reply@friendly-e-shop.cloud`, nombre del remitente
  `Friendly E-Shop` y STARTTLS desactivado.
- RF-7: EL SISTEMA iniciará sin abrir una conexión con el servidor SMTP.
- RF-8: DONDE `SMTP_USERNAME` o `SMTP_PASSWORD` no estén definidas o estén vacías, EL SISTEMA
  enviará sin autenticación SMTP.
- RF-9: DONDE `SMTP_STARTTLS` sea `true`, EL SISTEMA exigirá STARTTLS en la conexión SMTP.
- RF-10: DONDE `SMTP_STARTTLS` sea `false` o no esté definida, EL SISTEMA enviará sin STARTTLS.
- RF-11: SI el servidor SMTP rechaza el envío o no está disponible, ENTONCES EL SISTEMA propagará
  el error al invocador sin reportar el envío como exitoso.
- RF-12: EL SISTEMA no conectará el puerto de email con `seller.notify`.
- RF-13: EL SISTEMA no reemplazará `LoggingOutOfBandSender`.
- RF-14: EL SISTEMA no resolverá destinatarios.
- RF-15: EL SISTEMA no creará plantillas de correo.
- RF-16: EL SISTEMA conservará `/notifications`, las variables de entorno existentes, los health
  checks y las métricas.
- RF-17: EL SISTEMA no enviará correos reales durante las pruebas automatizadas.

## Requisitos no funcionales

- El arranque del servicio no abre conexiones con el servidor SMTP.
- Las credenciales SMTP solo se obtienen de variables de entorno y no se registran en logs.
- Las pruebas automatizadas no abren conexiones ni contactan un servidor SMTP real.
- El servicio mantiene la verificación completa y las reglas de calidad vigentes del repositorio.

## Casos límite

- Variables SMTP ausentes: se aplican los valores por defecto locales.
- `SMTP_USERNAME` o `SMTP_PASSWORD` vacías o ausentes: el envío se realiza sin autenticación.
- Solo una de las dos credenciales definida: el envío se realiza sin autenticación.
- `SMTP_STARTTLS=false` o ausente: no se exige STARTTLS.
- Servidor SMTP apagado o inaccesible: la aplicación arranca igualmente y el envío falla de forma
  visible para el invocador.
- Arranque con el servidor SMTP apagado: no se produce ningún intento de conexión.
- Envío durante pruebas automatizadas: no se abre una conexión real.
- Configuración cambiada por variables de entorno: se refleja en la conexión y el remitente sin
  modificar código.

## Fuera de alcance

- Conectar el puerto de email con `seller.notify`.
- Reemplazar `LoggingOutOfBandSender`.
- Enviar correos reales en esta iteración.
- Resolver destinatarios desde `account-api`, pedidos o eventos.
- Crear plantillas, asuntos predefinidos o contenido de correo.
- Adjuntos, reintentos, colas de descarte, rebotes o webhooks del proveedor.
- Cambiar `/notifications`, los endpoints de Actuator, las variables de entorno existentes o el
  esquema de base de datos.
- Modificar manifiestos, secretos o despliegues; Mailpit y Brevo pertenecen a `fes-infra`.
- Implementar envíos por API HTTP de un proveedor.

## Criterios de finalización

- Todos los RF con test automatizado en verde.
- `./mvnw verify` en verde.
- Las pruebas del adaptador SMTP simulan el transporte y no abren conexiones reales.
- La aplicación arranca con el servidor SMTP apagado sin intentar conectarse.

## Dudas abiertas

Ninguna.
