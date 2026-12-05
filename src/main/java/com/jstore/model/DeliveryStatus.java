package com.jstore.model;

public enum DeliveryStatus {
    NOT_STARTED,
    /** Approved, waiting for the receiving player to join the server. */
    WAITING,
    IN_PROGRESS,
    DELIVERED,
    FAILED
}
