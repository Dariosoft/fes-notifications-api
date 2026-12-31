package com.friendlyeshop.notifications.messaging.rabbit.codec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.friendlyeshop.notifications.exception.InvalidSellerNotificationException;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.OrderPlacedMessage;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OrderPlacedMessageCodecTest {

    private static final UUID EVENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final UUID ORDER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static final UUID TENANT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private final OrderPlacedMessageCodec codec =
            new OrderPlacedMessageCodec(JsonMapper.builder().build());

    @Test
    void decodesTheCompleteOrderPlacedContract() {
        String body = "{"
                + "\"eventId\":\"" + EVENT_ID + "\","
                + "\"eventType\":\"order.placed\","
                + "\"occurredAt\":\"2026-12-31T12:00:00Z\","
                + "\"orderId\":\"" + ORDER_ID + "\","
                + "\"tenantId\":\"" + TENANT_ID + "\","
                + "\"items\":[{\"sku\":\"A-1\"}],"
                + "\"totalsByCurrency\":[{\"currency\":\"COP\",\"total\":100.5}],"
                + "\"total\":100.5,"
                + "\"currency\":\"COP\","
                + "\"orderNumber\":\"123456\"}";

        OrderPlacedMessage message = codec.decode(body).orElseThrow();

        assertThat(message.eventId()).isEqualTo(EVENT_ID.toString());
        assertThat(message.eventType()).isEqualTo("order.placed");
        assertThat(message.occurredAt()).isEqualTo("2026-12-31T12:00:00Z");
        assertThat(message.orderId()).isEqualTo(ORDER_ID);
        assertThat(message.tenantId()).isEqualTo(TENANT_ID);
        assertThat(message.items()).isNotNull();
        assertThat(message.totalsByCurrency()).hasSize(1);
        assertThat(message.totalsByCurrency().getFirst().currency()).isEqualTo("COP");
        assertThat(message.totalsByCurrency().getFirst().total()).isEqualByComparingTo("100.5");
        assertThat(message.total()).isEqualByComparingTo("100.5");
        assertThat(message.currency()).isEqualTo("COP");
        assertThat(message.orderNumber()).isEqualTo("#123456");
    }

    @Test
    void acceptsOrderWithoutLegacyTotalCurrencyAndWithMultipleCurrencies() {
        String body = "{"
                + "\"eventId\":\"" + EVENT_ID + "\","
                + "\"eventType\":\"order.placed\","
                + "\"occurredAt\":\"2026-12-31T12:00:00Z\","
                + "\"orderId\":\"" + ORDER_ID + "\","
                + "\"tenantId\":\"" + TENANT_ID + "\","
                + "\"items\":[],"
                + "\"totalsByCurrency\":["
                + "{\"currency\":\"COP\",\"total\":100},"
                + "{\"currency\":\"USD\",\"total\":25}],"
                + "\"orderNumber\":\"654321\"}";

        OrderPlacedMessage message = codec.decode(body).orElseThrow();

        assertThat(message.total()).isNull();
        assertThat(message.currency()).isNull();
        assertThat(message.totalsByCurrency()).hasSize(2);
        assertThat(message.totalsByCurrency().get(1).currency()).isEqualTo("USD");
        assertThat(message.totalsByCurrency().get(1).total())
                .isEqualByComparingTo(new BigDecimal("25"));
        assertThat(message.orderNumber()).isEqualTo("#654321");
    }

    @Test
    void acceptsAnAlreadyPrefixedOrderNumberAndAnIntegerOrderNumber() {
        String prefixed = bodyWithOrderNumber("\"#777888\"");
        String numeric = bodyWithOrderNumber("777888");

        assertThat(codec.decode(prefixed).orElseThrow().orderNumber()).isEqualTo("#777888");
        assertThat(codec.decode(numeric).orElseThrow().orderNumber()).isEqualTo("#777888");
    }

    @Test
    void ignoresAnyEventTypeOtherThanOrderPlaced() {
        String otherEvent = "{"
                + "\"eventId\":\"" + EVENT_ID + "\","
                + "\"eventType\":\"order.cancelled\","
                + "\"orderId\":\"not-a-uuid\","
                + "\"tenantId\":\"not-a-uuid\"}";

        assertThat(codec.decode(otherEvent)).isEmpty();
        assertThat(codec.decode("{\"orderId\":\"" + ORDER_ID + "\"}")).isEmpty();
        assertThat(codec.decode("{\"eventType\":123}")).isEmpty();
    }

    @Test
    void rejectsNullBlankMalformedAndNonObjectPayloads() {
        assertRejected(null);
        assertRejected("   ");
        assertRejected("{not-json");
        assertRejected("[]");
        assertRejected("\"text\"");
    }

    @Test
    void rejectsMissingOrInvalidOrderId() {
        assertRejected(fullPayload(null, TENANT_ID.toString(), "\"123456\""));
        assertRejected(fullPayload("", TENANT_ID.toString(), "\"123456\""));
        assertRejected(fullPayload("not-a-uuid", TENANT_ID.toString(), "\"123456\""));
        assertRejected(fullPayload("123", TENANT_ID.toString(), "\"123456\""));
    }

    @Test
    void rejectsMissingOrInvalidTenantId() {
        assertRejected(fullPayload(ORDER_ID.toString(), null, "\"123456\""));
        assertRejected(fullPayload(ORDER_ID.toString(), "", "\"123456\""));
        assertRejected(fullPayload(ORDER_ID.toString(), "not-a-uuid", "\"123456\""));
        assertRejected(fullPayload(ORDER_ID.toString(), "123", "\"123456\""));
    }

    @Test
    void rejectsMissingOrInvalidOrderNumber() {
        assertRejected(fullPayload(ORDER_ID.toString(), TENANT_ID.toString(), null));
        assertRejected(fullPayload(ORDER_ID.toString(), TENANT_ID.toString(), "\"\""));
        assertRejected(fullPayload(ORDER_ID.toString(), TENANT_ID.toString(), "\"   \""));
        assertRejected(fullPayload(ORDER_ID.toString(), TENANT_ID.toString(), "\"#\""));
        assertRejected(fullPayload(ORDER_ID.toString(), TENANT_ID.toString(), "true"));
        assertRejected(fullPayload(ORDER_ID.toString(), TENANT_ID.toString(), "{}"));
        assertRejected(fullPayload(ORDER_ID.toString(), TENANT_ID.toString(), "12.5"));
    }

    private static String bodyWithOrderNumber(String orderNumberJson) {
        return fullPayload(ORDER_ID.toString(), TENANT_ID.toString(), orderNumberJson);
    }

    private static String fullPayload(String orderId, String tenantId, String orderNumberJson) {
        String orderNumberPart = orderNumberJson == null ? "" : ",\"orderNumber\":" + orderNumberJson;
        return "{"
                + "\"eventId\":\"" + EVENT_ID + "\","
                + "\"eventType\":\"order.placed\","
                + "\"occurredAt\":\"2026-12-31T12:00:00Z\","
                + "\"orderId\":" + jsonString(orderId) + ","
                + "\"tenantId\":" + jsonString(tenantId) + ","
                + "\"items\":[],"
                + "\"totalsByCurrency\":[]"
                + orderNumberPart
                + "}";
    }

    private static String jsonString(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private void assertRejected(String payload) {
        assertThatThrownBy(() -> codec.decode(payload))
                .isInstanceOf(InvalidSellerNotificationException.class);
    }
}
