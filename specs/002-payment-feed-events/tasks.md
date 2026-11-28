# Tasks 002 — Feed con pagos

- [ ] T1. Confirmar que `OrderFeedListener` y `FeedEventEnvelopeCodec` aceptan `order.paid`/`order.cancelled` (RF-1–RF-3, RF-6). Done when: test de listener registra ambos tipos.
- [ ] T2. Cubrir idempotencia por `eventId` y publicación SSE (RF-4, RF-5). Done when: el duplicado no republica.
- [ ] T3. Cubrir evento malformado y ausencia de doble canal (RF-6–RF-8). Done when: descarta sin romper.
- [ ] T4. Ejecutar `./mvnw verify` sin cambios de producción no justificados (RF-9). Done when: verify en verde.
