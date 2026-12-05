package com.jstore.database;

import com.jstore.model.DeliveryStatus;
import com.jstore.model.Order;

/**
 * Result of an atomic order state change.
 *
 * @param order          the order as stored after the attempt (null only for NOT_FOUND)
 * @param beforeDelivery delivery status before a refund (null otherwise)
 * @param balanceCents   wallet balance after a wallet credit made by this change (null otherwise)
 */
public record Transition(Outcome outcome, Order order, DeliveryStatus beforeDelivery, Long balanceCents) {
    public enum Outcome { SUCCESS, NOT_FOUND, WRONG_STATE }

    public static Transition notFound() {
        return new Transition(Outcome.NOT_FOUND, null, null, null);
    }
}
