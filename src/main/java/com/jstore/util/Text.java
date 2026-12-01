package com.jstore.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Text helpers with no dependency on the server API. */
public final class Text {
    private static final char SECTION = '\u00a7';
    private static final String CODES = "0123456789abcdefklmnorABCDEFKLMNOR";
    private static final Pattern HEX = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final Pattern STRIP = Pattern.compile("(?i)\u00a7[0-9A-FK-ORX]");
    private static final Pattern REFERENCE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_/-]{3,31}$");
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private Text() {
    }

    /** Converts &a style codes and &#RRGGBB hex colours to section-sign codes. */
    public static String color(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        Matcher matcher = HEX.matcher(input);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            StringBuilder rep = new StringBuilder().append(SECTION).append('x');
            for (char c : matcher.group(1).toCharArray()) {
                rep.append(SECTION).append(c);
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(rep.toString()));
        }
        matcher.appendTail(sb);

        char[] chars = sb.toString().toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == '&' && CODES.indexOf(chars[i + 1]) > -1) {
                chars[i] = SECTION;
                chars[i + 1] = Character.toLowerCase(chars[i + 1]);
            }
        }
        return new String(chars);
    }

    public static List<String> color(List<String> lines) {
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            out.add(color(line));
        }
        return out;
    }

    /** Removes all colour codes (both &-style and section-sign style). */
    public static String strip(String input) {
        return STRIP.matcher(color(input)).replaceAll("");
    }

    /**
     * Validates a player supplied payment reference (for example a UPI UTR).
     *
     * @return the normalised (upper-case) reference, or null if it is not acceptable
     */
    public static String sanitizeReference(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (!REFERENCE.matcher(trimmed).matches()) {
            return null;
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    public static String time(Long epochMillis) {
        return epochMillis == null ? "-" : TIME.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
