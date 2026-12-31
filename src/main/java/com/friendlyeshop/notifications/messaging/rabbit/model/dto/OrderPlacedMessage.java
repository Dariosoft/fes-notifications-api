package com.friendlyeshop.notifications.messaging.rabbit.model.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

public record OrderPlacedMessage(
        String eventId,
        String eventType,
        String occurredAt,
        UUID orderId,
        UUID tenantId,
        JsonNode items,
        List<CurrencyTotal> totalsByCurrency,
        BigDecimal total,
        String currency,
        String orderNumber) {
}
