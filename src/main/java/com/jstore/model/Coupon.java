package com.jstore.model;

import java.util.Locale;

/**
 * A discount code. {@code uses} counts orders that currently hold the coupon. A creator code has a
 * {@code creatorName} and a commission percentage that is only used for sales reports.
 */
public record Coupon(
        String code,
        CouponType type,
        double value,
        int maxUses,
        int uses,
        int perPlayer,
        Long expiresAt,
        String categoryId,
        String productRef,
        boolean enabled,
        String createdBy,
        long createdAt,
        String creatorName,
        double commissionPercent) {

    /** @return null if usable, otherwise "disabled", "expired" or "exhausted" */
    public String problem(long now) {
        if (!enabled) {
            return "disabled";
        }
        if (expiresAt != null && expiresAt <= now) {
            return "expired";
        }
        if (maxUses > 0 && uses >= maxUses) {
            return "exhausted";
        }
        return null;
    }

    public boolean appliesTo(Product product) {
        if (categoryId != null && !categoryId.equalsIgnoreCase(product.categoryId())) {
            return false;
        }
        if (productRef != null) {
            String ref = (product.categoryId() + "/" + product.id()).toLowerCase(Locale.ROOT);
            return productRef.toLowerCase(Locale.ROOT).equals(ref);
        }
        return true;
    }
}
