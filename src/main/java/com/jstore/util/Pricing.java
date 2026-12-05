package com.jstore.util;

import com.jstore.model.Coupon;
import com.jstore.model.CouponType;
import com.jstore.model.Product;

/** Price maths shared by the menus and the database layer. All amounts are rounded to 2 decimals. */
public final class Pricing {
    private Pricing() {
    }

    /** @param problem null when the coupon (if any) can be used for the product */
    public record Quote(double base, double discount, double total, String couponCode, String problem) {
    }

    public static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    public static long toCents(double value) {
        return Math.round(value * 100.0);
    }

    public static double fromCents(long cents) {
        return cents / 100.0;
    }

    public static double discount(Coupon coupon, double base) {
        double discount = coupon.type() == CouponType.PERCENT
                ? round2(base * coupon.value() / 100.0)
                : Math.min(coupon.value(), base);
        return Math.max(0, Math.min(discount, base));
    }

    public static Quote quote(Product product, Coupon coupon, long now) {
        double base = product.effectivePrice();
        if (coupon == null) {
            return new Quote(base, 0, base, null, null);
        }
        String problem = coupon.problem(now);
        if (problem == null && !coupon.appliesTo(product)) {
            problem = "not-applicable";
        }
        if (problem != null) {
            return new Quote(base, 0, base, coupon.code(), problem);
        }
        double discount = discount(coupon, base);
        return new Quote(base, discount, round2(base - discount), coupon.code(), null);
    }
}
