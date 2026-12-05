package com.jstore.database;

import com.jstore.model.Coupon;

/** A coupon plus how many times one player already used it. */
public record CouponInfo(Coupon coupon, int playerUses) {
}
