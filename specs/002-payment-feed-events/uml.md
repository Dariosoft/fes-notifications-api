# UML 002 — notifications-api

## Secuencia

```mermaid
sequenceDiagram
  participant K as Kafka orders.events
  participant L as OrderFeedListener
  participant C as FeedEventEnvelopeCodec
  participant S as FeedService
  participant B as FeedBroker (SSE)
  K->>L: order.paid / order.cancelled
  L->>C: decode(payload)
  alt válido
    C-->>L: FeedEventEnvelope
    L->>S: record(event)
    S-->>L: insertado?
    L->>B: publish(event) si insertado
  else inválido
    C-->>L: InvalidFeedEventException
    L-->>K: se descarta y se confirma
  end
```

## Estructura

```mermaid
classDiagram
  class OrderFeedListener
  class FeedEventEnvelopeCodec
  class FeedService
  class FeedEventRepository
  class FeedBroker
  class FeedEvent
  OrderFeedListener --> FeedEventEnvelopeCodec
  OrderFeedListener --> FeedService
  OrderFeedListener --> FeedBroker
  FeedService --> FeedEventRepository
  FeedService --> FeedEvent
  FeedBroker --> FeedEvent
```
