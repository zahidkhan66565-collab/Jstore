package com.jstore.database;

import com.jstore.model.Order;

/**
 * Result of an atomic order state change.
 *
 * @param order the order as stored after the attempt (null only for NOT_FOUND)
 */
public record Transition(Outcome outcome, Order order) {
    public enum Outcome { SUCCESS, NOT_FOUND, WRONG_STATE }
}
