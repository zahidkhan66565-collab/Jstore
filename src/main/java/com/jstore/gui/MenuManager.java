package com.jstore.gui;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Tracks which JStore menu each player currently has open. */
public final class MenuManager {
    private final Map<UUID, Menu> open = new ConcurrentHashMap<>();

    public void register(Player player, Menu menu) {
        open.put(player.getUniqueId(), menu);
    }

    public Menu current(Player player) {
        return open.get(player.getUniqueId());
    }

    /** Forgets the menu only if {@code inventory} is the one that was registered (a newer menu stays). */
    public void unregister(Player player, Inventory inventory) {
        open.computeIfPresent(player.getUniqueId(), (id, menu) -> menu.getInventory() == inventory ? null : menu);
    }

    public void forget(UUID playerId) {
        open.remove(playerId);
    }

    public void closeAll() {
        for (UUID id : new ArrayList<>(open.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                player.closeInventory();
            }
        }
        open.clear();
    }
}
