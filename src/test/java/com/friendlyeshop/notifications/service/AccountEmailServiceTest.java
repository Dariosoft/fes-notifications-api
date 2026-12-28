package com.friendlyeshop.notifications.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.friendlyeshop.notifications.client.EmailMessage;
import com.friendlyeshop.notifications.client.EmailSender;
import com.friendlyeshop.notifications.exception.InvalidAccountEmailMessageException;
import com.friendlyeshop.notifications.messaging.rabbit.codec.AccountEmailMessageCodec;
import com.friendlyeshop.notifications.repository.AccountEmailDeliveryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class AccountEmailServiceTest {

    private static final String BODY = "{\"messageId\":\"message-1\","
            + "\"template\":\"ACCOUNT_VERIFICATION\","
            + "\"to\":\"ada@example.com\","
            + "\"variables\":{"
            + "\"actionUrl\":\"https://shop.example.com/verify\","
            + "\"expiresInMinutes\":30,"
            + "\"recipientName\":\"Ada Lovelace\"}}";

    @Mock
    private AccountEmailDeliveryRepository deliveryRepository;

    @Mock
    private EmailSender emailSender;

    private AccountEmailService service;

    @BeforeEach
    void setUp() {
        service = new AccountEmailService(
                new AccountEmailMessageCodec(JsonMapper.builder().build()),
                new AccountEmailTemplateRenderer(),
                deliveryRepository,
                emailSender);
    }

    @Test
    void insertsTheMessageBeforeSendingTheRenderedEmail() {
        when(deliveryRepository.insertIfAbsent(
                "message-1", "ACCOUNT_VERIFICATION", "ada@example.com", "SENT"))
                .thenReturn(1);
        ArgumentCaptor<EmailMessage> emailCaptor = ArgumentCaptor.forClass(EmailMessage.class);

        service.process(BODY);

        InOrder order = inOrder(deliveryRepository, emailSender);
        order.verify(deliveryRepository).insertIfAbsent(
                "message-1", "ACCOUNT_VERIFICATION", "ada@example.com", "SENT");
        order.verify(emailSender).send(emailCaptor.capture());
        assertThat(emailCaptor.getValue().to()).isEqualTo("ada@example.com");
        assertThat(emailCaptor.getValue().subject()).isEqualTo("Verifica tu cuenta");
        assertThat(emailCaptor.getValue().body())
                .contains("Ada Lovelace")
                .contains("https://shop.example.com/verify")
                .contains("30 minutos");
    }

    @Test
    void doesNotSendWhenTheMessageWasAlreadyDelivered() {
        when(deliveryRepository.insertIfAbsent(
                "message-1", "ACCOUNT_VERIFICATION", "ada@example.com", "SENT"))
                .thenReturn(0);

        service.process(BODY);

        verify(emailSender, never()).send(any());
    }

    @Test
    void propagatesMailExceptionsWithoutReportingSuccess() {
        when(deliveryRepository.insertIfAbsent(
                "message-1", "ACCOUNT_VERIFICATION", "ada@example.com", "SENT"))
                .thenReturn(1);
        doThrow(new MailSendException("smtp down")).when(emailSender).send(any(EmailMessage.class));

        assertThatThrownBy(() -> service.process(BODY))
                .isInstanceOf(MailSendException.class);
        verify(deliveryRepository).insertIfAbsent(
                "message-1", "ACCOUNT_VERIFICATION", "ada@example.com", "SENT");
        verify(emailSender).send(any(EmailMessage.class));
    }

    @Test
    void rejectsInvalidMessagesWithoutTouchingTheDatabaseOrSender() {
        assertThatThrownBy(() -> service.process("{not-json"))
                .isInstanceOf(InvalidAccountEmailMessageException.class);

        verifyNoInteractions(deliveryRepository, emailSender);
    }
}
