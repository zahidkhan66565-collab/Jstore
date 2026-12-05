package com.jstore.service;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.model.Order;
import com.jstore.util.Placeholders;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.logging.Level;

/**
 * Tells a player about something that happened to an order. Online players see it immediately, offline players
 * see it the next time they join. The message key is {@code notify-<type>} in messages.yml.
 */
public final class Notifier {
    private final JStorePlugin plugin;

    public Notifier(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Main thread only. */
    public void notify(UUID player, String type, Order order) {
        Player online = Bukkit.getPlayer(player);
        if (online != null) {
            show(online, type, order);
            return;
        }
        plugin.repository().addNotification(player, type, order.id()).whenComplete((ignored, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.WARNING, "Could not store a notification for an offline player", error);
            }
        });
    }

    public void show(Player player, String type, Order order) {
        Configs cfg = plugin.configs();
        cfg.messages().send(player, "notify-" + type, Placeholders.order(order, cfg.settings()));
    }
}
