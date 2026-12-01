package com.jstore.model;

import org.bukkit.Material;

import java.util.List;

public record Category(
        String id,
        String name,
        Material material,
        int slot,
        int page,
        List<String> description,
        List<Product> products) {

    public List<Product> enabledProducts() {
        return products.stream().filter(Product::enabled).toList();
    }
}
