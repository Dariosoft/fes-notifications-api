package com.friendlyeshop.notifications.messaging.rabbit;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

class RetryAttemptsTest {

    private static final String RETRY_QUEUE = "seller.notify.retry";

    private static final String NOTIFY_QUEUE = "seller.notify";

    private static final String ACCOUNT_RETRY_QUEUE = "account.email.retry";

    private final RetryAttempts retryAttempts = new RetryAttempts();

    @Test
    void firstDeliveryCountsAsOneAttempt() {
        assertThat(retryAttempts.currentAttempt(messageWithoutHeader())).isEqualTo(1);
    }

    @Test
    void sumsCountsFromTheRetryQueue() {
        Message message = messageWithXDeath(List.of(
                Map.of("queue", RETRY_QUEUE, "count", 2L),
                Map.of("queue", RETRY_QUEUE, "count", 1L)));

        assertThat(retryAttempts.currentAttempt(message)).isEqualTo(4);
    }

    @Test
    void ignoresDeathsFromOtherQueues() {
        Message message = messageWithXDeath(List.of(
                Map.of("queue", NOTIFY_QUEUE, "count", 5L),
                Map.of("queue", RETRY_QUEUE, "count", 1L)));

        assertThat(retryAttempts.currentAttempt(message)).isEqualTo(2);
    }

    @Test
    void treatsAMissingCountAsOneDeath() {
        Message message = messageWithXDeath(List.of(Map.of("queue", RETRY_QUEUE)));

        assertThat(retryAttempts.currentAttempt(message)).isEqualTo(2);
    }

    @Test
    void countsAccountEmailRetryAttempts() {
        Message message = messageWithXDeath(List.of(
                Map.of("queue", ACCOUNT_RETRY_QUEUE, "count", 4L)));

        assertThat(retryAttempts.currentAttempt(message, ACCOUNT_RETRY_QUEUE)).isEqualTo(5);
    }

    @Test
    void accountEmailFirstDeliveryCountsAsOneAttempt() {
        assertThat(retryAttempts.currentAttempt(messageWithoutHeader(), ACCOUNT_RETRY_QUEUE))
                .isEqualTo(1);
    }

    @Test
    void accountEmailAttemptsGrowWithEachRetryDeath() {
        for (int retries = 0; retries < RetryAttempts.MAX_ATTEMPTS; retries++) {
            List<Map<String, ?>> deaths = retries == 0
                    ? List.of()
                    : List.of(Map.of("queue", ACCOUNT_RETRY_QUEUE, "count", (long) retries));
            Message message = messageWithXDeath(deaths);

            assertThat(retryAttempts.currentAttempt(message, ACCOUNT_RETRY_QUEUE))
                    .isEqualTo(retries + 1);
        }
    }

    @Test
    void accountEmailAttemptsIgnoreDeathsFromOtherQueues() {
        Message message = messageWithXDeath(List.of(
                Map.of("queue", RETRY_QUEUE, "count", 3L),
                Map.of("queue", NOTIFY_QUEUE, "count", 2L),
                Map.of("queue", ACCOUNT_RETRY_QUEUE, "count", 1L)));

        assertThat(retryAttempts.currentAttempt(message, ACCOUNT_RETRY_QUEUE)).isEqualTo(2);
    }

    private static Message messageWithoutHeader() {
        return new Message("{}".getBytes(StandardCharsets.UTF_8), new MessageProperties());
    }

    private static Message messageWithXDeath(List<Map<String, ?>> xDeath) {
        MessageProperties properties = new MessageProperties();
        properties.setHeader(MessageProperties.X_DEATH, xDeath);
        return new Message("{}".getBytes(StandardCharsets.UTF_8), properties);
    }
}
