package com.yiyunafkpond.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NumberRangeTest {

    @Test
    void parsesFixedAndRanges() {
        assertTrue(NumberRange.parse("10").isFixed());
        assertTrue(NumberRange.parse(10).isFixed());
        assertEquals(new NumberRange(5, 20), NumberRange.parse("5-20"));
        assertEquals(new NumberRange(5, 20), NumberRange.parse("5~20"));
        assertEquals(new NumberRange(5, 20), NumberRange.parse(" 5 - 20 "));
        assertEquals(new NumberRange(5.5, 10.25), NumberRange.parse("5.5-10.25"));
        assertFalse(NumberRange.parse("5-20").isFixed());
    }

    @Test
    void normalizesReversedRange() {
        assertEquals(new NumberRange(5, 20), NumberRange.parse("20-5"));
    }

    @Test
    void rejectsNegativeAndGarbage() {
        assertThrows(IllegalArgumentException.class, () -> NumberRange.parse("-5"));
        assertThrows(IllegalArgumentException.class, () -> NumberRange.parse("abc"));
        assertThrows(IllegalArgumentException.class, () -> NumberRange.parse("5-"));
    }

    @Test
    void writesCompactConfigValues() {
        assertEquals("5-20", NumberRange.parse("5-20").toConfigValue(true));
        assertEquals(10L, NumberRange.parse("10").toConfigValue(true));
        assertEquals("5-15", NumberRange.parse("5.0-15.0").toConfigValue(false));
        assertEquals("5.50~15", NumberRange.parse("5.5-15").display(false));
    }
}
