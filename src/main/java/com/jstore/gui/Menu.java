package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.MenuSettings.Button;
import com.jstore.config.MenuSettings.Filler;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.config.Messages;
import com.jstore.util.Ph;
import com.jstore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Base class of every JStore menu. One instance = one open inventory. The inventory is registered with the
 * {@link MenuManager}; {@link GuiListener} cancels every click inside it and forwards allowed clicks to
 * {@link #handleClick}.
 */
public abstract class Menu implements InventoryHolder {
    protected final JStorePlugin plugin;
    protected final Player viewer;
    private Inventory inventory;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();

    protected Menu(JStorePlugin plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    /** Loads any needed data and opens the menu for the viewer. Main thread only. */
    public abstract void show();

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    protected Configs cfg() {
        return plugin.configs();
    }

    protected Messages msg() {
        return plugin.configs().messages();
    }

    protected Inventory create(Spec spec, String title) {
        inventory = Bukkit.createInventory(this, spec.size(), Text.color(title));
        actions.clear();
        Filler filler = spec.filler();
        if (filler.enabled()) {
            ItemStack pane = Items.create(filler.material(), filler.name(), List.of());
            for (int i = 0; i < spec.size(); i++) {
                inventory.setItem(i, pane);
            }
        }
        return inventory;
    }

    protected void put(int slot, ItemStack item, Consumer<ClickType> action) {
        if (slot < 0 || slot >= inventory.getSize()) {
            return;
        }
        inventory.setItem(slot, item);
        if (action != null) {
            actions.put(slot, action);
        } else {
            actions.remove(slot);
        }
    }

    protected void putButton(Spec spec, String key, Ph ph, Consumer<ClickType> action) {
        Button button = spec.button(key);
        if (button == null || !button.enabled()) {
            return;
        }
        put(button.slot(), Items.create(button.material(), ph.apply(button.name()), ph.apply(button.lore())), action);
    }

    /** Opens another menu on the next tick (safe to call from inside a click handler). */
    protected void go(Menu next) {
        plugin.sync(next::show);
    }

    protected void close() {
        plugin.sync(viewer::closeInventory);
    }

    /** Opens the built inventory for the viewer and registers it. */
    protected void open() {
        if (!viewer.isOnline() || inventory == null) {
            return;
        }
        viewer.openInventory(inventory);
        if (viewer.getOpenInventory().getTopInventory() == inventory) {
            plugin.menus().register(viewer, this);
        }
    }

    public void handleClick(int slot, ClickType type) {
        Consumer<ClickType> action = actions.get(slot);
        if (action != null) {
            action.accept(type);
        }
    }
}
