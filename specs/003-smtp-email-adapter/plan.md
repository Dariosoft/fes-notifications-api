# Plan 003 — Puerto de envío de emails y adaptador SMTP configurable

## 1. Resumen y enfoque

Se agrega el contrato de envío de emails en el paquete `client/` y un adaptador SMTP que traduce
`EmailMessage` a un mensaje de Spring Mail. La configuración se expone por variables de entorno con
valores por defecto locales y credenciales opcionales. El adaptador no se conecta con `seller.notify`
ni con `LoggingOutOfBandSender`; queda disponible para una funcionalidad posterior. Se usa la
estructura Layered del proyecto: `client/` para el puerto y el adaptador de integración, y `config/`
para propiedades y beans de infraestructura. Cubre RF-1 … RF-17.

## 2. Dependencias y configuración (RF-5, RF-6, RF-7, RF-8, RF-9, RF-10, RF-16)

- `pom.xml`: agregar `org.springframework.boot:spring-boot-starter-mail` (versión gestionada por el
  parent de Spring Boot 4.1.3). No se agregan otras dependencias.
- `src/main/resources/application.yaml`: agregar `app.smtp` sin tocar las secciones existentes:
  ```yaml
  app:
    smtp:
      host: ${SMTP_HOST:localhost}
      port: ${SMTP_PORT:1025}
      username: ${SMTP_USERNAME:}
      password: ${SMTP_PASSWORD:}
      from: ${SMTP_FROM:no-reply@friendly-e-shop.cloud}
      from-name: ${SMTP_FROM_NAME:Friendly E-Shop}
      starttls: ${SMTP_STARTTLS:false}
  ```
- `config/SmtpProperties.java`: `@ConfigurationProperties(prefix = "app.smtp")` con `host`, `port`,
  `username`, `password` (String), `from`, `fromName` y `starttls` (boolean). Sin valores por
  defecto duplicados: los defaults viven en `application.yaml` (RF-6).
- `config/SmtpMailConfig.java`: `@Configuration` con `@EnableConfigurationProperties(SmtpProperties.class)`
  que expone un bean `JavaMailSender` como `JavaMailSenderImpl`:
  - configura `host`, `port` y `defaultEncoding=UTF-8`;
  - si `username` y `password` están ambos no vacíos, asigna credenciales y
    `mail.smtp.auth=true`; si falta cualquiera, deja `mail.smtp.auth=false` (RF-8);
  - asigna `mail.smtp.starttls.enable` y `mail.smtp.starttls.required` con el valor de `starttls`
    (RF-9, RF-10);
  - no llama a `testConnection()` ni configura ninguna conexión al arrancar (RF-7).
- No se usa `spring.mail.*` versionado con credenciales: las variables `SMTP_*` se mapean en
  `app.smtp` y las credenciales solo llegan por entorno (RF-5). Las secciones existentes de
  Kafka, RabbitMQ, datasource, management y server se conservan intactas (RF-16).

## 3. Contrato del puerto y DTO (RF-1, RF-2, RF-3)

- `client/EmailMessage.java`: record `EmailMessage(String to, String subject, String body)` en
  `com.friendlyeshop.notifications.client`, junto a `OutOfBandNotification`.
- `client/EmailSender.java`: interfaz `EmailSender` con `void send(EmailMessage message)` en
  `com.friendlyeshop.notifications.client`, junto a `OutOfBandSender`.
- El contrato es exactamente el pedido por el issue; no se agregan métodos, validaciones ni campos
  adicionales (KISS/YAGNI).

## 4. Adaptador SMTP (RF-3, RF-4, RF-8, RF-9, RF-11)

- `client/email/SmtpEmailSender.java`: `@Component` que implementa `EmailSender` según
  `spring-boot-layered-template` (`client/email/` para integraciones de email).
