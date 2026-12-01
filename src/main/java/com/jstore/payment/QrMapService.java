package com.jstore.payment;

import com.jstore.JStorePlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Shows the configured static QR image as an in-game map item (works for Java and Bedrock/Geyser players).
 * The image is read and scaled off the main thread. Map objects are created lazily on the main thread.
 */
public final class QrMapService {
    private static final int SIZE = 128;

    private final JStorePlugin plugin;
    private volatile BufferedImage image;
    private MapView view;
    private QrRenderer renderer;

    public QrMapService(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isAvailable() {
        return image != null;
    }

    /** (Re)loads the image named in config.yml. Call from the main thread. */
    public void reload() {
        String name = plugin.configs().settings().qrImage();
        image = null;
        if (renderer != null) {
            renderer.setImage(null);
        }
        if (name.isBlank()) {
            return;
        }
        Path base = plugin.getDataFolder().toPath().toAbsolutePath().normalize();
        Path path = base.resolve(name).normalize();
        if (!path.startsWith(base)) {
            plugin.getLogger().warning("payment.manual.qr-image must stay inside plugins/JStore/; QR code disabled.");
            return;
        }
        File file = path.toFile();
        if (!file.isFile()) {
            plugin.getLogger().warning("QR image '" + name + "' was not found in plugins/JStore/; QR code disabled.");
            return;
        }
        plugin.io(() -> {
            try {
                BufferedImage source = ImageIO.read(file);
                if (source == null) {
                    plugin.getLogger().warning("QR image '" + name + "' is not a supported image (use png/jpg/gif).");
                    return;
                }
                BufferedImage scaled = scale(source);
                plugin.sync(() -> {
                    image = scaled;
                    if (renderer != null) {
                        renderer.setImage(scaled);
                    }
                });
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Could not load the QR image '" + name + "'", e);
            }
        });
    }

    private static BufferedImage scale(BufferedImage source) {
        BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, SIZE, SIZE);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            double factor = Math.min((double) SIZE / source.getWidth(), (double) SIZE / source.getHeight());
            int w = Math.max(1, (int) Math.round(source.getWidth() * factor));
            int h = Math.max(1, (int) Math.round(source.getHeight() * factor));
            g.drawImage(source, (SIZE - w) / 2, (SIZE - h) / 2, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** Creates a map item showing the QR code, or null if no image is loaded. Main thread only. */
    public ItemStack createItem(Player player) {
        BufferedImage current = image;
        if (current == null) {
            return null;
        }
        if (view == null) {
            List<World> worlds = Bukkit.getWorlds();
            if (worlds.isEmpty()) {
                return null;
            }
            view = Bukkit.createMap(worlds.get(0));
            for (MapRenderer existing : new ArrayList<>(view.getRenderers())) {
                view.removeRenderer(existing);
            }
            renderer = new QrRenderer(current);
            view.addRenderer(renderer);
            view.setTrackingPosition(false);
        }
        ItemStack item = new ItemStack(Material.FILLED_MAP);
        MapMeta meta = (MapMeta) item.getItemMeta();
        if (meta == null) {
            return null;
        }
        meta.setMapView(view);
        meta.setDisplayName(plugin.configs().messages().text("payment-qr-item-name", null));
        item.setItemMeta(meta);
        return item;
    }

    private static final class QrRenderer extends MapRenderer {
        private volatile BufferedImage image;
        private final Set<UUID> drawnFor = new HashSet<>();

        QrRenderer(BufferedImage image) {
            super(false);
            this.image = image;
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
