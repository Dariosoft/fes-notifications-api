package com.friendlyeshop.notifications.messaging.rabbit.model.dto;

import com.friendlyeshop.notifications.model.enums.AccountEmailTemplate;

public record AccountEmailMessage(
        String messageId,
        AccountEmailTemplate template,
        String to,
        AccountEmailVariables variables) {
}
