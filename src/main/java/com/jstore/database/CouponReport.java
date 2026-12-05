package com.jstore.database;

/** Sales made with a coupon (delivered orders only). */
public record CouponReport(int orders, double sales) {
}
