package com.jstore.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextTest {

    @Test
    void translatesLegacyColourCodes() {
        assertEquals("\u00a7aHello", Text.color("&aHello"));
    }

    @Test
    void translatesHexColours() {
        assertEquals("\u00a7x\u00a71\u00a72\u00a73\u00a74\u00a75\u00a76X", Text.color("&#123456X"));
        assertEquals("\u00a7x\u00a71\u00a72\u00a73\u00a74\u00a75\u00a76X", Text.color("<#123456>X"));
    }

    @Test
    void translatesGradients() {
        assertEquals("\u00a7x\u00a7f\u00a7f\u00a70\u00a70\u00a70\u00a70a\u00a7x\u00a70\u00a70\u00a70\u00a70\u00a7f\u00a7fb",
                Text.color("<gradient:#FF0000:#0000FF>ab</gradient>"));
    }

    @Test
    void gradientKeepsFormattingAndDropsInnerColours() {
        String result = Text.color("<gradient:#FF0000:#0000FF>&l&aAB</gradient>");
        assertTrue(result.contains("\u00a7l"));
        assertEquals("AB", Text.strip(result));
    }

    @Test
    void stripsAllColours() {
        assertEquals("Hi", Text.strip("&aH&#ff0000i"));
        assertEquals("Hello", Text.strip("<gradient:#FF0000:#00FF00>Hello</gradient>"));
    }

    @Test
    void acceptsAndNormalisesPaymentReferences() {
        assertEquals("ABC1234567", Text.sanitizeReference(" abc1234567 "));
        assertEquals("123456789012", Text.sanitizeReference("123456789012"));
    }

    @Test
    void rejectsUnsafePaymentReferences() {
        assertNull(Text.sanitizeReference("bad ref!"));
        assertNull(Text.sanitizeReference("ab"));
        assertNull(Text.sanitizeReference("a;rm -rf /"));
        assertNull(Text.sanitizeReference(null));
    }

    @Test
    void customReferencePatternIsHonoured() {
        java.util.regex.Pattern twelveDigits = java.util.regex.Pattern.compile("^[0-9]{12}$");
        assertEquals("123456789012", Text.sanitizeReference("123456789012", twelveDigits));
        assertNull(Text.sanitizeReference("ABCDEFGHIJKL", twelveDigits));
    }

    @Test
    void formatsMoney() {
        assertEquals("100", Money.plain(100));
        assertEquals("99.50", Money.plain(99.5));
    }

    @Test
    void appliesPlaceholders() {
        assertEquals("Order 5 for Steve", Ph.of("id", "5", "player", "Steve").apply("Order {id} for {player}"));
    }

    @Test
    void parsesDurations() {
        assertEquals(30 * 86400L, Durations.parseSeconds("30d"));
        assertEquals(86400L + 12 * 3600L, Durations.parseSeconds("1d12h"));
        assertEquals(0, Durations.parseSeconds("never"));
        assertEquals(-1, Durations.parseSeconds("soon"));
        assertEquals("30d", Durations.format(30 * 86400L));
    }

    @Test
    void buildsUpiLinks() {
        assertTrue(UpiUri.isValidId("name@oksbi"));
        assertFalse(UpiUri.isValidId("not a upi id"));
        assertEquals("upi://pay?pa=name@oksbi&pn=My%20Store&am=99.50&cu=INR&tn=Order%20%2312",
                UpiUri.build("name@oksbi", "My Store", 99.5, "INR", "Order #12"));
    }
}
