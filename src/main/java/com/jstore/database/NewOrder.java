package com.jstore.database;

import com.jstore.model.OrderKind;

import java.util.UUID;

/**
 * Everything the database needs to create an order. {@code basePrice} always comes from the server's own
 * configuration (sale price already applied), never from the player. The coupon is validated and applied by the
 * database inside the same transaction.
 */
public record NewOrder(
        UUID buyerUuid,
        String buyerName,
        UUID recipientUuid,
        String recipientName,
        OrderKind kind,
        String productId,
        String categoryId,
        String productName,
        double basePrice,
        long createdAt,
        String paymentMethod,
        String couponCode,
        int stock,
        int limitPerPlayer,
        long cooldownSeconds,
        int maxPending) {
}
