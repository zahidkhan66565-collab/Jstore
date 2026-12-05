package com.jstore.listener;

import com.jstore.JStorePlugin;
import com.jstore.database.PendingNotification;
import com.jstore.util.Ph;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.UUID;

/** On join: loads the wallet, shows missed notifications, delivers orders that waited for the player, tells staff. */
public final class JoinListener implements Listener {
    private final JStorePlugin plugin;

    public JoinListener(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        plugin.walletService().refresh(id);

        plugin.repository().takeNotifications(id).whenComplete((list, error) -> plugin.sync(() -> {
            if (error != null || list == null || !player.isOnline()) {
                return;
            }
            List<PendingNotification> notifications = list;
            for (PendingNotification notification : notifications) {
                plugin.notifier().show(player, notification.type(), notification.order());
            }
        }));

        // Give the player a moment to finish joining before commands run on them.
        plugin.syncLater(() -> {
            if (player.isOnline()) {
                plugin.orderService().deliverWaiting(player);
            }
        }, 40L);

        if (plugin.configs().settings().notifyPendingOnJoin() && player.hasPermission("jstore.approve")) {
            plugin.repository().countPending().whenComplete((count, error) -> plugin.sync(() -> {
                if (error != null || count == null || count <= 0 || !player.isOnline()) {
                    return;
                }
                plugin.configs().messages().send(player, "admin-pending-join", new Ph().put("count", count));
            }));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        plugin.walletService().forget(id);
        plugin.couponService().clear(id);
    }
}
