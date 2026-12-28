package com.friendlyeshop.notifications.messaging.rabbit.listener;

import com.friendlyeshop.notifications.exception.InvalidAccountEmailMessageException;
import com.friendlyeshop.notifications.messaging.rabbit.RetryAttempts;
import com.friendlyeshop.notifications.messaging.rabbit.publisher.DeadLetterPublisher;
import com.friendlyeshop.notifications.service.AccountEmailService;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class AccountEmailListener {

    private static final Logger LOG = LoggerFactory.getLogger(AccountEmailListener.class);

    private static final String RETRY_QUEUE = "account.email.retry";

    private static final String DEAD_LETTER_QUEUE = "account.email.dlq";

    private final AccountEmailService accountEmailService;

    private final RetryAttempts retryAttempts;

    private final DeadLetterPublisher deadLetterPublisher;

    public AccountEmailListener(
            AccountEmailService accountEmailService,
            RetryAttempts retryAttempts,
            DeadLetterPublisher deadLetterPublisher) {
        this.accountEmailService = accountEmailService;
        this.retryAttempts = retryAttempts;
        this.deadLetterPublisher = deadLetterPublisher;
    }

    @RabbitListener(queues = "account.email")
    public void onAccountEmail(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        try {
            String body = new String(message.getBody(), StandardCharsets.UTF_8);
            accountEmailService.process(body);
            channel.basicAck(deliveryTag, false);
        } catch (InvalidAccountEmailMessageException ignored) {
            LOG.warn("Invalid account email message; moving message to {}", DEAD_LETTER_QUEUE);
            publishAndAcknowledge(
                    message, channel, deliveryTag, deadLetterPublisher::moveAccountEmailToDeadLetter);
        } catch (RuntimeException ignored) {
            handleProcessingFailure(message, channel, deliveryTag);
        }
    }

    private void handleProcessingFailure(Message message, Channel channel, long deliveryTag)
            throws IOException {
        int attempt = retryAttempts.currentAttempt(message, RETRY_QUEUE);
        if (attempt < RetryAttempts.MAX_ATTEMPTS) {
            LOG.warn(
                    "Account email processing failed on attempt {} of {}; scheduling retry",
                    attempt,
                    RetryAttempts.MAX_ATTEMPTS);
            publishAndAcknowledge(
                    message, channel, deliveryTag, deadLetterPublisher::moveAccountEmailToRetry);
            return;
        }
        LOG.error(
                "Account email processing exhausted {} attempts; moving message to {}",
                RetryAttempts.MAX_ATTEMPTS,
                DEAD_LETTER_QUEUE);
        publishAndAcknowledge(
                message, channel, deliveryTag, deadLetterPublisher::moveAccountEmailToDeadLetter);
    }

    private void publishAndAcknowledge(
            Message message, Channel channel, long deliveryTag, Consumer<Message> publisher)
            throws IOException {
        try {
            publisher.accept(message);
            channel.basicAck(deliveryTag, false);
        } catch (RuntimeException ignored) {
            LOG.warn("Failed to publish account email message; requeueing delivery");
            channel.basicNack(deliveryTag, false, true);
        }
    }
}
