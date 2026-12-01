package com.jstore.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TextTest {

    @Test
    void translatesLegacyColourCodes() {
        assertEquals("\u00a7aHello", Text.color("&aHello"));
    }

    @Test
    void translatesHexColours() {
        assertEquals("\u00a7x\u00a71\u00a72\u00a73\u00a74\u00a75\u00a76X", Text.color("&#123456X"));
    }

    @Test
    void stripsAllColours() {
        assertEquals("Hi", Text.strip("&aH&#ff0000i"));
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
    void formatsMoney() {
        assertEquals("100", Money.plain(100));
        assertEquals("99.50", Money.plain(99.5));
    }

    @Test
    void appliesPlaceholders() {
        assertEquals("Order 5 for Steve", Ph.of("id", "5", "player", "Steve").apply("Order {id} for {player}"));
    }
}
