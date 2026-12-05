package com.jstore.service;

import com.jstore.JStorePlugin;
import com.jstore.model.Subscription;

/** Runs once a minute: expires old pending orders, ends temporary products and sends renewal reminders. */
public final class SweepService {
    private final JStorePlugin plugin;

    public SweepService(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Main thread only. */
    public void sweep() {
        plugin.orderService().expireOld();

        long now = System.currentTimeMillis();
        plugin.repository().claimEndedSubscriptions(now).whenComplete((list, error) -> plugin.sync(() -> {
            if (error != null || list == null) {
                return;
            }
            for (Subscription sub : list) {
                plugin.delivery().expireSubscription(sub);
            }
        }));

        int days = plugin.configs().settings().reminderDays();
        if (days > 0) {
            plugin.repository().claimReminders(now, days * 86_400_000L).whenComplete((list, error) -> plugin.sync(() -> {
                if (error != null || list == null) {
                    return;
                }
                for (Subscription sub : list) {
                    plugin.repository().find(sub.orderId()).thenAccept(order -> order.ifPresent(o ->
                            plugin.sync(() -> plugin.notifier().notify(sub.recipientUuid(), "subscription-reminder", o))));
                }
            }));
        }

        plugin.repository().countPending().whenComplete((count, error) -> {
            if (error == null && count != null) {
                plugin.setPendingCount(count);
            }
        });
    }
}
