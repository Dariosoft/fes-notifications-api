package com.friendlyeshop.notifications.messaging.rabbit.listener;

import com.friendlyeshop.notifications.exception.InvalidSellerNotificationException;
import com.friendlyeshop.notifications.messaging.rabbit.RetryAttempts;
import com.friendlyeshop.notifications.messaging.rabbit.publisher.DeadLetterPublisher;
import com.friendlyeshop.notifications.service.NotificationOutcome;
import com.friendlyeshop.notifications.service.SellerNotificationService;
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
public class SellerNotificationListener {

    private static final Logger LOG = LoggerFactory.getLogger(SellerNotificationListener.class);

    private static final String DEAD_LETTER_QUEUE = "seller.notify.dlq";

    private final SellerNotificationService sellerNotificationService;

    private final RetryAttempts retryAttempts;

    private final DeadLetterPublisher deadLetterPublisher;

    public SellerNotificationListener(
            SellerNotificationService sellerNotificationService,
            RetryAttempts retryAttempts,
            DeadLetterPublisher deadLetterPublisher) {
        this.sellerNotificationService = sellerNotificationService;
        this.retryAttempts = retryAttempts;
        this.deadLetterPublisher = deadLetterPublisher;
    }

    @RabbitListener(queues = "seller.notify")
    public void onSellerNotification(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        try {
            String body = new String(message.getBody(), StandardCharsets.UTF_8);
            NotificationOutcome outcome =
                    sellerNotificationService.process(message.getMessageProperties().getMessageId(), body);
            handleOutcome(message, channel, deliveryTag, outcome);
        } catch (InvalidSellerNotificationException ignored) {
            LOG.warn("Invalid seller notification message; moving message to {}", DEAD_LETTER_QUEUE);
            publishAndAcknowledge(
                    message, channel, deliveryTag, deadLetterPublisher::moveToDeadLetter);
        } catch (RuntimeException exception) {
            handleTransientFailure(message, channel, deliveryTag, exception);
        }
    }

    private void handleOutcome(
            Message message, Channel channel, long deliveryTag, NotificationOutcome outcome)
            throws IOException {
        if (outcome == NotificationOutcome.CONTACT_UNAVAILABLE) {
            LOG.warn(
                    "Seller notification contact is unavailable; moving message to {}",
                    DEAD_LETTER_QUEUE);
            publishAndAcknowledge(
                    message, channel, deliveryTag, deadLetterPublisher::moveToDeadLetter);
            return;
        }
        channel.basicAck(deliveryTag, false);
    }

    private void handleTransientFailure(
            Message message, Channel channel, long deliveryTag, RuntimeException exception)
            throws IOException {
        int attempt = retryAttempts.currentAttempt(message);
        if (attempt < RetryAttempts.MAX_ATTEMPTS) {
            LOG.warn(
                    "Seller notification processing failed on attempt {} of {}; scheduling retry",
                    attempt,
                    RetryAttempts.MAX_ATTEMPTS,
                    exception);
            publishAndAcknowledge(message, channel, deliveryTag, deadLetterPublisher::moveToRetry);
            return;
        }
        LOG.error(
                "Seller notification processing exhausted {} attempts; moving message to {}",
                RetryAttempts.MAX_ATTEMPTS,
                DEAD_LETTER_QUEUE,
                exception);
        publishAndAcknowledge(
                message, channel, deliveryTag, deadLetterPublisher::moveToDeadLetter);
    }

    private void publishAndAcknowledge(
            Message message, Channel channel, long deliveryTag, Consumer<Message> publisher)
            throws IOException {
        try {
            publisher.accept(message);
            channel.basicAck(deliveryTag, false);
        } catch (RuntimeException ignored) {
            LOG.warn("Failed to publish seller notification message; requeueing delivery");
            channel.basicNack(deliveryTag, false, true);
        }
    }
}
