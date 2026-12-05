package com.jstore.model;

import java.util.UUID;

/**
 * One order. {@code price} is the final amount charged; {@code processedAt} is when it was approved, rejected,
 * cancelled or expired. The recipient is the buyer unless the order is a gift.
 */
public record Order(
        int id,
        UUID playerUuid,
        String playerName,
        UUID recipientUuid,
        String recipientName,
        OrderKind kind,
        String productId,
        String categoryId,
        String productName,
        double price,
        double originalPrice,
        double discount,
        String couponCode,
        long createdAt,
        OrderStatus status,
        String paymentMethod,
        String paymentReference,
        Long processedAt,
        String adminName,
        String rejectReason,
        DeliveryStatus deliveryStatus,
        int commandsDone,
        String deliveryError,
        Long deliveredAt,
        Long refundedAt) {

    public boolean isGift() {
        return !recipientUuid.equals(playerUuid);
    }

    public boolean paidWithWallet() {
        return "wallet".equals(paymentMethod);
    }
}
