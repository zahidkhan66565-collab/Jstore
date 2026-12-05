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
    private static final Pattern ANGLE_HEX = Pattern.compile("<#([A-Fa-f0-9]{6})>");
    private static final Pattern GRADIENT =
            Pattern.compile("<gradient:([#0-9A-Fa-f:]+)>(.*?)</gradient>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern STRIP = Pattern.compile("(?i)\u00a7[0-9A-FK-ORX]");
    private static final Pattern DEFAULT_REFERENCE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_/-]{3,31}$");
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private Text() {
    }

    /**
     * Converts colour syntax to section-sign codes. Supported: &a legacy codes, &#RRGGBB, &lt;#RRGGBB&gt; and
     * &lt;gradient:#RRGGBB:#RRGGBB[:...]&gt;text&lt;/gradient&gt;.
     */
    public static String color(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String text = applyGradients(input);
        text = ANGLE_HEX.matcher(text).replaceAll("&#$1");

        Matcher matcher = HEX.matcher(text);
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

    /** Removes all colour codes (&-style, hex, gradients and section-sign codes). */
    public static String strip(String input) {
        return STRIP.matcher(color(input)).replaceAll("");
    }

    // ------------------------------------------------------------------ gradients

    private static String applyGradients(String input) {
        if (input.indexOf('<') < 0) {
            return input;
        }
        Matcher matcher = GRADIENT.matcher(input);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            List<int[]> stops = parseStops(matcher.group(1));
            String replacement = stops.size() < 2 ? matcher.group(2) : gradient(matcher.group(2), stops);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static List<int[]> parseStops(String spec) {
        List<int[]> stops = new ArrayList<>();
        for (String part : spec.split(":")) {
            if (part.length() == 7 && part.charAt(0) == '#') {
                try {
                    int rgb = Integer.parseInt(part.substring(1), 16);
                    stops.add(new int[]{(rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF});
                } catch (NumberFormatException ignored) {
                    // invalid colour stop: skipped
                }
            }
        }
        return stops;
    }

    /** Colours every visible character; keeps &l &o &n &m &k formatting, drops other colour codes inside. */
    private static String gradient(String text, List<int[]> stops) {
        List<String> chars = new ArrayList<>();
        List<String> formats = new ArrayList<>();
        StringBuilder format = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&' && i + 7 < text.length() && text.charAt(i + 1) == '#' && isHex(text, i + 2)) {
                i += 7;
                continue;
            }
            if (c == '&' && i + 1 < text.length()) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if ("0123456789abcdef".indexOf(code) >= 0) {
                    i++;
                    continue;
                }
                if ("klmno".indexOf(code) >= 0) {
                    format.append('&').append(code);
                    i++;
                    continue;
                }
                if (code == 'r') {
                    format.setLength(0);
                    i++;
                    continue;
                }
            }
            chars.add(String.valueOf(c));
            formats.add(format.toString());
        }
        int n = chars.size();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < n; i++) {
            double t = n == 1 ? 0 : (double) i / (n - 1);
            out.append("&#").append(hex(interpolate(stops, t))).append(formats.get(i)).append(chars.get(i));
        }
        return out.toString();
    }

    private static boolean isHex(String s, int from) {
        if (from + 6 > s.length()) {
            return false;
        }
        for (int i = from; i < from + 6; i++) {
            if (Character.digit(s.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    private static int[] interpolate(List<int[]> stops, double t) {
        double scaled = t * (stops.size() - 1);
        int segment = Math.min((int) scaled, stops.size() - 2);
        double f = scaled - segment;
        int[] a = stops.get(segment);
        int[] b = stops.get(segment + 1);
        return new int[]{
                (int) Math.round(a[0] + (b[0] - a[0]) * f),
                (int) Math.round(a[1] + (b[1] - a[1]) * f),
                (int) Math.round(a[2] + (b[2] - a[2]) * f)};
    }

    private static String hex(int[] rgb) {
        return String.format(Locale.ROOT, "%02x%02x%02x", rgb[0], rgb[1], rgb[2]);
    }

    // ------------------------------------------------------------------ misc

    /**
     * Validates a player supplied payment reference.
     *
     * @return the normalised (upper-case) reference, or null if it does not match the pattern
     */
    public static String sanitizeReference(String raw, Pattern pattern) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 64 || !(pattern == null ? DEFAULT_REFERENCE : pattern).matcher(trimmed).matches()) {
            return null;
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    public static String sanitizeReference(String raw) {
        return sanitizeReference(raw, null);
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
