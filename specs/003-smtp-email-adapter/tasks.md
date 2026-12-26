# Tasks 003 — Puerto de envío de emails y adaptador SMTP configurable

Alcance: solo puerto, adaptador SMTP, configuración y pruebas. No se conecta `seller.notify`, no se
reemplaza `LoggingOutOfBandSender` y no se tocan manifiestos ni secretos.

## Fase A — Dependencia y configuración

- [x] **T1. Agregar `spring-boot-starter-mail` a `pom.xml`.** Cubre RF-3, RF-16.
  Done when: `./mvnw validate` resuelve la nueva dependencia, no se agregan otras dependencias y las
  existentes quedan intactas.
- [x] **T2. Agregar la sección `app.smtp` en `src/main/resources/application.yaml`.** Cubre RF-5,
  RF-6, RF-16.
  Done when: `app.smtp` mapea `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM`,
  `SMTP_FROM_NAME` y `SMTP_STARTTLS` con los defaults locales (`localhost`, `1025`, credenciales
  vacías, `no-reply@friendly-e-shop.cloud`, `Friendly E-Shop`, `false`) y las secciones existentes
  quedan sin cambios.
- [x] **T3. Crear `config/SmtpProperties.java`.** Cubre RF-5, RF-6.
  Done when: `@ConfigurationProperties(prefix = "app.smtp")` declara `host`, `port`, `username`,
  `password`, `from`, `fromName` y `starttls` sin duplicar valores por defecto, y `./mvnw compile`
  pasa.
- [x] **T4. Crear `config/SmtpMailConfig.java`.** Cubre RF-5, RF-6, RF-7, RF-8, RF-9, RF-10.
  Done when: `@EnableConfigurationProperties(SmtpProperties.class)` expone un bean `JavaMailSender`
  como `JavaMailSenderImpl` con host, puerto y `defaultEncoding=UTF-8`; deja
  `mail.smtp.auth=true` solo si usuario y contraseña están ambos no vacíos (si no, `false`); asigna
  `mail.smtp.starttls.enable` y `mail.smtp.starttls.required` con el valor de `starttls`; no llama a
  `testConnection()` ni abre conexiones al arrancar.

## Fase B — Contrato del puerto y adaptador

- [x] **T5. Crear `client/EmailMessage.java`.** Cubre RF-2.
  Done when: el record `EmailMessage(String to, String subject, String body)` existe en
  `com.friendlyeshop.notifications.client` con exactamente esos campos.
- [x] **T6. Crear `client/EmailSender.java`.** Cubre RF-1.
  Done when: la interfaz `EmailSender` en `com.friendlyeshop.notifications.client` declara solo
  `void send(EmailMessage message)`.
- [x] **T7. Crear `client/email/SmtpEmailSender.java`.** Cubre RF-3, RF-4, RF-8, RF-9, RF-11, RF-14,
  RF-15.
  Done when: `@Component` implementa `EmailSender`, recibe `JavaMailSender` y `SmtpProperties` por
  constructor, construye un `SimpleMailMessage` con `to`, `subject` y `body`, compone el remitente
  con `InternetAddress(from, fromName, UTF-8)` si `fromName` no está vacío (o solo `from` si está
  vacío), delega en `javaMailSender.send(message)` y deja propagar `MailException` sin capturas
  amplias ni registro de contraseña o contenido.

## Fase C — Pruebas sin conexión SMTP

- [x] **T8. Crear `client/email/SmtpEmailSenderTest` para el envío correcto.** Cubre RF-4, RF-17.
  Done when: con `JavaMailSender` simulado (Mockito) captura el `SimpleMailMessage` y verifica `to`,
  `subject`, `text` y remitente con nombre visible; incluye el caso con `fromName` vacío y no abre
  conexiones reales.
- [x] **T9. Ampliar `SmtpEmailSenderTest` para propagación de errores.** Cubre RF-11, RF-17.
  Done when: cuando el `JavaMailSender` simulado lanza `MailException`, `send` la propaga al
  invocador sin reportar el envío como exitoso y sin abrir conexiones.
- [x] **T10. Crear `config/SmtpMailConfigTest`.** Cubre RF-5, RF-6, RF-7, RF-8, RF-9, RF-10, RF-17.
  Done when: verifica host, puerto, encoding, credenciales y flags `mail.smtp.auth`,
  `mail.smtp.starttls.enable` y `mail.smtp.starttls.required` con y sin credenciales (incluida solo
  una definida) y con `starttls` verdadero/falso, y comprueba que construir el bean no dispara
  `testConnection()` ni conexiones SMTP.
- [x] **T11. Crear `config/SmtpPropertiesTest`.** Cubre RF-5, RF-6, RF-7, RF-17.
  Done when: con `ApplicationContextRunner` y contexto mínimo valida el binding de `app.smtp` con
  variables ausentes (defaults locales) y con `SMTP_*` sobrescritas, sin levantar Kafka, RabbitMQ ni
  JPA y sin conexiones SMTP.

## Fase D — Cierre y verificación

- [x] **T12. Verificar el alcance no modificado.** Cubre RF-12, RF-13, RF-14, RF-15, RF-16.
  Done when: el diff no toca `SellerNotificationListener`, `SellerNotificationService`,
  `LoggingOutOfBandSender`, `OutOfBandSender`, `OutOfBandNotification`, la configuración de
  RabbitMQ/Kafka, `controller/`, `service/`, `repository/`, `model/`, migraciones Flyway, manifiestos,
  secretos ni Dockerfile.
- [x] **T13. Aplicar `/clean-code-guard` y ejecutar `./mvnw verify`.** Cubre RF-7, RF-16, RF-17.
  Done when: guard-pass sin violaciones pendientes, `./mvnw verify` en verde (Checkstyle, tests y
  JaCoCo), `/notifications` y Actuator sin cambios y el arranque no abre conexiones SMTP.
