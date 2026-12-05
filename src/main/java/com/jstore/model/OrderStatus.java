package com.jstore.model;

public enum OrderStatus {
    /** Waiting for an administrator. Nothing has been delivered. */
    PENDING,
    /** Approved. See {@link DeliveryStatus} for the delivery state. */
    APPROVED,
    REJECTED,
    /** Approved, but delivery failed or was interrupted. An administrator can retry it. */
    FAILED,
    /** Not approved within the configured time. */
    EXPIRED,
    /** Cancelled by the buyer while pending. */
    CANCELLED,
    /** Delivered, then refunded by an administrator. */
    REFUNDED
}
