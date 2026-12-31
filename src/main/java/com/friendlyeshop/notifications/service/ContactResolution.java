package com.friendlyeshop.notifications.service;

import com.friendlyeshop.notifications.model.enums.DeliveryChannel;

public record ContactResolution(boolean available, DeliveryChannel channel, String recipient) {

    public static ContactResolution resolved(DeliveryChannel channel, String recipient) {
        return new ContactResolution(true, channel, recipient);
    }

    public static ContactResolution unavailable(DeliveryChannel channel) {
        return new ContactResolution(false, channel, null);
    }
}
