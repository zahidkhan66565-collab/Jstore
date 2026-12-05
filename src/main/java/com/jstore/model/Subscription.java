package com.jstore.model;

import java.util.UUID;

/** A temporary product (for example a 30 day rank) that JStore removes automatically when it ends. */
public record Subscription(
        int id,
        int orderId,
        UUID recipientUuid,
        String recipientName,
        String categoryId,
        String productId,
        String productName,
        long expiresAt,
        String status,
        boolean reminded,
        long createdAt) {
}
