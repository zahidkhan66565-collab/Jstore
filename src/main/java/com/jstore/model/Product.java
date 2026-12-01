package com.jstore.model;

import org.bukkit.Material;

import java.util.List;

public record Product(
        String id,
        String categoryId,
        String name,
        double price,
        Material material,
        int slot,
        int page,
        List<String> description,
        List<String> deliveryCommands,
        boolean enabled) {
}
