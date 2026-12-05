package com.jstore.gui;

import com.jstore.config.MenuSettings.Button;
import com.jstore.config.Settings;
import com.jstore.model.Category;
import com.jstore.model.Product;
import com.jstore.util.Ph;
import com.jstore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class Items {
    private Items() {
    }

    public static ItemStack create(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material == null ? Material.STONE : material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(Text.color(name));
            meta.setLore(Text.color(lore));
            meta.addItemFlags(ItemFlag.values());
            item.setItemMeta(meta);
        }
        return item;
    }

    /**
     * Builds an item from a menus.yml template. A lore line that is exactly {key} is replaced by all lines of
     * {@code multiline.get(key)}.
     */
    public static ItemStack fromTemplate(Button template, Material override, Ph ph, Map<String, List<String>> multiline) {
        Material material = override != null ? override
                : (template != null && template.material() != null ? template.material() : Material.STONE);
        String name = template == null ? "{name}" : template.name();
        List<String> lore = new ArrayList<>();
        if (template != null) {
            for (String line : template.lore()) {
                String trimmed = line.trim();
                boolean expanded = false;
                if (trimmed.length() > 2 && trimmed.startsWith("{") && trimmed.endsWith("}")) {
                    List<String> lines = multiline.get(trimmed.substring(1, trimmed.length() - 1));
                    if (lines != null) {
                        for (String extra : lines) {
                            lore.add(ph.apply(extra));
                        }
                        expanded = true;
                    }
                }
                if (!expanded) {
                    lore.add(ph.apply(line));
                }
            }
        }
        return create(material, ph.apply(name), lore);
    }

    public static ItemStack category(Button template, Category category, int productCount) {
        Ph ph = new Ph().put("name", category.name()).put("id", category.id()).put("count", productCount);
        return fromTemplate(template, category.material(), ph, Map.of("description", category.description()));
    }

    /** Placeholders describing a product: name, id, category, price (what is charged), old_price, commands. */
    public static Ph productPh(Product product, Settings settings) {
        return new Ph()
                .put("name", product.name())
                .put("id", product.id())
                .put("category", product.categoryId())
                .put("price", settings.money(product.effectivePrice()))
                .put("old_price", product.onSale() ? settings.money(product.price()) : "")
                .put("regular_price", settings.money(product.price()))
                .put("commands", product.deliveryCommands().size());
    }

    public static ItemStack product(Button template, Product product, Settings settings, Ph extra) {
        Ph ph = productPh(product, settings);
        if (extra != null) {
            ph.putAll(extra);
        }
        return fromTemplate(template, product.material(), ph, Map.of("description", product.description()));
    }

    public static ItemStack product(Button template, Product product, Settings settings) {
        return product(template, product, settings, null);
    }

    /** A player head with the given owner's skin. */
    public static ItemStack head(Player owner, String name, List<String> lore) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof SkullMeta skull) {
            skull.setOwningPlayer(owner);
            skull.setDisplayName(Text.color(name));
            skull.setLore(Text.color(lore));
            skull.addItemFlags(ItemFlag.values());
            item.setItemMeta(skull);
        }
        return item;
    }
}
