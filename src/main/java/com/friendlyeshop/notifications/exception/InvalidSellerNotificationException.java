package com.friendlyeshop.notifications.exception;

public class InvalidSellerNotificationException extends RuntimeException {

    public InvalidSellerNotificationException(String message) {
        super(message);
    }

    public InvalidSellerNotificationException(String message, Throwable cause) {
        super(message, cause);
    }
}
