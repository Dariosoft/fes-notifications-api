package com.friendlyeshop.notifications.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;

@Entity
@Table(name = "account_email_deliveries")
@Getter
public class AccountEmailDelivery {

    @Id
    @Column(name = "message_id", nullable = false, length = 100)
    private String messageId;

    @Column(name = "template", nullable = false, length = 30)
    private String template;

    @Column(name = "recipient", nullable = false, length = 320)
    private String recipient;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AccountEmailDelivery() {
    }

    public static AccountEmailDelivery of(
            String messageId, String template, String recipient, String status) {
        AccountEmailDelivery delivery = new AccountEmailDelivery();
        delivery.messageId = messageId;
        delivery.template = template;
        delivery.recipient = recipient;
        delivery.status = status;
        delivery.createdAt = Instant.now();
        return delivery;
    }
}
