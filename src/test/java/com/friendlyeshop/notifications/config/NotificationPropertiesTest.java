package com.friendlyeshop.notifications.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.json.JsonMapper;

class NotificationPropertiesTest {

    private static final String SECRET_TOKEN = "super-secret-access-token-value";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withBean(JsonMapper.class, () -> JsonMapper.builder().build())
            .withUserConfiguration(NotificationClientConfig.class);

    @Test
    void bindsValidConfiguration() {
        contextRunner
                .withPropertyValues(propertiesWithout(Map.of()))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    NotificationProperties properties = context.getBean(NotificationProperties.class);
                    assertThat(properties.getWhatsapp().getApiBaseUrl())
                            .isEqualTo("https://graph.facebook.com/v21.0");
                    assertThat(properties.getWhatsapp().getPhoneNumberId()).isEqualTo("1234567890");
                    assertThat(properties.getWhatsapp().getAccessToken()).isEqualTo(SECRET_TOKEN);
                    assertThat(properties.getWhatsapp().getTemplateName()).isEqualTo("order_placed");
                    assertThat(properties.getWhatsapp().getTemplateLanguage()).isEqualTo("es");
                    assertThat(properties.getAccountApiBaseUrl()).isEqualTo("https://account.internal");
                    assertThat(properties.getPublicStoreBaseUrl()).isEqualTo("https://shop.example.com");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "WHATSAPP_API_BASE_URL",
        "WHATSAPP_PHONE_NUMBER_ID",
        "WHATSAPP_ACCESS_TOKEN",
        "WHATSAPP_TEMPLATE_NAME",
        "WHATSAPP_TEMPLATE_LANGUAGE",
        "ACCOUNT_API_BASE_URL",
        "PUBLIC_STORE_BASE_URL"
    })
    void failsStartupWhenAVariableIsMissing(String variable) {
        contextRunner
                .withPropertyValues(propertiesWithout(Collections.singletonMap(variable, null)))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(failureMessage(context.getStartupFailure())).contains(variable);
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "WHATSAPP_API_BASE_URL",
        "WHATSAPP_PHONE_NUMBER_ID",
        "WHATSAPP_ACCESS_TOKEN",
        "WHATSAPP_TEMPLATE_NAME",
        "WHATSAPP_TEMPLATE_LANGUAGE",
        "ACCOUNT_API_BASE_URL",
        "PUBLIC_STORE_BASE_URL"
    })
    void failsStartupWhenAVariableIsEmpty(String variable) {
        contextRunner
                .withPropertyValues(propertiesWithout(Map.of(variable, "")))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(failureMessage(context.getStartupFailure())).contains(variable);
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "WHATSAPP_API_BASE_URL",
        "ACCOUNT_API_BASE_URL",
        "PUBLIC_STORE_BASE_URL"
    })
    void failsStartupWhenAUrlVariableIsInvalid(String variable) {
        String[] invalidValues = {"not-a-url", "ftp://example.com", "https://", "/relative"};
        for (String invalid : invalidValues) {
            contextRunner
                    .withPropertyValues(propertiesWithout(Map.of(variable, invalid)))
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(failureMessage(context.getStartupFailure())).contains(variable);
                    });
        }
    }

    @Test
    void neverExposesTheAccessTokenValueInTheFailureMessage() {
        contextRunner
                .withPropertyValues(propertiesWithout(Map.of("ACCOUNT_API_BASE_URL", "not-a-url")))
                .run(context -> {
                    assertThat(context).hasFailed();
                    String message = failureMessage(context.getStartupFailure());
                    assertThat(message).contains("ACCOUNT_API_BASE_URL");
                    assertThat(message).doesNotContain(SECRET_TOKEN);
                });
    }

    private static String[] propertiesWithout(Map<String, String> overrides) {
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("WHATSAPP_API_BASE_URL", "https://graph.facebook.com/v21.0");
        properties.put("WHATSAPP_PHONE_NUMBER_ID", "1234567890");
        properties.put("WHATSAPP_ACCESS_TOKEN", SECRET_TOKEN);
        properties.put("WHATSAPP_TEMPLATE_NAME", "order_placed");
        properties.put("WHATSAPP_TEMPLATE_LANGUAGE", "es");
        properties.put("ACCOUNT_API_BASE_URL", "https://account.internal");
        properties.put("PUBLIC_STORE_BASE_URL", "https://shop.example.com");
        overrides.forEach((key, value) -> {
            if (value == null) {
                properties.remove(key);
            } else {
                properties.put(key, value);
            }
        });
        return properties.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .toArray(String[]::new);
    }

    private static String failureMessage(Throwable failure) {
        StringBuilder messages = new StringBuilder();
        Throwable current = failure;
        while (current != null) {
            if (current.getMessage() != null) {
                messages.append(current.getMessage()).append('\n');
            }
            current = current.getCause();
        }
        return messages.toString();
    }
}
