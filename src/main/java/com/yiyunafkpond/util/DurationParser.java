package com.yiyunafkpond.util;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 解析配置里的时长写法，统一换算成秒。
 * <p>
 * 支持：{@code 30}（纯数字按秒）、{@code 30s}、{@code 2m}、{@code 1h}、{@code 1d}，
 * 以及组合写法 {@code 1h30m}、{@code 1m30s}。单位不区分大小写，也接受中文"秒/分/时/天"。
 */
public final class DurationParser {
    private static final Pattern PART = Pattern.compile("(\\d+)\\s*(d|h|m|s|天|小时|时|分钟|分|秒)?");

    private DurationParser() {
    }

    /**
     * @return 秒数
     * @throws IllegalArgumentException 无法解析时
     */
    public static long parseSeconds(Object raw) {
        if (raw == null) throw new IllegalArgumentException("时长不能为空");
        if (raw instanceof Number number) {
            return number.longValue();
        }
        String value = raw.toString().trim().toLowerCase(Locale.ROOT).replace(" ", "");
        if (value.isEmpty()) throw new IllegalArgumentException("时长不能为空");

        Matcher matcher = PART.matcher(value);
        long total = 0;
        int position = 0;
        while (matcher.find()) {
            if (matcher.start() != position) break;
            long amount = Long.parseLong(matcher.group(1));
            String unit = matcher.group(2);
            total = Math.addExact(total, Math.multiplyExact(amount, unitSeconds(unit)));
            position = matcher.end();
            if (unit == null) break;
        }
        if (position != value.length() || position == 0) {
            throw new IllegalArgumentException("无法识别的时长: " + raw + "（示例: 30s、2m、1h30m）");
        }
        return total;
    }

    private static long unitSeconds(String unit) {
        if (unit == null) return 1;
        return switch (unit) {
            case "d", "天" -> 86_400;
            case "h", "小时", "时" -> 3_600;
            case "m", "分钟", "分" -> 60;
            default -> 1;
        };
    }

    /** 写回配置文件用的紧凑格式：90 → "1m30s"。 */
    public static String formatConfig(long seconds) {
        if (seconds <= 0) return "0s";
        StringBuilder sb = new StringBuilder();
        long remaining = seconds;
        long days = remaining / 86_400;
        remaining %= 86_400;
        long hours = remaining / 3_600;
        remaining %= 3_600;
        long minutes = remaining / 60;
        long secs = remaining % 60;
        if (days > 0) sb.append(days).append('d');
        if (hours > 0) sb.append(hours).append('h');
        if (minutes > 0) sb.append(minutes).append('m');
        if (secs > 0) sb.append(secs).append('s');
        return sb.toString();
    }

    /** 给玩家看的中文格式：90 → "1分30秒"。 */
    public static String formatHuman(long seconds) {
        if (seconds <= 0) return "0秒";
        StringBuilder sb = new StringBuilder();
        long remaining = seconds;
        long days = remaining / 86_400;
        remaining %= 86_400;
        long hours = remaining / 3_600;
        remaining %= 3_600;
        long minutes = remaining / 60;
        long secs = remaining % 60;
        if (days > 0) sb.append(days).append("天");
        if (hours > 0) sb.append(hours).append("小时");
        if (minutes > 0) sb.append(minutes).append("分");
        if (secs > 0) sb.append(secs).append("秒");
        return sb.toString();
    }
}
