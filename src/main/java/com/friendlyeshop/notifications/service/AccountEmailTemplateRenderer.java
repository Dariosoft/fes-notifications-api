package com.friendlyeshop.notifications.service;

import com.friendlyeshop.notifications.client.EmailMessage;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.AccountEmailMessage;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.AccountEmailVariables;
import com.friendlyeshop.notifications.model.enums.AccountEmailTemplate;
import org.springframework.stereotype.Component;

@Component
public class AccountEmailTemplateRenderer {

    public EmailMessage render(AccountEmailMessage message) {
        AccountEmailVariables variables = message.variables();
        String subject = subjectFor(message.template());
        String body = "Hola " + variables.recipientName() + ":\n\n"
                + openingFor(message.template()) + "\n"
                + variables.actionUrl() + "\n\n"
                + "Este enlace estará vigente durante " + variables.expiresInMinutes() + " minutos.\n\n"
                + "Si no solicitaste este correo, puedes ignorarlo.\n";
        return new EmailMessage(message.to(), subject, body);
    }

    private String subjectFor(AccountEmailTemplate template) {
        return switch (template) {
            case ACCOUNT_VERIFICATION -> "Verifica tu cuenta";
            case PASSWORD_RESET -> "Restablece tu contraseña";
        };
    }

    private String openingFor(AccountEmailTemplate template) {
        return switch (template) {
            case ACCOUNT_VERIFICATION -> "Para verificar tu cuenta, abre el siguiente enlace:";
            case PASSWORD_RESET -> "Para restablecer tu contraseña, abre el siguiente enlace:";
        };
    }
}
