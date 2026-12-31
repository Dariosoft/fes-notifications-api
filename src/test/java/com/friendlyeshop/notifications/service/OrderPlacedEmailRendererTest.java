package com.friendlyeshop.notifications.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.friendlyeshop.notifications.client.EmailMessage;
import org.junit.jupiter.api.Test;

class OrderPlacedEmailRendererTest {

    private final OrderPlacedEmailRenderer renderer = new OrderPlacedEmailRenderer();

    @Test
    void rendersTheNewOrderEmailWithOrderNumberAndUrl() {
        EmailMessage email = renderer.render(
                "seller@example.com", "#123456", "https://shop.example.com/pedidos/order-1");

        assertThat(email.to()).isEqualTo("seller@example.com");
        assertThat(email.subject()).isEqualTo("Nuevo pedido #123456");
        assertThat(email.body())
                .contains("#123456")
                .contains("https://shop.example.com/pedidos/order-1");
    }
}
