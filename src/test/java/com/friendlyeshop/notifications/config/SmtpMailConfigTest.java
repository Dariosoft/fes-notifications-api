package com.friendlyeshop.notifications.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class SmtpMailConfigTest {

    private static final String HOST = "smtp.example.com";

    private static final int PORT = 2525;

    private final SmtpMailConfig config = new SmtpMailConfig();

    @Test
    void configuresSenderWithCredentialsAndStarttls() {
        SmtpProperties properties = properties("mailer", "secret", true);

        JavaMailSenderImpl mailSender = buildSender(properties);

        assertEquals(HOST, mailSender.getHost());
        assertEquals(PORT, mailSender.getPort());
        assertEquals("UTF-8", mailSender.getDefaultEncoding());
        assertEquals("mailer", mailSender.getUsername());
        assertEquals("secret", mailSender.getPassword());
        assertMailFlags(mailSender.getJavaMailProperties(), "true", "true");
    }

    @Test
    void configuresStarttlsWithoutCredentials() {
        SmtpProperties properties = properties("", "", true);

        JavaMailSenderImpl mailSender = buildSender(properties);

        assertNull(mailSender.getUsername());
        assertNull(mailSender.getPassword());
        assertMailFlags(mailSender.getJavaMailProperties(), "false", "true");
    }

    @Test
    void disablesStarttlsWithCredentials() {
        SmtpProperties properties = properties("mailer", "secret", false);

        JavaMailSenderImpl mailSender = buildSender(properties);

        assertEquals("mailer", mailSender.getUsername());
        assertEquals("secret", mailSender.getPassword());
        assertMailFlags(mailSender.getJavaMailProperties(), "true", "false");
    }

    @Test
    void disablesAuthenticationWhenCredentialsAreAbsent() {
        SmtpProperties properties = properties("", "", false);

        JavaMailSenderImpl mailSender = buildSender(properties);

        assertNull(mailSender.getUsername());
        assertNull(mailSender.getPassword());
        assertMailFlags(mailSender.getJavaMailProperties(), "false", "false");
    }

    @Test
    void disablesAuthenticationWhenOnlyUsernameIsDefined() {
        SmtpProperties properties = properties("mailer", "", false);

        JavaMailSenderImpl mailSender = buildSender(properties);

        assertNull(mailSender.getUsername());
        assertNull(mailSender.getPassword());
        assertMailFlags(mailSender.getJavaMailProperties(), "false", "false");
    }

    @Test
    void disablesAuthenticationWhenOnlyPasswordIsDefined() {
        SmtpProperties properties = properties("", "secret", false);

        JavaMailSenderImpl mailSender = buildSender(properties);

        assertNull(mailSender.getUsername());
        assertNull(mailSender.getPassword());
        assertMailFlags(mailSender.getJavaMailProperties(), "false", "false");
    }

    @Test
    void doesNotConnectToSmtpServerWhenBuildingSender() {
        SmtpProperties properties = new SmtpProperties();
        properties.setHost("127.0.0.1");
        properties.setPort(1);
        properties.setUsername("mailer");
        properties.setPassword("secret");
        properties.setFromName("Friendly E-Shop");
        properties.setFrom("no-reply@friendly-e-shop.cloud");
        properties.setStarttls(true);

        assertDoesNotThrow(() -> config.javaMailSender(properties));
    }

    private JavaMailSenderImpl buildSender(SmtpProperties properties) {
        return assertInstanceOf(JavaMailSenderImpl.class, config.javaMailSender(properties));
    }

    private static SmtpProperties properties(String username, String password, boolean starttls) {
        SmtpProperties properties = new SmtpProperties();
        properties.setHost(HOST);
        properties.setPort(PORT);
        properties.setUsername(username);
        properties.setPassword(password);
        properties.setFrom("no-reply@friendly-e-shop.cloud");
        properties.setFromName("Friendly E-Shop");
        properties.setStarttls(starttls);
        return properties;
    }

    private static void assertMailFlags(Properties mailProperties, String auth, String starttls) {
        assertEquals(auth, mailProperties.getProperty("mail.smtp.auth"));
        assertEquals(starttls, mailProperties.getProperty("mail.smtp.starttls.enable"));
        assertEquals(starttls, mailProperties.getProperty("mail.smtp.starttls.required"));
    }
}
