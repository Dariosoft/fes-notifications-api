package com.friendlyeshop.notifications.messaging.rabbit.model.dto;

import java.math.BigDecimal;

public record CurrencyTotal(String currency, BigDecimal total) {
}
