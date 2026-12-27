package com.friendlyeshop.notifications.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.friendlyeshop.notifications.client.EmailMessage;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.AccountEmailMessage;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.AccountEmailVariables;
import com.friendlyeshop.notifications.model.enums.AccountEmailTemplate;
import org.junit.jupiter.api.Test;

class AccountEmailTemplateRendererTest {

    private final AccountEmailTemplateRenderer renderer = new AccountEmailTemplateRenderer();

    @Test
    void rendersTheAccountVerificationEmailInSpanish() {
        AccountEmailMessage message = message(
                AccountEmailTemplate.ACCOUNT_VERIFICATION,
                "https://shop.example.com/verify?token=abc",
                30,
                "Ada Lovelace");

        EmailMessage email = renderer.render(message);

        assertThat(email.to()).isEqualTo("ada@example.com");
        assertThat(email.subject()).isEqualTo("Verifica tu cuenta");
        assertThat(email.body())
                .contains("Hola Ada Lovelace:")
                .contains("Para verificar tu cuenta")
                .contains("https://shop.example.com/verify?token=abc")
                .contains("30 minutos")
                .contains("Si no solicitaste este correo, puedes ignorarlo.");
        assertThat(email.subject() + email.body())
                .doesNotContainIgnoringCase("tienda")
                .doesNotContainIgnoringCase("vendedor");
    }

    @Test
    void rendersThePasswordResetEmailInSpanish() {
        AccountEmailMessage message = message(
                AccountEmailTemplate.PASSWORD_RESET,
                "https://panel.example.com/reset?token=xyz",
                15,
                "Grace Hopper");

        EmailMessage email = renderer.render(message);

        assertThat(email.to()).isEqualTo("ada@example.com");
        assertThat(email.subject()).isEqualTo("Restablece tu contraseña");
        assertThat(email.body())
                .contains("Hola Grace Hopper:")
                .contains("Para restablecer tu contraseña")
                .contains("https://panel.example.com/reset?token=xyz")
                .contains("15 minutos")
                .contains("Si no solicitaste este correo, puedes ignorarlo.");
        assertThat(email.subject() + email.body())
                .doesNotContainIgnoringCase("tienda")
                .doesNotContainIgnoringCase("vendedor");
    }

    private static AccountEmailMessage message(
            AccountEmailTemplate template,
            String actionUrl,
            int expiresInMinutes,
            String recipientName) {
        return new AccountEmailMessage(
                "message-1",
                template,
                "ada@example.com",
                new AccountEmailVariables(actionUrl, expiresInMinutes, recipientName));
    }
}
