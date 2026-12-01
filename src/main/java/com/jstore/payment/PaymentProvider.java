package com.jstore.payment;

import com.jstore.model.Order;

import java.util.List;

/**
 * A way for players to pay for an order. To add a payment gateway later, implement this interface and register it
 * in {@link PaymentRegistry}.
 *
 * <p>A provider that verifies payments automatically (a real gateway) MUST verify the gateway's webhook signature
 * itself and must keep its secret keys out of config.yml and the logs. No such provider exists in this version:
 * {@link ManualPaymentProvider} never confirms a payment, an administrator does.</p>
 */
public interface PaymentProvider {

    /** Stable id stored with each order (for example "manual"). */
    String id();

    boolean isEnabled();

    /** True only if this provider can confirm payments by itself. Manual payment never can. */
    boolean verifiesAutomatically();

    /** Coloured chat lines telling the player how to pay for the order. */
    List<String> instructions(Order order);
}
