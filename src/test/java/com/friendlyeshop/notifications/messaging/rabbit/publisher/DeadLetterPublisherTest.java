package com.friendlyeshop.notifications.messaging.rabbit.publisher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class DeadLetterPublisherTest {

    @Test
    void movesMessageToTheRetryQueue() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        DeadLetterPublisher publisher = new DeadLetterPublisher(template);
        Message message = new Message("{}".getBytes(StandardCharsets.UTF_8), new MessageProperties());

        publisher.moveToRetry(message);

        verify(template).send(eq(""), eq("seller.notify.retry"), any(Message.class));
    }

    @Test
    void movesExhaustedMessageToTheDeadLetterQueue() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        DeadLetterPublisher publisher = new DeadLetterPublisher(template);
        Message message = new Message("{}".getBytes(StandardCharsets.UTF_8), new MessageProperties());

        publisher.moveToDeadLetter(message);

        verify(template).send(eq(""), eq("seller.notify.dlq"), any(Message.class));
    }

    @Test
    void movesAccountEmailMessageToTheRetryQueueWithACloneAndHeaders() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        DeadLetterPublisher publisher = new DeadLetterPublisher(template);
        Message message = messageWithXDeath();
        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);

        publisher.moveAccountEmailToRetry(message);

        verify(template).send(eq(""), eq("account.email.retry"), captor.capture());
        assertCloneWithHeaders(message, captor.getValue());
    }

    @Test
    void movesExhaustedAccountEmailMessageToTheDeadLetterQueueWithACloneAndHeaders() {
        RabbitTemplate template = mock(RabbitTemplate.class);
        DeadLetterPublisher publisher = new DeadLetterPublisher(template);
        Message message = messageWithXDeath();
        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);

        publisher.moveAccountEmailToDeadLetter(message);

        verify(template).send(eq(""), eq("account.email.dlq"), captor.capture());
        assertCloneWithHeaders(message, captor.getValue());
    }

    private static Message messageWithXDeath() {
        MessageProperties properties = new MessageProperties();
        properties.setHeader(MessageProperties.X_DEATH, List.of(Map.of(
                "queue", "account.email.retry",
                "count", 1L)));
        return new Message("{\"messageId\":\"message-1\"}".getBytes(StandardCharsets.UTF_8), properties);
    }

    private static void assertCloneWithHeaders(Message original, Message published) {
        assertThat(published).isNotSameAs(original);
        assertThat(published.getBody()).isEqualTo(original.getBody());
        assertThat(published.getMessageProperties().getHeaders())
                .containsEntry(MessageProperties.X_DEATH, original.getMessageProperties()
                        .getHeaders().get(MessageProperties.X_DEATH));
    }
}
