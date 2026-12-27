package com.friendlyeshop.notifications.messaging.rabbit.listener;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.friendlyeshop.notifications.exception.InvalidAccountEmailMessageException;
import com.friendlyeshop.notifications.messaging.rabbit.RetryAttempts;
import com.friendlyeshop.notifications.messaging.rabbit.publisher.DeadLetterPublisher;
import com.friendlyeshop.notifications.service.AccountEmailService;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

@ExtendWith(MockitoExtension.class)
class AccountEmailListenerTest {

    private static final String BODY = "{\"messageId\":\"message-1\"}";

    private static final long DELIVERY_TAG = 11L;

    @Mock
    private AccountEmailService service;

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

    private AccountEmailListener listener;

    @BeforeEach
    void setUp() {
        listener = new AccountEmailListener(service, retryAttempts, publisher);
        when(message.getMessageProperties()).thenReturn(properties);
        when(message.getBody()).thenReturn(BODY.getBytes(UTF_8));
        when(properties.getDeliveryTag()).thenReturn(DELIVERY_TAG);
    }

    @Test
    void acknowledgesAProcessedAccountEmail() throws IOException {
        listener.onAccountEmail(message, channel);

        verify(service).process(BODY);
        verify(channel).basicAck(DELIVERY_TAG, false);
        verifyNoInteractions(publisher);
    }

    @Test
    void movesAnInvalidMessageToTheDeadLetterQueueAndAcknowledgesWithoutRetry() throws IOException {
        doThrow(new InvalidAccountEmailMessageException("invalid"))
                .when(service).process(BODY);

        listener.onAccountEmail(message, channel);

        verify(publisher).moveAccountEmailToDeadLetter(message);
        verify(publisher, never()).moveAccountEmailToRetry(message);
        verifyNoInteractions(retryAttempts);
        verify(channel).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void requeuesWhenPublishingAnInvalidMessageToTheDeadLetterQueueFails() throws IOException {
        doThrow(new InvalidAccountEmailMessageException("invalid"))
                .when(service).process(BODY);
        doThrow(new IllegalStateException("rabbit down"))
                .when(publisher).moveAccountEmailToDeadLetter(message);

        listener.onAccountEmail(message, channel);

        verify(channel).basicNack(DELIVERY_TAG, false, true);
        verify(channel, never()).basicAck(DELIVERY_TAG, false);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4})
    void schedulesARetryBeforeExhaustion(int attempt) throws IOException {
        doThrow(new IllegalStateException("smtp down")).when(service).process(BODY);
        when(retryAttempts.currentAttempt(message, "account.email.retry")).thenReturn(attempt);

        listener.onAccountEmail(message, channel);

        verify(retryAttempts).currentAttempt(message, "account.email.retry");
        verify(publisher).moveAccountEmailToRetry(message);
        verify(publisher, never()).moveAccountEmailToDeadLetter(message);
        verify(channel).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void movesToTheDeadLetterQueueOnTheFifthAttempt() throws IOException {
        doThrow(new IllegalStateException("smtp down")).when(service).process(BODY);
        when(retryAttempts.currentAttempt(message, "account.email.retry"))
                .thenReturn(RetryAttempts.MAX_ATTEMPTS);

        listener.onAccountEmail(message, channel);

        verify(retryAttempts).currentAttempt(message, "account.email.retry");
        verify(publisher).moveAccountEmailToDeadLetter(message);
        verify(publisher, never()).moveAccountEmailToRetry(message);
        verify(channel).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void requeuesWhenPublishingToTheRetryQueueFails() throws IOException {
        doThrow(new IllegalStateException("smtp down")).when(service).process(BODY);
        when(retryAttempts.currentAttempt(message, "account.email.retry")).thenReturn(2);
        doThrow(new IllegalStateException("rabbit down"))
                .when(publisher).moveAccountEmailToRetry(message);

        listener.onAccountEmail(message, channel);

        verify(channel).basicNack(DELIVERY_TAG, false, true);
        verify(channel, never()).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void requeuesWhenPublishingToTheDeadLetterQueueFails() throws IOException {
        doThrow(new IllegalStateException("smtp down")).when(service).process(BODY);
        when(retryAttempts.currentAttempt(message, "account.email.retry"))
                .thenReturn(RetryAttempts.MAX_ATTEMPTS);
        doThrow(new IllegalStateException("rabbit down"))
                .when(publisher).moveAccountEmailToDeadLetter(message);

        listener.onAccountEmail(message, channel);

        verify(channel).basicNack(DELIVERY_TAG, false, true);
        verify(channel, never()).basicAck(DELIVERY_TAG, false);
    }
}
