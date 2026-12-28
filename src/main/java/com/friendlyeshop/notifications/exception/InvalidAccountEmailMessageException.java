package com.friendlyeshop.notifications.exception;

public class InvalidAccountEmailMessageException extends RuntimeException {

    public InvalidAccountEmailMessageException(String message) {
        super(message);
    }

    public InvalidAccountEmailMessageException(String message, Throwable cause) {
        super(message, cause);
    }
}
