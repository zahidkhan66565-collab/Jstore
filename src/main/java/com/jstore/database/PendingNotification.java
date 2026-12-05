package com.jstore.database;

import com.jstore.model.Order;

public record PendingNotification(String type, Order order) {
}
