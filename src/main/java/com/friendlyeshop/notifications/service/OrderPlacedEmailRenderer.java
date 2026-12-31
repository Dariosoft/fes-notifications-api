package com.friendlyeshop.notifications.service;

import com.friendlyeshop.notifications.client.EmailMessage;
import org.springframework.stereotype.Component;

@Component
public class OrderPlacedEmailRenderer {

    public EmailMessage render(String to, String orderNumber, String orderUrl) {
        String subject = "Nuevo pedido " + orderNumber;
        String body = "Hola:\n\n"
                + "Tienes un nuevo pedido " + orderNumber + ".\n"
                + "Puedes ver el pedido en: " + orderUrl + "\n";
        return new EmailMessage(to, subject, body);
    }
}
