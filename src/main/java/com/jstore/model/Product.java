package com.jstore.model;

import org.bukkit.Material;

import java.util.List;

public record Product(
        String id,
        String categoryId,
        String name,
        double price,
        double salePrice,
        Material material,
        int slot,
        int page,
        List<String> description,
        List<String> deliveryCommands,
        List<String> refundCommands,
        List<String> expireCommands,
        long durationSeconds,
        boolean requireOnline,
        int limitPerPlayer,
        int stock,
        long cooldownSeconds,
        boolean giftable,
        boolean enabled) {

    public boolean onSale() {
        return salePrice > 0 && salePrice < price;
    }

    /** The price that is actually charged before any coupon. */
    public double effectivePrice() {
        return onSale() ? salePrice : price;
    }

    public boolean isTemporary() {
        return durationSeconds > 0;
    }
}
