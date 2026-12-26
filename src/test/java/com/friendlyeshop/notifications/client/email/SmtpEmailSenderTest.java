package com.friendlyeshop.notifications.client.email;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.friendlyeshop.notifications.client.EmailMessage;
import com.friendlyeshop.notifications.config.SmtpProperties;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class SmtpEmailSenderTest {

    private static final String FROM_ADDRESS = "no-reply@friendly-e-shop.cloud";

    private static final String FROM_NAME = "Friendly E-Shop";

    private static final String RECIPIENT = "buyer@example.com";

    private static final String SUBJECT = "Order confirmed";

    private static final String BODY = "Thanks for your purchase";

    private final JavaMailSender javaMailSender = mock(JavaMailSender.class);

    @Test
    void sendsMessageWithConfiguredSenderName() throws AddressException {
        SmtpEmailSender sender = senderWithFromName(FROM_NAME);

        sender.send(new EmailMessage(RECIPIENT, SUBJECT, BODY));

        SimpleMailMessage sentMessage = captureSentMessage();
        assertArrayEquals(new String[] {RECIPIENT}, sentMessage.getTo());
        assertEquals(SUBJECT, sentMessage.getSubject());
        assertEquals(BODY, sentMessage.getText());
        InternetAddress senderAddress = new InternetAddress(sentMessage.getFrom());
        assertEquals(FROM_ADDRESS, senderAddress.getAddress());
        assertEquals(FROM_NAME, senderAddress.getPersonal());
    }

    @Test
    void sendsMessageWithPlainAddressWhenFromNameIsEmpty() {
        SmtpEmailSender sender = senderWithFromName("");

        sender.send(new EmailMessage(RECIPIENT, SUBJECT, BODY));

        assertEquals(FROM_ADDRESS, captureSentMessage().getFrom());
    }

    @Test
    void propagatesMailExceptionWhenSendingFails() {
        SmtpEmailSender sender = senderWithFromName(FROM_NAME);
        MailSendException failure = new MailSendException("SMTP server unavailable");
        doThrow(failure).when(javaMailSender).send(any(SimpleMailMessage.class));

        MailException thrown = assertThrows(
                MailException.class,
                () -> sender.send(new EmailMessage(RECIPIENT, SUBJECT, BODY)));

        assertSame(failure, thrown);
    }

    private SmtpEmailSender senderWithFromName(String fromName) {
        SmtpProperties properties = new SmtpProperties();
        properties.setFrom(FROM_ADDRESS);
        properties.setFromName(fromName);
        return new SmtpEmailSender(javaMailSender, properties);
    }

    private SimpleMailMessage captureSentMessage() {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(captor.capture());
        return captor.getValue();
    }
}
