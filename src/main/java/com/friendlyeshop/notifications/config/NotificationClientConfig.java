package com.friendlyeshop.notifications.config;

import com.friendlyeshop.notifications.client.AccountShopSpecsClient;
import com.friendlyeshop.notifications.client.WhatsAppCloudApiClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties(NotificationProperties.class)
public class NotificationClientConfig {

    @Bean
    public AccountShopSpecsClient accountShopSpecsClient(
            NotificationProperties properties, JsonMapper jsonMapper) {
        RestClient restClient = RestClient.builder()
                .baseUrl(properties.getAccountApiBaseUrl())
                .build();
        return new AccountShopSpecsClient(restClient, jsonMapper);
    }

    @Bean
    public WhatsAppCloudApiClient whatsAppCloudApiClient(NotificationProperties properties) {
        RestClient restClient = RestClient.builder()
                .baseUrl(properties.getWhatsapp().getApiBaseUrl())
                .build();
        return new WhatsAppCloudApiClient(restClient, properties);
    }
}
