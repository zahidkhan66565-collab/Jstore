package com.jstore.service;

import com.jstore.JStorePlugin;
import com.jstore.util.Pricing;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps the wallet balance of online players in memory so menus and placeholders never wait for the database. */
public final class WalletService {
    private final JStorePlugin plugin;
    private final Map<UUID, Long> cache = new ConcurrentHashMap<>();

    public WalletService(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    /** @return the cached balance in cents, or null if not loaded yet */
    public Long cached(UUID player) {
        return cache.get(player);
    }

    public void refresh(UUID player) {
        plugin.wallets().balance(player).whenComplete((cents, error) -> {
            if (error == null && cents != null) {
                cache.put(player, cents);
            }
        });
    }

    public void forget(UUID player) {
        cache.remove(player);
    }

    public String format(long cents) {
        return plugin.configs().settings().money(Pricing.fromCents(cents));
    }
}
