package com.friendlyeshop.notifications.client.email;

import com.friendlyeshop.notifications.client.EmailMessage;
import com.friendlyeshop.notifications.client.EmailSender;
import com.friendlyeshop.notifications.config.SmtpProperties;
import jakarta.mail.internet.InternetAddress;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender javaMailSender;

    private final SmtpProperties smtpProperties;

    public SmtpEmailSender(JavaMailSender javaMailSender, SmtpProperties smtpProperties) {
        this.javaMailSender = javaMailSender;
        this.smtpProperties = smtpProperties;
    }

    @Override
    public void send(EmailMessage message) {
        SimpleMailMessage mailMessage = new SimpleMailMessage();
        mailMessage.setTo(message.to());
        mailMessage.setSubject(message.subject());
        mailMessage.setText(message.body());
        mailMessage.setFrom(resolveFrom());
        javaMailSender.send(mailMessage);
    }

    private String resolveFrom() {
        String from = smtpProperties.getFrom();
        String fromName = smtpProperties.getFromName();
        if (!StringUtils.hasText(fromName)) {
            return from;
        }
        try {
            return new InternetAddress(from, fromName, StandardCharsets.UTF_8.name()).toString();
        } catch (UnsupportedEncodingException exception) {
            throw new IllegalStateException("UTF-8 encoding is not supported", exception);
        }
    }
}
