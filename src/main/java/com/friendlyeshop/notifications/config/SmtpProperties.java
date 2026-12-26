package com.friendlyeshop.notifications.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.smtp")
public class SmtpProperties {

    private String host;

    private int port;

    private String username;

    private String password;

    private String from;

    private String fromName;

    private boolean starttls;
}
