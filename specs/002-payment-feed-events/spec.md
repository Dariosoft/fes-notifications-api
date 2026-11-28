# Spec 002 — Feed del vendedor con eventos de pago aprobado y cancelado

## Contexto y objetivo

El feed del vendedor ya muestra `order.placed` desde Kafka. La Fase 3 agrega los hitos de pago:
cuando `order-api` publica `order.paid` u `order.cancelled`, el feed debe mostrarlos en vivo y en
las lecturas recientes, de forma idempotente y sin duplicar la notificación out-of-band.

## Usuarios / actores

- Vendedor, que ve el resultado del pago en su feed.
- `order-api`, productor de `order.paid` / `order.cancelled`.
- `infra`, que mantiene el topic `orders.events`.
- Equipo de operaciones, que monitorea el feed y las desconexiones.

## Historias de usuario

- H1: Como vendedor quiero ver en el feed que un pedido se pagó.
- H2: Como vendedor quiero ver en el feed que un pedido se canceló por pago rechazado.
- H3: Como operador quiero que reentregas no dupliquen eventos del feed.

## Requisitos funcionales (criterios de aceptación en EARS)

- RF-1: EL SISTEMA consumirá `orders.events` en el consumer group `notifications.feed`.
- RF-2: CUANDO reciba `order.paid`, EL SISTEMA registrará el evento en el feed del vendedor.
- RF-3: CUANDO reciba `order.cancelled`, EL SISTEMA registrará el evento en el feed del vendedor.
- RF-4: CUANDO registre un evento nuevo, EL SISTEMA lo publicará en el feed en vivo.
- RF-5: SI el evento ya fue registrado por `eventId`, ENTONCES EL SISTEMA no lo duplicará ni lo republicará.
- RF-6: SI el evento de Kafka no tiene `eventId`, `orderId`, `tenantId`, `eventType` u `occurredAt` utilizables, ENTONCES EL SISTEMA lo descartará y registrará el hecho.
- RF-7: SI la entrega no queda registrada, ENTONCES EL SISTEMA no avanzará el offset de Kafka.
- RF-8: EL SISTEMA no entregará la misma notificación por RabbitMQ y por Kafka.
- RF-9: EL SISTEMA conservará `/notifications`, las variables de entorno, los health checks y las métricas.

## Requisitos no funcionales

- Idempotencia por `eventId`.
- Tolerancia a reentregas y eventos fuera de orden.
- El feed en vivo sale solo de Kafka; `seller.notify` sigue siendo el canal out-of-band distinto.
- Sin cambios en la topología de RabbitMQ.

## Casos límite

- Reentrega de `order.paid`: se ignora.
- `order.cancelled` después de `order.paid`: ambos pueden registrarse si son eventos distintos; prevalece el orden de `occurredAt` en la lectura.
- Evento malformado: se descarta y se confirma.
- Desconexión del feed: el vendedor puede releer los eventos recientes.
- Reinicio con offsets pendientes: se reprocesan de forma idempotente.

## Fuera de alcance

- Consumir `payments.events` directamente.
- Procesar pagos, pedidos, stock o cuentas.
- Cambiar el contrato HTTP existente.
- Declarar topics o topología.
- Enviar notificaciones out-of-band nuevas por RabbitMQ.

## Criterios de finalización

- Todos los RF con test automatizado en verde y `./mvnw verify` en verde.
- Demo: `order.paid` y `order.cancelled` aparecen en el feed y en las lecturas recientes; una reentrega no duplica; un evento malformado no rompe el consumidor.

## Dudas abiertas

Ninguna.

## Decisiones resueltas

- El feed consume solo `orders.events`; los eventos de pago llegan proyectados como `order.paid` / `order.cancelled`.
- No se agrega una notificación out-of-band nueva por RabbitMQ.
