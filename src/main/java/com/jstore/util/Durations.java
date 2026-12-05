package com.jstore.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses and formats durations such as "30d", "12h", "1d12h30m". */
public final class Durations {
    private static final Pattern PART = Pattern.compile("(\\d+)([smhdw])", Pattern.CASE_INSENSITIVE);
    private static final Pattern FULL = Pattern.compile("^(?:\\d+[smhdw])+$", Pattern.CASE_INSENSITIVE);

    private Durations() {
    }

    /**
     * @return seconds; 0 for "0", "never", "off", "none", "permanent" or empty; -1 if the text is invalid
     */
    public static long parseSeconds(String text) {
        if (text == null) {
            return 0;
        }
        String t = text.trim().toLowerCase();
        if (t.isEmpty() || t.equals("0") || t.equals("never") || t.equals("off") || t.equals("none")
                || t.equals("permanent") || t.equals("perm")) {
            return 0;
        }
        if (!FULL.matcher(t).matches()) {
            return -1;
        }
        long total = 0;
        Matcher m = PART.matcher(t);
        while (m.find()) {
            long n = Long.parseLong(m.group(1));
            if (n > 10_000_000L) {
                return -1;
            }
            total += n * switch (Character.toLowerCase(m.group(2).charAt(0))) {
                case 's' -> 1L;
                case 'm' -> 60L;
                case 'h' -> 3600L;
                case 'd' -> 86400L;
                default -> 604800L;
            };
        }
        return total;
    }

    public static String format(long seconds) {
        if (seconds <= 0) {
            return "0s";
        }
        long d = seconds / 86400;
        long h = (seconds % 86400) / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) {
            sb.append(d).append("d ");
        }
        if (h > 0) {
            sb.append(h).append("h ");
        }
        if (m > 0) {
            sb.append(m).append("m ");
        }
        if (s > 0 && d == 0 && h == 0) {
            sb.append(s).append("s ");
        }
        return sb.toString().trim();
    }
}
