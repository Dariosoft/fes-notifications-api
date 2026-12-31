package com.friendlyeshop.notifications.client;

public record ShopSpec(
        String id,
        String shopId,
        String whatsappPhone,
        String contactEmail,
        String contactMethod) {
}
