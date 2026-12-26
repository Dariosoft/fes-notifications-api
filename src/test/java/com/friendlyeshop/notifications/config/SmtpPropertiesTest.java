package com.friendlyeshop.notifications.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class SmtpPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(SmtpMailConfig.class);

    @Test
    void bindsLocalDefaultsWhenVariablesAreAbsent() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            SmtpProperties properties = context.getBean(SmtpProperties.class);
            assertThat(properties.getHost()).isEqualTo("localhost");
            assertThat(properties.getPort()).isEqualTo(1025);
            assertThat(properties.getUsername()).isEmpty();
            assertThat(properties.getPassword()).isEmpty();
            assertThat(properties.getFrom()).isEqualTo("no-reply@friendly-e-shop.cloud");
            assertThat(properties.getFromName()).isEqualTo("Friendly E-Shop");
            assertThat(properties.isStarttls()).isFalse();
        });
    }

    @Test
    void bindsOverridesFromSmtpEnvironmentVariables() {
        contextRunner
                .withPropertyValues(
                        "SMTP_HOST=smtp.brevo.com",
                        "SMTP_PORT=587",
                        "SMTP_USERNAME=mailer",
                        "SMTP_PASSWORD=secret",
                        "SMTP_FROM=orders@friendly-e-shop.cloud",
                        "SMTP_FROM_NAME=Friendly E-Shop Orders",
                        "SMTP_STARTTLS=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    SmtpProperties properties = context.getBean(SmtpProperties.class);
                    assertThat(properties.getHost()).isEqualTo("smtp.brevo.com");
                    assertThat(properties.getPort()).isEqualTo(587);
                    assertThat(properties.getUsername()).isEqualTo("mailer");
                    assertThat(properties.getPassword()).isEqualTo("secret");
                    assertThat(properties.getFrom()).isEqualTo("orders@friendly-e-shop.cloud");
                    assertThat(properties.getFromName()).isEqualTo("Friendly E-Shop Orders");
                    assertThat(properties.isStarttls()).isTrue();
                });
    }
}
