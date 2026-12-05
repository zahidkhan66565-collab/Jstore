package com.jstore.config;

import com.jstore.util.Materials;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Immutable snapshot of menus.yml. */
public final class MenuSettings {

    /** A button (has a slot) or an item template (slot = -1). */
    public record Button(int slot, Material material, String name, List<String> lore, boolean enabled) {
    }

    public record Filler(boolean enabled, Material material, String name) {
    }

    public record Spec(
            String key,
            String title,
            int rows,
            Filler filler,
            List<Integer> contentSlots,
            Map<String, Button> buttons,
            Map<String, Button> items) {

        public int size() {
            return rows * 9;
        }

        public Button button(String name) {
            return buttons.get(name);
        }

        public Button item(String name) {
            return items.get(name);
        }

        /** Slots used by enabled buttons. */
        public Set<Integer> reservedSlots() {
            Set<Integer> reserved = new HashSet<>();
            for (Button button : buttons.values()) {
                if (button.enabled()) {
                    reserved.add(button.slot());
                }
            }
            return reserved;
        }

        /** Content slots that are not covered by a button. */
        public List<Integer> freeSlots() {
            Set<Integer> reserved = reservedSlots();
            return contentSlots.stream().filter(slot -> !reserved.contains(slot)).toList();
        }
    }

    public static final List<String> MENU_KEYS = List.of(
            "main", "category", "confirm", "gift", "orders", "admin", "admin-orders", "admin-products", "admin-coupons",
            "stats");

    private final Map<String, Spec> specs;

    private MenuSettings(Map<String, Spec> specs) {
        this.specs = specs;
    }

    public Spec get(String key) {
        Spec spec = specs.get(key);
        if (spec == null) {
            throw new IllegalStateException("Unknown menu '" + key + "'");
        }
        return spec;
    }

    public static MenuSettings parse(FileConfiguration yaml, List<String> warnings) {
        Map<String, Spec> out = new HashMap<>();
        for (String key : MENU_KEYS) {
            out.put(key, parseSpec(yaml, key, warnings));
        }
        return new MenuSettings(out);
    }

    private static Spec parseSpec(FileConfiguration yaml, String key, List<String> warnings) {
        String where = "menus.yml '" + key + "'";
        ConfigurationSection section = yaml.getConfigurationSection(key);
        if (section == null) {
            warnings.add(where + ": section missing, using an empty fallback menu.");
            return new Spec(key, "&8JStore", 3, new Filler(false, Material.GRAY_STAINED_GLASS_PANE, " "),
                    List.of(), Map.of(), Map.of());
        }

        int rows = integer(section, "rows", 3);
        if (rows < 1 || rows > 6) {
            warnings.add(where + ": 'rows' must be between 1 and 6 (was " + rows + ").");
            rows = Math.max(1, Math.min(6, rows));
        }
        int size = rows * 9;

        String title = str(section, "title", "&8JStore");

        ConfigurationSection fillerSection = section.getConfigurationSection("filler");
        Filler filler = new Filler(false, Material.GRAY_STAINED_GLASS_PANE, " ");
        if (fillerSection != null) {
            filler = new Filler(
                    bool(fillerSection, "enabled", true),
                    Materials.parse(fillerSection.getString("material"), Material.GRAY_STAINED_GLASS_PANE,
                            where + " filler", warnings),
                    str(fillerSection, "name", " "));
        }

        Map<String, Button> buttons = parseButtons(section.getConfigurationSection("buttons"), size, true,
                where + " buttons", warnings);
        Map<String, Button> items = parseButtons(section.getConfigurationSection("items"), size, false,
                where + " items", warnings);

        List<Integer> content = new ArrayList<>();
        if (section.contains("content-slots")) {
            for (int slot : section.getIntegerList("content-slots")) {
                if (slot < 0 || slot >= size) {
                    warnings.add(where + ": content slot " + slot + " is outside the inventory (0-" + (size - 1) + ").");
                } else if (!content.contains(slot)) {
                    content.add(slot);
                }
            }
        } else {
            int limit = rows == 1 ? size : size - 9;
            for (int i = 0; i < limit; i++) {
                content.add(i);
            }
        }

        // Warn about two enabled buttons sharing a slot.
        Set<Integer> used = new HashSet<>();
        for (Map.Entry<String, Button> entry : buttons.entrySet()) {
            Button b = entry.getValue();
            if (b.enabled() && !used.add(b.slot())) {
                warnings.add(where + ": button '" + entry.getKey() + "' shares slot " + b.slot() + " with another button.");
            }
        }

        return new Spec(key, title, rows, filler, List.copyOf(content), Map.copyOf(buttons), Map.copyOf(items));
    }

    private static Map<String, Button> parseButtons(ConfigurationSection section, int size, boolean needsSlot,
                                                    String where, List<String> warnings) {
        Map<String, Button> out = new LinkedHashMap<>();
        if (section == null) {
            return out;
        }
        Set<String> keys = new LinkedHashSet<>(section.getKeys(false));
        ConfigurationSection defaults = section.getDefaultSection();
        if (defaults != null) {
            keys.addAll(defaults.getKeys(false));
        }
        for (String key : keys) {
            ConfigurationSection b = section.getConfigurationSection(key);
            if (b == null) {
                continue;
            }
            boolean enabled = bool(b, "enabled", true);
            int slot = integer(b, "slot", -1);
            if (needsSlot && enabled && (slot < 0 || slot >= size)) {
                warnings.add(where + " '" + key + "': slot " + slot + " is outside the inventory (0-" + (size - 1)
                        + "); button disabled.");
                enabled = false;
            }
            String materialName = b.getString("material");
            Material material = materialName == null || materialName.isBlank()
                    ? null
                    : Materials.parse(materialName, Material.STONE, where + " '" + key + "'", warnings);
            if (material == null && needsSlot) {
                material = Material.STONE;
            }
            out.put(key, new Button(slot, material, str(b, "name", ""), List.copyOf(b.getStringList("lore")), enabled));
        }
        return out;
    }

    // Single-argument getters are used on purpose: they honour the defaults bundled in the jar.
    private static String str(ConfigurationSection s, String key, String def) {
        String value = s.getString(key);
        return value == null ? def : value;
    }

    private static int integer(ConfigurationSection s, String key, int def) {
        return s.contains(key) ? s.getInt(key) : def;
    }

    private static boolean bool(ConfigurationSection s, String key, boolean def) {
        return s.contains(key) ? s.getBoolean(key) : def;
    }
}
