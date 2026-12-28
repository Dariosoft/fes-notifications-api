package com.friendlyeshop.notifications.messaging.rabbit.codec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.friendlyeshop.notifications.exception.InvalidAccountEmailMessageException;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.AccountEmailMessage;
import com.friendlyeshop.notifications.model.enums.AccountEmailTemplate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class AccountEmailMessageCodecTest {

    private static final String VALID_VARIABLES = "\"variables\":{"
            + "\"actionUrl\":\"https://shop.example.com/verify\","
            + "\"expiresInMinutes\":30,"
            + "\"recipientName\":\"Ada Lovelace\"}";

    private final AccountEmailMessageCodec codec =
            new AccountEmailMessageCodec(JsonMapper.builder().build());

    @Test
    void decodesAnAccountVerificationMessage() {
        String payload = payload("message-1", "ACCOUNT_VERIFICATION", "ada@example.com", VALID_VARIABLES);

        AccountEmailMessage message = codec.decode(payload);

        assertThat(message.messageId()).isEqualTo("message-1");
        assertThat(message.template()).isEqualTo(AccountEmailTemplate.ACCOUNT_VERIFICATION);
        assertThat(message.to()).isEqualTo("ada@example.com");
        assertThat(message.variables().actionUrl()).isEqualTo("https://shop.example.com/verify");
        assertThat(message.variables().expiresInMinutes()).isEqualTo(30);
        assertThat(message.variables().recipientName()).isEqualTo("Ada Lovelace");
    }

    @Test
    void decodesAPasswordResetMessageForThePanel() {
        String variables = "\"variables\":{"
                + "\"actionUrl\":\"https://panel.example.com/reset\","
                + "\"expiresInMinutes\":15,"
                + "\"recipientName\":\"Grace Hopper\"}";
        String payload = payload("message-2", "PASSWORD_RESET", "grace@example.com", variables);

        AccountEmailMessage message = codec.decode(payload);

        assertThat(message.messageId()).isEqualTo("message-2");
        assertThat(message.template()).isEqualTo(AccountEmailTemplate.PASSWORD_RESET);
        assertThat(message.to()).isEqualTo("grace@example.com");
        assertThat(message.variables().actionUrl()).isEqualTo("https://panel.example.com/reset");
        assertThat(message.variables().expiresInMinutes()).isEqualTo(15);
        assertThat(message.variables().recipientName()).isEqualTo("Grace Hopper");
    }

    @Test
    void acceptsHttpActionUrlsForShopAndPanel() {
        String shopPayload = payload("message-3", "ACCOUNT_VERIFICATION", "ada@example.com",
                "\"variables\":{\"actionUrl\":\"http://shop.example.com/verify\","
                        + "\"expiresInMinutes\":30,\"recipientName\":\"Ada\"}");
        String panelPayload = payload("message-4", "PASSWORD_RESET", "ada@example.com",
                "\"variables\":{\"actionUrl\":\"http://panel.example.com/reset\","
                        + "\"expiresInMinutes\":30,\"recipientName\":\"Ada\"}");

        assertThat(codec.decode(shopPayload).variables().actionUrl())
                .isEqualTo("http://shop.example.com/verify");
        assertThat(codec.decode(panelPayload).variables().actionUrl())
                .isEqualTo("http://panel.example.com/reset");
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
    void rejectsMissingEmptyOrTooLongMessageId() {
        String withoutMessageId = "{\"template\":\"ACCOUNT_VERIFICATION\","
                + "\"to\":\"ada@example.com\"," + VALID_VARIABLES + "}";
        assertRejected(withoutMessageId);
        assertRejected(payload("", "ACCOUNT_VERIFICATION", "ada@example.com", VALID_VARIABLES));
        assertRejected(payload("   ", "ACCOUNT_VERIFICATION", "ada@example.com", VALID_VARIABLES));
        assertRejected(payload("a".repeat(101), "ACCOUNT_VERIFICATION", "ada@example.com",
                VALID_VARIABLES));
        assertRejected("{\"messageId\":123,\"template\":\"ACCOUNT_VERIFICATION\","
                + "\"to\":\"ada@example.com\"," + VALID_VARIABLES + "}");
    }

    @Test
    void rejectsMissingOrUnknownTemplate() {
        String withoutTemplate = "{\"messageId\":\"message-1\","
                + "\"to\":\"ada@example.com\"," + VALID_VARIABLES + "}";
        assertRejected(withoutTemplate);
        assertRejected(payload("message-1", "UNKNOWN", "ada@example.com", VALID_VARIABLES));
        assertRejected(payload("message-1", "account_verification", "ada@example.com",
                VALID_VARIABLES));
        assertRejected("{\"messageId\":\"message-1\",\"template\":1,"
                + "\"to\":\"ada@example.com\"," + VALID_VARIABLES + "}");
    }

    @Test
    void rejectsMissingOrInvalidRecipient() {
        String withoutRecipient = "{\"messageId\":\"message-1\","
                + "\"template\":\"ACCOUNT_VERIFICATION\"," + VALID_VARIABLES + "}";
        assertRejected(withoutRecipient);
        assertRejected(payload("message-1", "ACCOUNT_VERIFICATION", "", VALID_VARIABLES));
        assertRejected(payload("message-1", "ACCOUNT_VERIFICATION", "not-an-email",
                VALID_VARIABLES));
        assertRejected(payload("message-1", "ACCOUNT_VERIFICATION",
                "Ada <ada@example.com>", VALID_VARIABLES));
        assertRejected(payload("message-1", "ACCOUNT_VERIFICATION",
                "ada@example.com,grace@example.com", VALID_VARIABLES));
    }

    @Test
    void rejectsMissingOrNonObjectVariables() {
        assertRejected("{\"messageId\":\"message-1\",\"template\":\"ACCOUNT_VERIFICATION\","
                + "\"to\":\"ada@example.com\"}");
        assertRejected("{\"messageId\":\"message-1\",\"template\":\"ACCOUNT_VERIFICATION\","
                + "\"to\":\"ada@example.com\",\"variables\":[]}");
        assertRejected("{\"messageId\":\"message-1\",\"template\":\"ACCOUNT_VERIFICATION\","
                + "\"to\":\"ada@example.com\",\"variables\":\"text\"}");
    }

    @Test
    void rejectsMissingMalformedOrNonHttpActionUrl() {
        assertRejectedWithVariables("{\"expiresInMinutes\":30,\"recipientName\":\"Ada\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"http://exa mple.com\","
                + "\"expiresInMinutes\":30,\"recipientName\":\"Ada\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"/verify\","
                + "\"expiresInMinutes\":30,\"recipientName\":\"Ada\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"ftp://example.com/verify\","
                + "\"expiresInMinutes\":30,\"recipientName\":\"Ada\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"javascript:alert(1)\","
                + "\"expiresInMinutes\":30,\"recipientName\":\"Ada\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"https://\","
                + "\"expiresInMinutes\":30,\"recipientName\":\"Ada\"}");
    }

    @Test
    void rejectsMissingNonIntegerZeroNegativeOrDecimalExpiration() {
        assertRejectedWithVariables("{\"actionUrl\":\"https://example.com\","
                + "\"recipientName\":\"Ada\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"https://example.com\","
                + "\"expiresInMinutes\":\"30\",\"recipientName\":\"Ada\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"https://example.com\","
                + "\"expiresInMinutes\":30.5,\"recipientName\":\"Ada\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"https://example.com\","
                + "\"expiresInMinutes\":30.0,\"recipientName\":\"Ada\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"https://example.com\","
                + "\"expiresInMinutes\":0,\"recipientName\":\"Ada\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"https://example.com\","
                + "\"expiresInMinutes\":-5,\"recipientName\":\"Ada\"}");
    }

    @Test
    void rejectsMissingOrBlankRecipientName() {
        assertRejectedWithVariables("{\"actionUrl\":\"https://example.com\","
                + "\"expiresInMinutes\":30}");
        assertRejectedWithVariables("{\"actionUrl\":\"https://example.com\","
                + "\"expiresInMinutes\":30,\"recipientName\":\"\"}");
        assertRejectedWithVariables("{\"actionUrl\":\"https://example.com\","
                + "\"expiresInMinutes\":30,\"recipientName\":\"   \"}");
    }

    private void assertRejectedWithVariables(String variablesBody) {
        String variables = "\"variables\":" + variablesBody;
        assertRejected(payload("message-1", "ACCOUNT_VERIFICATION", "ada@example.com", variables));
    }

    private void assertRejected(String payload) {
        assertThatThrownBy(() -> codec.decode(payload))
                .isInstanceOf(InvalidAccountEmailMessageException.class);
    }

    private static String payload(
            String messageId, String template, String to, String variables) {
        return "{\"messageId\":\"" + messageId + "\","
                + "\"template\":\"" + template + "\","
                + "\"to\":\"" + to + "\","
                + variables + "}";
    }
}
