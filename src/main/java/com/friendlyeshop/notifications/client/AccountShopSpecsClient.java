package com.friendlyeshop.notifications.client;

import com.friendlyeshop.notifications.exception.ShopSpecsNotFoundException;
import java.util.UUID;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public class AccountShopSpecsClient {

    private static final String SHOP_SPECS_PATH = "/accounts/shop-specs/by-account/{accountId}";

    private final RestClient restClient;

    private final JsonMapper jsonMapper;

    public AccountShopSpecsClient(RestClient restClient, JsonMapper jsonMapper) {
        this.restClient = restClient;
        this.jsonMapper = jsonMapper;
    }

    public ShopSpec findByAccountId(UUID accountId) {
        return parse(fetchBody(accountId));
    }

    private String fetchBody(UUID accountId) {
        try {
            return restClient.get()
                    .uri(SHOP_SPECS_PATH, accountId)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404) {
                throw new ShopSpecsNotFoundException(
                        "Shop specs not found for account " + accountId, exception);
            }
            throw new IllegalStateException(
                    "Account shop specs request failed with status "
                            + exception.getStatusCode().value(),
                    exception);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Account shop specs request failed", exception);
        }
    }

    private ShopSpec parse(String body) {
        if (body == null || body.isBlank()) {
            throw new IllegalStateException("Account shop specs response is empty");
        }
        JsonNode root;
        try {
            root = jsonMapper.readTree(body);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Malformed account shop specs response", exception);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("Account shop specs response is not a JSON object");
        }
        return new ShopSpec(
                optionalText(root, "id"),
                optionalText(root, "shopId"),
                optionalText(root, "whatsappPhone"),
                optionalText(root, "contactEmail"),
                optionalText(root, "contactMethod"));
    }

    private String optionalText(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw new IllegalStateException("Account shop specs field " + field + " is not text");
        }
        return value.asString();
    }
}
