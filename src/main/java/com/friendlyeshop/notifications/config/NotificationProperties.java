package com.friendlyeshop.notifications.config;

import jakarta.annotation.PostConstruct;
import java.net.URI;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.notifications")
public class NotificationProperties {

    private static final String WHATSAPP_API_BASE_URL = "WHATSAPP_API_BASE_URL";

    private static final String WHATSAPP_PHONE_NUMBER_ID = "WHATSAPP_PHONE_NUMBER_ID";

    private static final String WHATSAPP_ACCESS_TOKEN = "WHATSAPP_ACCESS_TOKEN";

    private static final String WHATSAPP_TEMPLATE_NAME = "WHATSAPP_TEMPLATE_NAME";

    private static final String WHATSAPP_TEMPLATE_LANGUAGE = "WHATSAPP_TEMPLATE_LANGUAGE";

    private static final String ACCOUNT_API_BASE_URL = "ACCOUNT_API_BASE_URL";

    private static final String PUBLIC_STORE_BASE_URL = "PUBLIC_STORE_BASE_URL";

    private Whatsapp whatsapp = new Whatsapp();

    private String accountApiBaseUrl;

    private String publicStoreBaseUrl;

    @PostConstruct
    public void validate() {
        requireText(whatsapp.getApiBaseUrl(), WHATSAPP_API_BASE_URL);
        requireHttpUrl(whatsapp.getApiBaseUrl(), WHATSAPP_API_BASE_URL);
        requireText(whatsapp.getPhoneNumberId(), WHATSAPP_PHONE_NUMBER_ID);
        requireText(whatsapp.getAccessToken(), WHATSAPP_ACCESS_TOKEN);
        requireText(whatsapp.getTemplateName(), WHATSAPP_TEMPLATE_NAME);
        requireText(whatsapp.getTemplateLanguage(), WHATSAPP_TEMPLATE_LANGUAGE);
        requireText(accountApiBaseUrl, ACCOUNT_API_BASE_URL);
        requireHttpUrl(accountApiBaseUrl, ACCOUNT_API_BASE_URL);
        requireText(publicStoreBaseUrl, PUBLIC_STORE_BASE_URL);
        requireHttpUrl(publicStoreBaseUrl, PUBLIC_STORE_BASE_URL);
    }

    private void requireText(String value, String variableName) {
        if (!StringUtils.hasText(value) || isUnresolvedPlaceholder(value)) {
            throw new IllegalStateException(
                    "Invalid notification configuration: " + variableName + " must be set");
        }
    }

    private boolean isUnresolvedPlaceholder(String value) {
        String trimmed = value.trim();
        return trimmed.startsWith("${") && trimmed.endsWith("}");
    }

    private void requireHttpUrl(String value, String variableName) {
        URI uri;
        try {
            uri = URI.create(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Invalid notification configuration: " + variableName + " must be an http(s) URL",
                    exception);
        }
        String scheme = uri.getScheme();
        boolean httpScheme = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        if (!uri.isAbsolute() || !httpScheme || !StringUtils.hasText(uri.getHost())) {
            throw new IllegalStateException(
                    "Invalid notification configuration: " + variableName + " must be an absolute http(s) URL");
        }
    }

    @Getter
    @Setter
    public static class Whatsapp {

        private String apiBaseUrl;

        private String phoneNumberId;

        private String accessToken;

        private String templateName;

        private String templateLanguage;
    }
}
