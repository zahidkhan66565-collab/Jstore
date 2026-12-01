package com.jstore.database;

import com.jstore.model.OrderStatus;

import java.util.UUID;

/** @param player null for all players; @param status null for all statuses */
public record OrderQuery(UUID player, OrderStatus status, int limit, int offset) {
}
