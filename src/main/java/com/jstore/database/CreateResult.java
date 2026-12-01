package com.jstore.database;

import com.jstore.model.Order;

/** @param order the created order, or null when the player already has too many pending orders */
public record CreateResult(Order order, boolean limitReached) {
}
