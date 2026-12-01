package com.jstore.database;

import java.util.UUID;

public record NewOrder(
        UUID playerUuid,
        String playerName,
        String productId,
        String categoryId,
        String productName,
        double price,
        long createdAt,
        String paymentMethod) {
}
