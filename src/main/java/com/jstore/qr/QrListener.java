package com.jstore.qr;

import com.jstore.JStorePlugin;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

/**
 * Locks the payment QR map: it cannot be moved, dropped, swapped to the other hand, put into chests, item frames or
 * armor stands, and it never drops on death. It disappears when it expires or the player leaves.
 */
public final class QrListener implements Listener {
    private final JStorePlugin plugin;

    public QrListener(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    private QrService qr() {
        return plugin.qr();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        boolean involves = qr().isQr(event.getCurrentItem()) || qr().isQr(event.getCursor());
        ClickType click = event.getClick();
        if (!involves && click == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0) {
            involves = qr().isQr(player.getInventory().getItem(event.getHotbarButton()));
        }
        if (!involves && click == ClickType.SWAP_OFFHAND) {
            involves = qr().isQr(player.getInventory().getItemInOffHand());
        }
        if (involves) {
            event.setCancelled(true);
            if (event instanceof InventoryCreativeEvent) {
                plugin.sync(player::updateInventory);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (qr().isQr(event.getOldCursor())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (qr().isQr(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (qr().isQr(event.getMainHandItem()) || qr().isQr(event.getOffHandItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onItemFrame(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof ItemFrame)) {
            return;
        }
        Player player = event.getPlayer();
        if (qr().isQr(player.getInventory().getItemInMainHand()) || qr().isQr(player.getInventory().getItemInOffHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (qr().isQr(event.getPlayerItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(item -> qr().isQr(item));
        qr().endSession(event.getEntity().getUniqueId(), false);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        qr().endSession(event.getPlayer().getUniqueId(), false);
        qr().removeItems(event.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        // A QR map left over from a crash has no session any more.
        if (!qr().hasSession(event.getPlayer().getUniqueId())) {
            qr().removeItems(event.getPlayer());
        }
    }
}
