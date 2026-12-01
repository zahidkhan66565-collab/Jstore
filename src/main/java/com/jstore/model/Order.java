package com.jstore.model;

import java.util.UUID;

/**
 * One purchase order. {@code processedAt} is the time the order was approved or rejected.
 */
public record Order(
        int id,
        UUID playerUuid,
        String playerName,
        String productId,
        String categoryId,
        String productName,
        double price,
        long createdAt,
        OrderStatus status,
        String paymentMethod,
        String paymentReference,
        Long processedAt,
        String adminName,
        DeliveryStatus deliveryStatus,
        int commandsDone,
        String deliveryError,
        Long deliveredAt) {
}
