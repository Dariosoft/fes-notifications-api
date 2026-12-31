package com.friendlyeshop.notifications.client;

import com.friendlyeshop.notifications.config.NotificationProperties;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

public class WhatsAppCloudApiClient {

    private final RestClient restClient;

    private final NotificationProperties properties;

    public WhatsAppCloudApiClient(RestClient restClient, NotificationProperties properties) {
        this.restClient = restClient;
        this.properties = properties;
    }

    public void sendTemplate(
            String recipientPhone,
            String templateName,
            String templateLanguage,
            String orderNumber,
            String orderUrl) {
        postTemplate(templatePayload(
                recipientPhone, templateName, templateLanguage, orderNumber, orderUrl));
    }

    private void postTemplate(Map<String, Object> payload) {
        try {
            restClient.post()
                    .uri("/{phoneNumberId}/messages", properties.getWhatsapp().getPhoneNumberId())
                    .header(
                            HttpHeaders.AUTHORIZATION,
                            "Bearer " + properties.getWhatsapp().getAccessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException exception) {
            throw new IllegalStateException(
                    "WhatsApp Cloud API rejected the message with status "
                            + exception.getStatusCode().value(),
                    exception);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("WhatsApp Cloud API request failed", exception);
        }
    }

    private Map<String, Object> templatePayload(
            String recipientPhone,
            String templateName,
            String templateLanguage,
            String orderNumber,
            String orderUrl) {
        Map<String, Object> bodyComponent = Map.of(
                "type", "body",
                "parameters", List.of(
                        Map.of("type", "text", "text", orderNumber),
                        Map.of("type", "text", "text", orderUrl)));
        Map<String, Object> template = Map.of(
                "name", templateName,
                "language", Map.of("code", templateLanguage),
                "components", List.of(bodyComponent));
        return Map.of(
                "messaging_product", "whatsapp",
                "to", recipientPhone,
                "type", "template",
                "template", template);
    }
}
