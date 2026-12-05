package com.jstore.database;

import com.jstore.model.Coupon;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public interface CouponRepository {

    /** @return false if a coupon with this code already exists */
    CompletableFuture<Boolean> createCoupon(Coupon coupon);

    /** @return null if it does not exist; {@code player} may be null */
    CompletableFuture<CouponInfo> getCoupon(String code, UUID player);

    CompletableFuture<List<Coupon>> listCoupons(int limit);

    CompletableFuture<Boolean> deleteCoupon(String code);

    CompletableFuture<Boolean> setCouponEnabled(String code, boolean enabled);

    CompletableFuture<CouponReport> couponReport(String code);

    CompletableFuture<Integer> countCoupons();
}
