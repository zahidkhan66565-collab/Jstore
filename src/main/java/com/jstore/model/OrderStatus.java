package com.jstore.model;

public enum OrderStatus {
    /** Waiting for an administrator. Nothing has been delivered. */
    PENDING,
    /** Approved by an administrator. See {@link DeliveryStatus} for the delivery state. */
    APPROVED,
    REJECTED,
    /** Approved, but delivery failed or was interrupted. An administrator can retry it. */
    FAILED
}
