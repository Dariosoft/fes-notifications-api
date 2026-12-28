package com.friendlyeshop.notifications.messaging.rabbit.model.dto;

public record AccountEmailVariables(
        String actionUrl,
        int expiresInMinutes,
        String recipientName) {
}
