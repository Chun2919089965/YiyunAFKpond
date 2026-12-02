package com.yiyunafkpond.util;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

/**
 * 统计日时钟。
 * <p>
 * 插件的"每日"不是自然日，而是以 {@code daily-reset.time} 为分界的统计日：
 * 例如重置时间为 04:00，则 12 月 2 日 03:59 仍属于 12 月 1 日这个统计日。
 * 玩家数据的跨日判断、数据库中的每日数据日期、定时重置全部基于同一套计算，
 * 避免出现"零点重置一次、配置时间再重置一次"的问题。
 */
public final class DailyClock {
    private static volatile LocalTime resetTime = LocalTime.MIDNIGHT;

    private DailyClock() {
    }

    public static LocalTime getResetTime() {
        return resetTime;
    }

    public static void setResetTime(LocalTime time) {
        resetTime = time == null ? LocalTime.MIDNIGHT : time.withSecond(0).withNano(0);
    }

    /**
     * 解析 "HH:mm" 格式的重置时间。
     *
     * @return 解析结果；格式错误返回 null
     */
    public static LocalTime parseResetTime(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim();
        if (value.matches("\\d{1}:\\d{2}")) value = "0" + value;
        try {
            return LocalTime.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** 当前所处的统计日。 */
    public static LocalDate today() {
        return dayOf(LocalDateTime.now(), resetTime);
    }

    /** 某一时刻所属的统计日。 */
    public static LocalDate dayOf(long epochMillis) {
        LocalDateTime time = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault());
        return dayOf(time, resetTime);
    }

    /** 纯函数版本，便于测试：time 时刻在 reset 分界下所属的统计日。 */
    public static LocalDate dayOf(LocalDateTime time, LocalTime reset) {
        LocalTime boundary = reset == null ? LocalTime.MIDNIGHT : reset;
        return time.minusHours(boundary.getHour()).minusMinutes(boundary.getMinute()).toLocalDate();
    }

    /** 距离下一次重置的时长。 */
    public static Duration untilNextReset(LocalDateTime now, LocalTime reset) {
        LocalTime boundary = reset == null ? LocalTime.MIDNIGHT : reset;
        LocalDateTime next = now.toLocalDate().atTime(boundary);
        if (!now.isBefore(next)) next = next.plusDays(1);
        return Duration.between(now, next);
    }

    public static Duration untilNextReset() {
        return untilNextReset(LocalDateTime.now(), resetTime);
    }
}
