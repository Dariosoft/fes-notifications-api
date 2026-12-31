package com.friendlyeshop.notifications.messaging.rabbit.listener;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.friendlyeshop.notifications.exception.InvalidSellerNotificationException;
import com.friendlyeshop.notifications.messaging.rabbit.RetryAttempts;
import com.friendlyeshop.notifications.messaging.rabbit.publisher.DeadLetterPublisher;
import com.friendlyeshop.notifications.service.NotificationOutcome;
import com.friendlyeshop.notifications.service.SellerNotificationService;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

@ExtendWith(MockitoExtension.class)
class SellerNotificationListenerTest {

    private static final String BODY = "{\"eventType\":\"order.placed\"}";

    private static final String MESSAGE_ID = "message-1";

    private static final long DELIVERY_TAG = 7L;

    @Mock
    private SellerNotificationService service;

    @Mock
    private RetryAttempts retryAttempts;

    @Mock
    private DeadLetterPublisher publisher;

    @Mock
    private Channel channel;

    @Mock
    private Message message;

    @Mock
    private MessageProperties properties;

    private SellerNotificationListener listener;

    @BeforeEach
    void setUp() {
        listener = new SellerNotificationListener(service, retryAttempts, publisher);
        when(message.getMessageProperties()).thenReturn(properties);
        when(message.getBody()).thenReturn(BODY.getBytes(UTF_8));
        when(properties.getDeliveryTag()).thenReturn(DELIVERY_TAG);
        when(properties.getMessageId()).thenReturn(MESSAGE_ID);
    }

    @ParameterizedTest
    @EnumSource(value = NotificationOutcome.class,
            names = {"DELIVERED", "DUPLICATE", "IGNORED"})
    void acknowledgesSuccessfulDuplicateAndIgnoredOutcomes(NotificationOutcome outcome)
            throws IOException {
        when(service.process(MESSAGE_ID, BODY)).thenReturn(outcome);

        listener.onSellerNotification(message, channel);

        verify(channel).basicAck(DELIVERY_TAG, false);
        verifyNoInteractions(retryAttempts, publisher);
    }

    @Test
    void movesContactUnavailableMessagesToTheDeadLetterQueueWithoutRetries() throws IOException {
        when(service.process(MESSAGE_ID, BODY)).thenReturn(NotificationOutcome.CONTACT_UNAVAILABLE);

        listener.onSellerNotification(message, channel);

        verify(publisher).moveToDeadLetter(message);
        verify(publisher, never()).moveToRetry(message);
        verifyNoInteractions(retryAttempts);
        verify(channel).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void movesInvalidMessagesToTheDeadLetterQueueWithoutRetries() throws IOException {
        doThrow(new InvalidSellerNotificationException("invalid"))
                .when(service).process(MESSAGE_ID, BODY);

        listener.onSellerNotification(message, channel);

        verify(publisher).moveToDeadLetter(message);
        verify(publisher, never()).moveToRetry(message);
        verifyNoInteractions(retryAttempts);
        verify(channel).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void requeuesWhenPublishingContactUnavailableToTheDeadLetterQueueFails() throws IOException {
        when(service.process(MESSAGE_ID, BODY)).thenReturn(NotificationOutcome.CONTACT_UNAVAILABLE);
        doThrow(new IllegalStateException("rabbit down"))
                .when(publisher).moveToDeadLetter(message);

        listener.onSellerNotification(message, channel);

        verify(channel).basicNack(DELIVERY_TAG, false, true);
        verify(channel, never()).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void requeuesWhenPublishingAnInvalidMessageToTheDeadLetterQueueFails() throws IOException {
        doThrow(new InvalidSellerNotificationException("invalid"))
                .when(service).process(MESSAGE_ID, BODY);
        doThrow(new IllegalStateException("rabbit down"))
                .when(publisher).moveToDeadLetter(message);

        listener.onSellerNotification(message, channel);

        verify(channel).basicNack(DELIVERY_TAG, false, true);
        verify(channel, never()).basicAck(DELIVERY_TAG, false);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4})
    void schedulesARetryBeforeExhaustion(int attempt) throws IOException {
        doThrow(new IllegalStateException("transient")).when(service).process(MESSAGE_ID, BODY);
        when(retryAttempts.currentAttempt(message)).thenReturn(attempt);

        listener.onSellerNotification(message, channel);

        verify(retryAttempts).currentAttempt(message);
        verify(publisher).moveToRetry(message);
        verify(publisher, never()).moveToDeadLetter(message);
        verify(channel).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void movesToTheDeadLetterQueueOnTheFifthAttempt() throws IOException {
        doThrow(new IllegalStateException("transient")).when(service).process(MESSAGE_ID, BODY);
        when(retryAttempts.currentAttempt(message)).thenReturn(RetryAttempts.MAX_ATTEMPTS);

        listener.onSellerNotification(message, channel);

        verify(retryAttempts).currentAttempt(message);
        verify(publisher).moveToDeadLetter(message);
        verify(publisher, never()).moveToRetry(message);
        verify(channel).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void requeuesWhenPublishingToTheRetryQueueFails() throws IOException {
        doThrow(new IllegalStateException("transient")).when(service).process(MESSAGE_ID, BODY);
        when(retryAttempts.currentAttempt(message)).thenReturn(2);
        doThrow(new IllegalStateException("rabbit down")).when(publisher).moveToRetry(message);

        listener.onSellerNotification(message, channel);

        verify(channel).basicNack(DELIVERY_TAG, false, true);
        verify(channel, never()).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void requeuesWhenPublishingToTheDeadLetterQueueFailsOnExhaustion() throws IOException {
        doThrow(new IllegalStateException("transient")).when(service).process(MESSAGE_ID, BODY);
        when(retryAttempts.currentAttempt(message)).thenReturn(RetryAttempts.MAX_ATTEMPTS);
        doThrow(new IllegalStateException("rabbit down"))
                .when(publisher).moveToDeadLetter(message);

        listener.onSellerNotification(message, channel);

        verify(channel).basicNack(DELIVERY_TAG, false, true);
        verify(channel, never()).basicAck(DELIVERY_TAG, false);
    }
}
