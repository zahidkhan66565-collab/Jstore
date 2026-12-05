package com.jstore.util;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/** Builds a UPI payment link (the text inside a UPI QR code). */
public final class UpiUri {
    private static final Pattern UPI_ID = Pattern.compile("^[A-Za-z0-9._\\-]{2,64}@[A-Za-z0-9.\\-]{2,64}$");

    private UpiUri() {
    }

    public static boolean isValidId(String upiId) {
        return upiId != null && UPI_ID.matcher(upiId.trim()).matches();
    }

    public static String build(String upiId, String payeeName, double amount, String currency, String note) {
        return "upi://pay?pa=" + encode(upiId.trim())
                + "&pn=" + encode(payeeName)
                + "&am=" + String.format(Locale.ROOT, "%.2f", amount)
                + "&cu=" + encode(currency)
                + "&tn=" + encode(note);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20").replace("%40", "@");
    }
}
