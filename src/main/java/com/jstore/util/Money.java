package com.jstore.util;

import java.util.Locale;

public final class Money {
    private Money() {
    }

    /** Plain number without currency: 100 -> "100", 99.5 -> "99.50". */
    public static String plain(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.005) {
            return Long.toString(Math.round(value));
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
