package com.friendlyeshop.notifications.messaging.rabbit.codec;

import com.friendlyeshop.notifications.exception.InvalidSellerNotificationException;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.CurrencyTotal;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.OrderPlacedMessage;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
public class OrderPlacedMessageCodec {

    private static final String ORDER_PLACED_EVENT = "order.placed";

    private final JsonMapper jsonMapper;

    public OrderPlacedMessageCodec(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public Optional<OrderPlacedMessage> decode(String body) {
        JsonNode root = parse(body);
        if (!isOrderPlaced(root)) {
            return Optional.empty();
        }
        return Optional.of(new OrderPlacedMessage(
                optionalText(root, "eventId"),
                ORDER_PLACED_EVENT,
                optionalText(root, "occurredAt"),
                requiredUuid(root, "orderId"),
                requiredUuid(root, "tenantId"),
                root.get("items"),
                parseTotalsByCurrency(root.get("totalsByCurrency")),
                optionalDecimal(root, "total"),
                optionalText(root, "currency"),
                normalizedOrderNumber(root)));
    }

    private JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            throw new InvalidSellerNotificationException("Seller notification payload is empty");
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root == null || !root.isObject()) {
                throw new InvalidSellerNotificationException(
                        "Seller notification payload is not a JSON object");
            }
            return root;
        } catch (InvalidSellerNotificationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new InvalidSellerNotificationException(
                    "Malformed seller notification payload", exception);
        }
    }

    private boolean isOrderPlaced(JsonNode root) {
        JsonNode eventType = root.get("eventType");
        return eventType != null && eventType.isString()
                && ORDER_PLACED_EVENT.equals(eventType.asString());
    }

    private UUID requiredUuid(JsonNode root, String field) {
        String value = requiredText(root, field);
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw new InvalidSellerNotificationException(
                    "Seller notification has an invalid " + field, exception);
        }
    }

    private String requiredText(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || value.isNull() || !value.isString() || value.asString().isBlank()) {
            throw new InvalidSellerNotificationException("Seller notification is missing " + field);
        }
        return value.asString();
    }

    private String optionalText(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || value.isNull() || !value.isString() || value.asString().isBlank()) {
            return null;
        }
        return value.asString();
    }

    private BigDecimal optionalDecimal(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || value.isNull() || !value.isNumber()) {
            return null;
        }
        return value.decimalValue();
    }

    private String normalizedOrderNumber(JsonNode root) {
        String raw = rawOrderNumber(root);
        if (raw.startsWith("#")) {
            if (raw.substring(1).isBlank()) {
                throw new InvalidSellerNotificationException(
                        "Seller notification has an invalid orderNumber");
            }
            return raw;
        }
        return "#" + raw;
    }

    private String rawOrderNumber(JsonNode root) {
        JsonNode value = root.get("orderNumber");
        String raw = null;
        if (value != null && (value.isString() || value.isIntegralNumber())) {
            raw = value.asString().trim();
        }
        if (raw == null || raw.isBlank()) {
            throw new InvalidSellerNotificationException("Seller notification is missing orderNumber");
        }
        return raw;
    }

    private List<CurrencyTotal> parseTotalsByCurrency(JsonNode totalsNode) {
        List<CurrencyTotal> totals = new ArrayList<>();
        if (totalsNode == null || totalsNode.isNull() || !totalsNode.isArray()) {
            return totals;
        }
        for (JsonNode entry : totalsNode) {
            if (entry != null && entry.isObject()) {
                totals.add(new CurrencyTotal(
                        optionalText(entry, "currency"),
                        optionalDecimal(entry, "total")));
            }
        }
        return totals;
    }
}
