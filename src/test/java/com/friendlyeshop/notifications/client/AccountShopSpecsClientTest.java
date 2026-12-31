package com.friendlyeshop.notifications.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.friendlyeshop.notifications.exception.ShopSpecsNotFoundException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

class AccountShopSpecsClientTest {

    private static final UUID ACCOUNT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void readsTheSingleShopSpecObjectForTheAccount() {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        startServer(exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getPath());
            respond(exchange, 200, "{"
                    + "\"id\":\"spec-1\","
                    + "\"shopId\":\"shop-1\","
                    + "\"whatsappPhone\":\"+573001234567\","
                    + "\"contactEmail\":\"seller@example.com\","
                    + "\"contactMethod\":\"whatsapp\"}");
        });

        ShopSpec spec = client().findByAccountId(ACCOUNT_ID);

        assertThat(method.get()).isEqualTo("GET");
        assertThat(path.get()).isEqualTo("/accounts/shop-specs/by-account/" + ACCOUNT_ID);
        assertThat(spec.id()).isEqualTo("spec-1");
        assertThat(spec.shopId()).isEqualTo("shop-1");
        assertThat(spec.whatsappPhone()).isEqualTo("+573001234567");
        assertThat(spec.contactEmail()).isEqualTo("seller@example.com");
        assertThat(spec.contactMethod()).isEqualTo("whatsapp");
    }

    @Test
    void acceptsNullableContactFields() {
        startServer(exchange -> respond(exchange, 200, "{"
                + "\"id\":\"spec-1\","
                + "\"shopId\":\"shop-1\","
                + "\"whatsappPhone\":null,"
                + "\"contactEmail\":\"seller@example.com\","
                + "\"contactMethod\":\"email\"}"));

        ShopSpec spec = client().findByAccountId(ACCOUNT_ID);

        assertThat(spec.whatsappPhone()).isNull();
        assertThat(spec.contactEmail()).isEqualTo("seller@example.com");
        assertThat(spec.contactMethod()).isEqualTo("email");
    }

    @Test
    void throwsNotFoundWhenTheAccountHasNoShopSpecs() {
        startServer(exchange -> respond(exchange, 404, "{\"error\":\"not found\"}"));

        assertThatThrownBy(() -> client().findByAccountId(ACCOUNT_ID))
                .isInstanceOf(ShopSpecsNotFoundException.class);
    }

    @Test
    void throwsTransientExceptionOnServerErrors() {
        startServer(exchange -> respond(exchange, 503, "{\"error\":\"unavailable\"}"));

        assertThatThrownBy(() -> client().findByAccountId(ACCOUNT_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("503");
    }

    @Test
    void throwsTransientExceptionOnMalformedOrNonObjectResponses() {
        startServer(exchange -> respond(exchange, 200, "[]"));
        assertThatThrownBy(() -> client().findByAccountId(ACCOUNT_ID))
                .isInstanceOf(IllegalStateException.class);
        server.stop(0);

        startServer(exchange -> respond(exchange, 200, "{not-json"));
        assertThatThrownBy(() -> client().findByAccountId(ACCOUNT_ID))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void throwsTransientExceptionWhenTheServerIsUnreachable() {
        startServer(exchange -> respond(exchange, 200, "{}"));
        int port = server.getAddress().getPort();
        server.stop(0);
        server = null;
        AccountShopSpecsClient unreachableClient = new AccountShopSpecsClient(
                RestClient.builder().baseUrl("http://127.0.0.1:" + port).build(),
                JsonMapper.builder().build());

        assertThatThrownBy(() -> unreachableClient.findByAccountId(ACCOUNT_ID))
                .isInstanceOf(IllegalStateException.class);
    }

    private AccountShopSpecsClient client() {
        return new AccountShopSpecsClient(
                RestClient.builder()
                        .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                        .build(),
                JsonMapper.builder().build());
    }

    private void startServer(com.sun.net.httpserver.HttpHandler handler) {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/accounts/shop-specs/by-account/", handler);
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
