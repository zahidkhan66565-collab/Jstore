package com.jstore.database;

import com.jstore.model.OrderStatus;

import java.util.UUID;

/**
 * @param player     null for everybody; otherwise orders where this player is the buyer or the recipient
 * @param playerName null, or a buyer/recipient name (case-insensitive)
 * @param status     null for all statuses
 */
public record OrderQuery(UUID player, String playerName, OrderStatus status, int limit, int offset) {
    public OrderQuery(UUID player, OrderStatus status, int limit, int offset) {
        this(player, null, status, limit, offset);
    }
}
