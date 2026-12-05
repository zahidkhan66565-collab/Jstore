package com.jstore.qr;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.config.Settings;
import com.jstore.model.Order;
import com.jstore.util.Durations;
import com.jstore.util.Ph;
import com.jstore.util.Placeholders;
import com.jstore.util.UpiUri;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Hands out the payment QR code as a locked map item that disappears after a few minutes.
 *
 * <ul>
 *   <li>DYNAMIC mode draws a UPI QR code with the exact amount and the order number.</li>
 *   <li>STATIC mode shows the first image found in plugins/JStore/qr/ (checked every minute).</li>
 * </ul>
 * Map ids are limited by a small pool that is reused, so the world never fills up with map files.
 */
public final class QrService {
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif");

    private static final class Slot {
        MapView view;
        Renderer renderer;
        boolean inUse;
    }

    private static final class Session {
        final Slot slot;
        final long expiresAt;
        boolean warned;

        Session(Slot slot, long expiresAt) {
            this.slot = slot;
            this.expiresAt = expiresAt;
        }
    }

    private final JStorePlugin plugin;
    private final NamespacedKey key;
    private final List<Slot> pool = new ArrayList<>();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private volatile BufferedImage staticImage;
    private volatile String staticName = "";
    private volatile long staticStamp;

    public QrService(JStorePlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "payment_qr");
    }

    // ------------------------------------------------------------------ static image folder

    /** Creates the folder and looks for an image now (reading happens off the main thread). */
    public void reload() {
        File folder = folder();
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().warning("Could not create the QR folder " + folder.getPath());
        }
        plugin.io(this::rescan);
    }

    private File folder() {
        return new File(plugin.getDataFolder(), plugin.configs().settings().qrFolder());
    }

    public boolean isStaticAvailable() {
        return staticImage != null;
    }

    public String staticName() {
        return staticName;
    }

    /** Detects a new, changed or removed image in the QR folder. Runs on the IO thread. */
    public void rescan() {
        File[] files = folder().listFiles((dir, name) -> {
            int dot = name.lastIndexOf('.');
            return dot > 0 && IMAGE_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
        });
        if (files == null || files.length == 0) {
            if (staticImage != null) {
                plugin.getLogger().info("[QR] no image in the QR folder any more");
            }
            staticImage = null;
            staticName = "";
            return;
        }
        Arrays.sort(files, Comparator.comparing(File::getName));
        File file = files[0];
        if (file.getName().equals(staticName) && file.lastModified() == staticStamp && staticImage != null) {
            return;
        }
        try {
            BufferedImage source = ImageIO.read(file);
            if (source == null) {
                plugin.getLogger().warning("[QR] '" + file.getName() + "' is not a readable image.");
                staticImage = null;
                return;
            }
            staticImage = QrCodes.fit(source);
            staticName = file.getName();
            staticStamp = file.lastModified();
            plugin.getLogger().info("[QR] detected the static QR image '" + file.getName() + "'");
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "[QR] could not read '" + file.getName() + "'", e);
        }
    }

    // ------------------------------------------------------------------ giving the map

    /**
     * Gives the player a QR map valid for the configured time. With an order and dynamic mode the QR contains the
     * exact amount; otherwise the static image is used. Main thread only.
     *
     * @return true if the player received the map
     */
    public boolean give(Player player, Order order) {
        Configs cfg = plugin.configs();
        Settings settings = cfg.settings();
        Messages messages = cfg.messages();
        Ph ph = order == null ? new Ph() : Placeholders.order(order, settings);

        BufferedImage image = null;
        if (settings.qrMode() == Settings.QrMode.DYNAMIC && order != null && order.price() > 0
                && UpiUri.isValidId(settings.upiId())) {
            image = QrCodes.render(UpiUri.build(settings.upiId(), settings.payeeName(), order.price(),
                    settings.currencyCode(), "Order #" + order.id()));
        }
        if (image == null && settings.qrMode() != Settings.QrMode.OFF) {
            image = staticImage;
        }
        if (image == null) {
            messages.send(player, "payment-qr-unavailable");
            return false;
        }

        endSession(player.getUniqueId(), false);
        PlayerInventory inventory = player.getInventory();
        int target = inventory.firstEmpty();
        if (target < 0) {
            messages.send(player, "qr-no-space");
            return false;
        }
        Slot slot = acquire(settings.qrPoolSize());
        if (slot == null) {
            messages.send(player, "qr-busy");
            return false;
        }
        slot.renderer.setImage(image);
        slot.inUse = true;

        ItemStack item = new ItemStack(Material.FILLED_MAP);
        ItemMeta meta = item.getItemMeta();
        if (!(meta instanceof MapMeta mapMeta)) {
            slot.inUse = false;
            return false;
        }
        mapMeta.setMapView(slot.view);
        mapMeta.setDisplayName(messages.text("qr-item-name", ph));
        mapMeta.setLore(messages.lines("qr-item-lore", ph.put("minutes",
                Durations.format(settings.qrDurationSeconds()))));
        mapMeta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(mapMeta);
        inventory.setItem(target, item);

        sessions.put(player.getUniqueId(), new Session(slot, System.currentTimeMillis()
                + settings.qrDurationSeconds() * 1000L));
        messages.send(player, "qr-given", ph);
        return true;
    }

    private Slot acquire(int poolSize) {
        for (Slot slot : pool) {
            if (!slot.inUse) {
                return slot;
            }
        }
        if (pool.size() >= poolSize) {
            return null;
        }
        List<World> worlds = Bukkit.getWorlds();
        if (worlds.isEmpty()) {
            return null;
        }
        Slot slot = new Slot();
        slot.view = Bukkit.createMap(worlds.get(0));
        for (MapRenderer existing : new ArrayList<>(slot.view.getRenderers())) {
            slot.view.removeRenderer(existing);
        }
        slot.renderer = new Renderer();
        slot.view.addRenderer(slot.renderer);
        slot.view.setTrackingPosition(false);
        pool.add(slot);
        return slot;
    }

    // ------------------------------------------------------------------ expiry

    /** Called every second from the main thread. */
    public void tick() {
        if (sessions.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        int warnMillis = plugin.configs().settings().qrWarnSeconds() * 1000;
        for (Map.Entry<UUID, Session> entry : new ArrayList<>(sessions.entrySet())) {
            UUID id = entry.getKey();
            Session session = entry.getValue();
            Player player = Bukkit.getPlayer(id);
            if (player == null) {
                endSession(id, false);
                continue;
            }
            long left = session.expiresAt - now;
            if (left <= 0) {
                endSession(id, true);
            } else if (!session.warned && left <= warnMillis) {
                session.warned = true;
                plugin.configs().messages().send(player, "qr-expiring",
                        new Ph().put("seconds", Math.max(1, left / 1000)));
            }
        }
    }

    /** Removes the QR item from the player and frees its map slot. */
    public void endSession(UUID id, boolean notify) {
        Session session = sessions.remove(id);
        Player player = Bukkit.getPlayer(id);
        if (player != null) {
            removeItems(player);
            if (notify && session != null) {
                plugin.configs().messages().send(player, "qr-expired");
            }
        }
        if (session != null) {
            session.slot.inUse = false;
        }
    }

    public boolean hasSession(UUID id) {
        return sessions.containsKey(id);
    }

    /** Removes every QR map from the player's inventory, offhand and cursor. */
    public void removeItems(Player player) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (isQr(contents[i])) {
                inventory.setItem(i, null);
            }
        }
        if (isQr(inventory.getItemInOffHand())) {
            inventory.setItemInOffHand(null);
        }
        if (isQr(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
    }

    /** Ends every session (used when the plugin stops). */
    public void shutdown() {
        for (UUID id : new ArrayList<>(sessions.keySet())) {
            endSession(id, false);
        }
    }

    public boolean isQr(ItemStack item) {
        if (item == null || item.getType() != Material.FILLED_MAP) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    // ------------------------------------------------------------------ map renderer

    private static final class Renderer extends MapRenderer {
        private volatile BufferedImage image;
        private final Set<UUID> drawnFor = new HashSet<>();

        Renderer() {
            super(false);
        }

        void setImage(BufferedImage image) {
            this.image = image;
            drawnFor.clear();
        }

        @Override
        public void render(MapView map, MapCanvas canvas, Player player) {
            BufferedImage current = image;
            if (current == null || !drawnFor.add(player.getUniqueId())) {
                return;
            }
            canvas.drawImage(0, 0, current);
        }
    }
}
