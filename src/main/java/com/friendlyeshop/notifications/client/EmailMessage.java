package com.friendlyeshop.notifications.client;

public record EmailMessage(String to, String subject, String body) {
}
