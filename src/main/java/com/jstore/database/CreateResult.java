package com.jstore.database;

import com.jstore.model.Order;

/**
 * @param detail  for COUPON_INVALID: not-found, disabled, expired, exhausted, player-limit or not-applicable
 * @param number  for COOLDOWN: seconds left; for INSUFFICIENT_FUNDS: the wallet balance in cents
 */
public record CreateResult(Outcome outcome, Order order, String detail, long number) {
    public enum Outcome {
        CREATED, PENDING_LIMIT, OUT_OF_STOCK, PLAYER_LIMIT, COOLDOWN, COUPON_INVALID, INSUFFICIENT_FUNDS
    }

    public static CreateResult of(Outcome outcome) {
        return new CreateResult(outcome, null, null, 0);
    }

    public static CreateResult of(Outcome outcome, String detail, long number) {
        return new CreateResult(outcome, null, detail, number);
    }

    public static CreateResult created(Order order) {
        return new CreateResult(Outcome.CREATED, order, null, 0);
    }
}
