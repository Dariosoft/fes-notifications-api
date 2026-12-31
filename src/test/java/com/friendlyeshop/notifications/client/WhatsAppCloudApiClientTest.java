package com.friendlyeshop.notifications.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.friendlyeshop.notifications.config.NotificationProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class WhatsAppCloudApiClientTest {

    private static final String PHONE_NUMBER_ID = "1234567890";

    private static final String ACCESS_TOKEN = "secret-whatsapp-token";

    private static final String TEMPLATE_NAME = "order_placed";

    private static final String TEMPLATE_LANGUAGE = "es";

    private static final String RECIPIENT_PHONE = "+573001234567";

    private static final String ORDER_NUMBER = "#123456";

    private static final String ORDER_URL = "https://shop.example.com/pedidos/order-1";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void postsTheApprovedTemplateWithOrderNumberAndUrl() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        startServer(exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, "{\"messages\":[{\"id\":\"wamid.1\"}]}");
        });

        client().sendTemplate(
                RECIPIENT_PHONE, TEMPLATE_NAME, TEMPLATE_LANGUAGE, ORDER_NUMBER, ORDER_URL);

        assertThat(method.get()).isEqualTo("POST");
        assertThat(path.get()).isEqualTo("/v21.0/" + PHONE_NUMBER_ID + "/messages");
        assertThat(authorization.get()).isEqualTo("Bearer " + ACCESS_TOKEN);
        assertThat(contentType.get()).startsWith("application/json");
        JsonNode body = jsonMapper.readTree(requestBody.get());
        assertThat(body.get("messaging_product").asString()).isEqualTo("whatsapp");
        assertThat(body.get("to").asString()).isEqualTo(RECIPIENT_PHONE);
        assertThat(body.get("type").asString()).isEqualTo("template");
        JsonNode template = body.get("template");
        assertThat(template.get("name").asString()).isEqualTo(TEMPLATE_NAME);
        assertThat(template.get("language").get("code").asString()).isEqualTo(TEMPLATE_LANGUAGE);
        JsonNode bodyComponent = template.get("components").get(0);
        assertThat(bodyComponent.get("type").asString()).isEqualTo("body");
        JsonNode parameters = bodyComponent.get("parameters");
        assertThat(parameters.size()).isEqualTo(2);
        assertThat(parameters.get(0).get("type").asString()).isEqualTo("text");
        assertThat(parameters.get(0).get("text").asString()).isEqualTo(ORDER_NUMBER);
        assertThat(parameters.get(1).get("type").asString()).isEqualTo("text");
        assertThat(parameters.get(1).get("text").asString()).isEqualTo(ORDER_URL);
    }

    @Test
    void acceptsAnySuccessfulStatusResponse() throws IOException {
        startServer(exchange -> respond(exchange, 202, "{}"));

        client().sendTemplate(
                RECIPIENT_PHONE, TEMPLATE_NAME, TEMPLATE_LANGUAGE, ORDER_NUMBER, ORDER_URL);

        assertThat(server.getAddress().getPort()).isPositive();
    }

    @Test
    void throwsTransientExceptionOnClientAndServerErrorsWithoutExposingTheToken() {
        startServer(exchange -> respond(exchange, 400, "{\"error\":\"bad request\"}"));
        assertRejectedWithoutToken();
        server.stop(0);

        startServer(exchange -> respond(exchange, 500, "{\"error\":\"server error\"}"));
        assertRejectedWithoutToken();
    }

    @Test
    void throwsTransientExceptionWhenTheApiIsUnreachable() {
        startServer(exchange -> respond(exchange, 200, "{}"));
        int port = server.getAddress().getPort();
        server.stop(0);
        server = null;
        NotificationProperties properties = properties("http://127.0.0.1:" + port + "/v21.0");
        WhatsAppCloudApiClient unreachableClient = new WhatsAppCloudApiClient(
                RestClient.builder()
                        .baseUrl(properties.getWhatsapp().getApiBaseUrl())
                        .build(),
                properties);

        assertThatThrownBy(() -> unreachableClient.sendTemplate(
                RECIPIENT_PHONE, TEMPLATE_NAME, TEMPLATE_LANGUAGE, ORDER_NUMBER, ORDER_URL))
                .isInstanceOf(IllegalStateException.class);
    }

    private void assertRejectedWithoutToken() {
        assertThatThrownBy(() -> client().sendTemplate(
                RECIPIENT_PHONE, TEMPLATE_NAME, TEMPLATE_LANGUAGE, ORDER_NUMBER, ORDER_URL))
                .isInstanceOf(IllegalStateException.class)
                .satisfies(exception -> assertThat(allMessages(exception))
                        .doesNotContain(ACCESS_TOKEN));
    }

    private WhatsAppCloudApiClient client() {
        NotificationProperties properties =
                properties("http://127.0.0.1:" + server.getAddress().getPort() + "/v21.0");
        return new WhatsAppCloudApiClient(
                RestClient.builder()
                        .baseUrl(properties.getWhatsapp().getApiBaseUrl())
                        .build(),
                properties);
    }

    private static NotificationProperties properties(String apiBaseUrl) {
        NotificationProperties properties = new NotificationProperties();
        properties.getWhatsapp().setApiBaseUrl(apiBaseUrl);
        properties.getWhatsapp().setPhoneNumberId(PHONE_NUMBER_ID);
        properties.getWhatsapp().setAccessToken(ACCESS_TOKEN);
        properties.getWhatsapp().setTemplateName(TEMPLATE_NAME);
        properties.getWhatsapp().setTemplateLanguage(TEMPLATE_LANGUAGE);
        return properties;
    }

    private static String allMessages(Throwable throwable) {
        StringBuilder messages = new StringBuilder();
        Throwable current = throwable;
        while (current != null) {
            if (current.getMessage() != null) {
                messages.append(current.getMessage()).append('\n');
            }
            current = current.getCause();
        }
        return messages.toString();
    }

    private void startServer(com.sun.net.httpserver.HttpHandler handler) {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v21.0/", handler);
            server.start();
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to start test HTTP server", exception);
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        } finally {
            exchange.close();
        }
    }
}
