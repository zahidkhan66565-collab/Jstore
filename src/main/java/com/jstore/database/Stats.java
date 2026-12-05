package com.jstore.database;

/** @param revenue money received: delivered orders (and top-ups) paid manually; wallet spending is not new money */
public record Stats(int total, int pending, int approved, int rejected, int failed, int expired, int cancelled,
                    int refunded, int delivered, double revenue) {
}
