package com.jstore.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Immutable snapshot of products.yml. */
public final class Catalog {
    private final Map<String, Category> byId = new LinkedHashMap<>();

    public Catalog(List<Category> categories) {
        for (Category category : categories) {
            byId.putIfAbsent(category.id().toLowerCase(Locale.ROOT), category);
        }
    }

    public List<Category> categories() {
        return List.copyOf(byId.values());
    }

    public Category category(String id) {
        return id == null ? null : byId.get(id.toLowerCase(Locale.ROOT));
    }

    public Product find(String categoryId, String productId) {
        Category category = category(categoryId);
        if (category == null || productId == null) {
            return null;
        }
        for (Product product : category.products()) {
            if (product.id().equalsIgnoreCase(productId)) {
                return product;
            }
        }
        return null;
    }

    public List<Product> allProducts() {
        List<Product> all = new ArrayList<>();
        for (Category category : byId.values()) {
            all.addAll(category.products());
        }
        return all;
    }
}
