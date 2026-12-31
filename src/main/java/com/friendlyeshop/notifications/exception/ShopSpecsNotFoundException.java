package com.friendlyeshop.notifications.exception;

public class ShopSpecsNotFoundException extends RuntimeException {

    public ShopSpecsNotFoundException(String message) {
        super(message);
    }

    public ShopSpecsNotFoundException(String message, Throwable cause) {
        super(message, cause);
    }
}
