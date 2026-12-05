package com.jstore.model;

public record LedgerEntry(long deltaCents, long balanceAfterCents, String reason, Integer orderId, String actor,
                          long createdAt) {
}
