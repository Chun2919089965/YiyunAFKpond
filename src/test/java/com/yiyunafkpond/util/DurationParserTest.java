package com.yiyunafkpond.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DurationParserTest {

    @Test
    void parsesCommonFormats() {
        assertEquals(30, DurationParser.parseSeconds("30"));
        assertEquals(30, DurationParser.parseSeconds(30));
        assertEquals(30, DurationParser.parseSeconds("30s"));
        assertEquals(120, DurationParser.parseSeconds("2m"));
        assertEquals(5400, DurationParser.parseSeconds("1h30m"));
        assertEquals(90, DurationParser.parseSeconds("1m 30s"));
        assertEquals(86400, DurationParser.parseSeconds("1d"));
        assertEquals(90, DurationParser.parseSeconds("1分30秒"));
        assertEquals(7200, DurationParser.parseSeconds("2小时"));
    }

    @Test
    void rejectsGarbage() {
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parseSeconds("abc"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parseSeconds("5x"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parseSeconds(""));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parseSeconds(null));
    }

    @Test
    void formatsBack() {
        assertEquals("1m30s", DurationParser.formatConfig(90));
        assertEquals("5s", DurationParser.formatConfig(5));
        assertEquals("1h", DurationParser.formatConfig(3600));
        assertEquals("1分30秒", DurationParser.formatHuman(90));
        assertEquals("1小时", DurationParser.formatHuman(3600));
    }
}