- Colaboradores por constructor: `JavaMailSender` y `SmtpProperties`.
- En `send(EmailMessage)`:
  - construye un `SimpleMailMessage` con `to`, `subject` y texto `body`;
  - compone el remitente `from` con `SMTP_FROM` y `SMTP_FROM_NAME` usando
    `new InternetAddress(from, fromName, StandardCharsets.UTF_8)` cuando `fromName` no está vacío,
    y solo `from` en caso contrario;
  - llama a `javaMailSender.send(message)`;
  - no captura ni silencia excepciones: `MailException` se propaga al invocador (RF-11) y no se
    registra la contraseña ni el contenido del mensaje.
- El adaptador no resuelve destinatarios ni crea plantillas; solo transporta el `EmailMessage`
  recibido (RF-14, RF-15).

## 5. Alcance no modificado (RF-12, RF-13, RF-14, RF-15, RF-16)

- Sin cambios en `SellerNotificationListener`, `SellerNotificationService`, `LoggingOutOfBandSender`,
  `OutOfBandSender`, `OutOfBandNotification` ni en la configuración de RabbitMQ/Kafka (RF-12, RF-13).
- Sin cambios en `controller/`, `service/`, `repository/`, `model/`, migraciones Flyway ni
  `application.yaml` fuera de `app.smtp` (RF-14, RF-15, RF-16).
- Sin tocar manifiestos, secretos, Dockerfile ni configuración de Kubernetes; Mailpit y Brevo son de
  `fes-infra`.
- No se agrega migración de base de datos.

## 6. Pruebas (RF-4, RF-5, RF-6, RF-7, RF-8, RF-9, RF-10, RF-11, RF-17)

- `client/email/SmtpEmailSenderTest`: con `JavaMailSender` simulado (Mockito) y `SmtpProperties` de
  prueba; captura el `SimpleMailMessage` y verifica `to`, `subject`, `text` y remitente con nombre
  visible; otro caso valida que `MailException` se propaga. Ningún test abre conexiones.
- `config/SmtpMailConfigTest`: verifica que el bean configura host, puerto, encoding, credenciales
  y flags `mail.smtp.auth` / `mail.smtp.starttls.*` para los casos con y sin credenciales y con
  `starttls` verdadero/falso; verifica que construir el bean no dispara `testConnection()`.
- `config/SmtpPropertiesTest`: valida el binding de `app.smtp` desde `application.yaml` con las
  variables ausentes (defaults locales `localhost`, `1025`, remitente, nombre y STARTTLS falso) y con
  variables sobrescritas, usando un contexto mínimo (`ApplicationContextRunner`) sin levantar Kafka,
  RabbitMQ ni JPA.
- Las pruebas no usan un servidor SMTP real ni Mailpit (RF-17).

## 7. Paquetes (Layered) y estilo

- Nuevos: `client/EmailSender.java`, `client/EmailMessage.java`, `client/email/SmtpEmailSender.java`,
  `config/SmtpProperties.java`, `config/SmtpMailConfig.java`.
- Tests espejo en `src/test/java/.../client/email/` y `src/test/java/.../config/`.
- Respetar `checkstyle.xml` (4 espacios, líneas ≤120, imports explícitos) y `clean-code-guard`
  (sin capturas amplias, sin código especulativo, nombres con intención).

## 8. Verificación

- `./mvnw test` para las pruebas nuevas.
- `./mvnw verify` en verde (Checkstyle, tests y JaCoCo).
- Comprobar que `/notifications` y los endpoints de Actuator no cambian y que el arranque no abre
  conexiones SMTP (RF-16, RF-7).

## 9. Trazabilidad RF → plan

| RF | Sección |
|---|---|
| RF-1, RF-2, RF-3 | §3, §4 |
| RF-4 | §4, §6 |
| RF-5, RF-6 | §2, §6 |
| RF-7 | §2, §6, §8 |
| RF-8 | §2, §4, §6 |
| RF-9, RF-10 | §2, §4, §6 |
| RF-11 | §4, §6 |
| RF-12, RF-13 | §5 |
| RF-14, RF-15 | §4, §5 |
| RF-16 | §2, §5, §8 |
| RF-17 | §6 |
