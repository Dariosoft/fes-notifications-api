package com.friendlyeshop.notifications.config;

import java.util.Properties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.util.StringUtils;

@Configuration
@EnableConfigurationProperties(SmtpProperties.class)
public class SmtpMailConfig {

    private static final String DEFAULT_ENCODING = "UTF-8";

    @Bean
    public JavaMailSender javaMailSender(SmtpProperties properties) {
        JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
        mailSender.setHost(properties.getHost());
        mailSender.setPort(properties.getPort());
        mailSender.setDefaultEncoding(DEFAULT_ENCODING);
        Properties mailProperties = mailSender.getJavaMailProperties();
        configureAuthentication(mailSender, mailProperties, properties);
        configureStarttls(mailProperties, properties.isStarttls());
        return mailSender;
    }

    private static void configureAuthentication(
            JavaMailSenderImpl mailSender, Properties mailProperties, SmtpProperties properties) {
        boolean hasCredentials =
                StringUtils.hasText(properties.getUsername()) && StringUtils.hasText(properties.getPassword());
        if (hasCredentials) {
            mailSender.setUsername(properties.getUsername());
            mailSender.setPassword(properties.getPassword());
        }
        mailProperties.setProperty("mail.smtp.auth", Boolean.toString(hasCredentials));
    }

    private static void configureStarttls(Properties mailProperties, boolean starttls) {
        String starttlsValue = Boolean.toString(starttls);
        mailProperties.setProperty("mail.smtp.starttls.enable", starttlsValue);
        mailProperties.setProperty("mail.smtp.starttls.required", starttlsValue);
    }
}
