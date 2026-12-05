package com.jstore.gui;

import com.jstore.JStorePlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps JStore menus read-only. While a JStore menu is the top inventory of a player, EVERY inventory click and
 * drag of that player is cancelled (normal click, shift-click, number keys, offhand swap, double-click collect,
 * drop, creative clone, drag). Players without a JStore menu open are never touched.
 */
public final class GuiListener implements Listener {
    private static final long CLICK_COOLDOWN_MS = 120;

    private final JStorePlugin plugin;
    private final Map<UUID, Long> lastClick = new HashMap<>();

    public GuiListener(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    /** The JStore menu that is currently the player's top inventory, or null. */
    private Menu menuOf(Player player, org.bukkit.inventory.Inventory top) {
        Menu menu = plugin.menus().current(player);
        if (menu == null || menu.getInventory() != top) {
            return null;
        }
        return menu;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Menu menu = menuOf(player, event.getView().getTopInventory());
        if (menu == null) {
            return;
        }
        event.setCancelled(true);
        if (event instanceof InventoryCreativeEvent) {
            plugin.sync(player::updateInventory);
        }
        // Only plain clicks on the menu itself press buttons.
        if (event.getClickedInventory() == null || event.getClickedInventory() != menu.getInventory()) {
            return;
        }
        ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT
                && click != ClickType.SHIFT_LEFT && click != ClickType.SHIFT_RIGHT) {
            return;
        }
        long now = System.currentTimeMillis();
        Long previous = lastClick.put(player.getUniqueId(), now);
        if (previous != null && now - previous < CLICK_COOLDOWN_MS) {
            return;
        }
        menu.handleClick(event.getSlot(), click);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player
                && menuOf(player, event.getView().getTopInventory()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (menuOf(player, player.getOpenInventory().getTopInventory()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (menuOf(player, player.getOpenInventory().getTopInventory()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            plugin.menus().unregister(player, event.getInventory());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        plugin.menus().forget(id);
        lastClick.remove(id);
    }
}
