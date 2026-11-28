# Plan 002 — Feed del vendedor con pagos

## Enfoque
El listener del feed ya consume `orders.events` de forma genérica y `FeedEventEnvelopeCodec` ya
exige `eventId`, `orderId`, `tenantId`, `eventType` y `occurredAt`. Los eventos `order.paid` y
`order.cancelled` de order-api cumplen ese contrato, por lo que el flujo de registro y SSE no
necesita cambios de producción.

## Alcance técnico
- `messaging/kafka/listener/OrderFeedListener` y `service/FeedService` se mantienen: registran
  cualquier evento de pedido idempotente por `eventId` y lo publican en `config/FeedBroker`.
- `FeedEventEnvelopeCodec` no cambia: no hay allowlist de tipos (RF-2, RF-3, RF-6).
- No se agrega un consumidor nuevo de `payments.events` para no duplicar la entrega (RF-8).

## Cambios
- Pruebas nuevas: `OrderFeedListenerTest` cubre `order.paid` y `order.cancelled` (registro y
  publicación) y un evento malformado (descarte). `FeedServiceTest` cubre el caso idempotente.
- Documentar en el spec la razón por la que no hay cambio de producción.

## Compatibilidad (RF-9)
- Sin cambios en `/notifications`, envs, RabbitMQ `seller.notify`, health checks ni métricas.
- `./mvnw verify`.
