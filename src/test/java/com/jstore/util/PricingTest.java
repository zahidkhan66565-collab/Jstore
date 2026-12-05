package com.jstore.util;

import com.jstore.model.Coupon;
import com.jstore.model.CouponType;
import com.jstore.model.Product;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PricingTest {

    private static Product product(double price, double sale) {
        return new Product("vip", "ranks", "VIP", price, sale, Material.PAPER, -1, 1, List.of(), List.of("x"),
                List.of(), List.of(), 0, false, 0, -1, 0, true, true);
    }

    private static Coupon coupon(CouponType type, double value, int uses, int maxUses, Long expires, boolean enabled) {
        return new Coupon("SAVE", type, value, maxUses, uses, 0, expires, null, null, enabled, "admin", 0, null, 0);
    }

    @Test
    void salePriceIsTheChargedPrice() {
        assertEquals(150.0, product(200, 150).effectivePrice());
        assertEquals(200.0, product(200, 0).effectivePrice());
        assertEquals(200.0, product(200, 250).effectivePrice());
    }

    @Test
    void percentAndFixedCoupons() {
        Pricing.Quote percent = Pricing.quote(product(200, 0), coupon(CouponType.PERCENT, 25, 0, 0, null, true), 1);
        assertEquals(50.0, percent.discount());
        assertEquals(150.0, percent.total());
        Pricing.Quote fixed = Pricing.quote(product(200, 0), coupon(CouponType.FIXED, 500, 0, 0, null, true), 1);
        assertEquals(200.0, fixed.discount());
        assertEquals(0.0, fixed.total());
        assertNull(fixed.problem());
    }

    @Test
    void couponProblemsAreReported() {
        assertEquals("disabled", Pricing.quote(product(100, 0), coupon(CouponType.PERCENT, 10, 0, 0, null, false), 1).problem());
        assertEquals("expired", Pricing.quote(product(100, 0), coupon(CouponType.PERCENT, 10, 0, 0, 5L, true), 10).problem());
        assertEquals("exhausted", Pricing.quote(product(100, 0), coupon(CouponType.PERCENT, 10, 3, 3, null, true), 1).problem());
    }

    @Test
    void centsRoundTrip() {
        assertEquals(1999L, Pricing.toCents(19.99));
        assertEquals(19.99, Pricing.fromCents(1999));
    }
}
