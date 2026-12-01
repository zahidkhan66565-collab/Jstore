package com.jstore.listener;

import com.jstore.JStorePlugin;
import com.jstore.util.Ph;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Tells staff how many orders are waiting when they join. */
public final class JoinListener implements Listener {
    private final JStorePlugin plugin;

    public JoinListener(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!plugin.configs().settings().notifyPendingOnJoin() || !player.hasPermission("jstore.approve")) {
            return;
        }
        plugin.repository().countPending().whenComplete((count, error) -> plugin.sync(() -> {
            if (error != null || count == null || count <= 0 || !player.isOnline()) {
                return;
            }
            plugin.configs().messages().send(player, "admin-pending-join", new Ph().put("count", count));
        }));
    }
}
