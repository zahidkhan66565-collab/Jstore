package com.jstore.util;

import org.bukkit.Material;

import java.util.List;

public final class Materials {
    private Materials() {
    }

    /** Parses an item material from configuration; adds a warning and returns the fallback if invalid. */
    public static Material parse(String name, Material fallback, String where, List<String> warnings) {
        if (name == null || name.isBlank()) {
            return fallback;
        }
        Material material = Material.matchMaterial(name.trim());
        if (material == null || !material.isItem() || material.isAir()) {
            warnings.add(where + ": '" + name + "' is not a valid item material, using " + fallback + ".");
            return fallback;
        }
        return material;
    }
}
