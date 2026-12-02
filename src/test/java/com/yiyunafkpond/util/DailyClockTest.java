package com.yiyunafkpond.util;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DailyClockTest {

    @Test
    void midnightResetMatchesCalendarDay() {
        LocalTime reset = LocalTime.MIDNIGHT;
        assertEquals(LocalDate.of(2026, 12, 2), DailyClock.dayOf(LocalDateTime.of(2026, 12, 2, 0, 0), reset));
        assertEquals(LocalDate.of(2026, 12, 1), DailyClock.dayOf(LocalDateTime.of(2026, 12, 1, 23, 59), reset));
    }

    @Test
    void customResetTimeShiftsTheDayBoundary() {
        LocalTime reset = LocalTime.of(4, 0);
        // 04:00 之前仍属于前一天，只在 04:00 跨日一次（不会在零点再多重置一次）
        assertEquals(LocalDate.of(2026, 12, 1), DailyClock.dayOf(LocalDateTime.of(2026, 12, 2, 0, 0), reset));
        assertEquals(LocalDate.of(2026, 12, 1), DailyClock.dayOf(LocalDateTime.of(2026, 12, 2, 3, 59), reset));
        assertEquals(LocalDate.of(2026, 12, 2), DailyClock.dayOf(LocalDateTime.of(2026, 12, 2, 4, 0), reset));
        assertEquals(LocalDate.of(2026, 12, 2), DailyClock.dayOf(LocalDateTime.of(2026, 12, 2, 23, 59), reset));
    }

    @Test
    void computesTimeUntilNextReset() {
        LocalTime reset = LocalTime.of(4, 30);
        assertEquals(Duration.ofMinutes(30), DailyClock.untilNextReset(LocalDateTime.of(2026, 12, 2, 4, 0), reset));
        assertEquals(Duration.ofHours(24), DailyClock.untilNextReset(LocalDateTime.of(2026, 12, 2, 4, 30), reset));
    }

    @Test
    void parsesResetTime() {
        assertEquals(LocalTime.of(4, 0), DailyClock.parseResetTime("04:00"));
        assertEquals(LocalTime.of(4, 0), DailyClock.parseResetTime("4:00"));
        assertNull(DailyClock.parseResetTime("25:00"));
        assertNull(DailyClock.parseResetTime("abc"));
    }
}
