package com.yiyunafkpond.util;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * 奖励数量写法：一个数字表示固定值，{@code 5-20}（或 {@code 5~20}）表示随机范围。
 */
public record NumberRange(double min, double max) {

    public NumberRange {
        if (!Double.isFinite(min) || !Double.isFinite(max)) {
            throw new IllegalArgumentException("数值必须是有限数字");
        }
        if (min < 0 || max < 0) {
            throw new IllegalArgumentException("数值不能为负数");
        }
        if (max < min) {
            double swap = min;
            min = max;
            max = swap;
        }
    }

    public static NumberRange fixed(double value) {
        return new NumberRange(value, value);
    }

    public boolean isFixed() {
        return Double.compare(min, max) == 0;
    }

    /**
     * @throws IllegalArgumentException 无法解析时
     */
    public static NumberRange parse(Object raw) {
        if (raw == null) throw new IllegalArgumentException("数值不能为空");
        if (raw instanceof Number number) return fixed(number.doubleValue());

        String value = raw.toString().trim().replace(" ", "").replace('～', '~');
        if (value.isEmpty()) throw new IllegalArgumentException("数值不能为空");

        int separator = value.indexOf('~');
        if (separator < 0) separator = value.indexOf('-', 1);
        try {
            if (separator < 0) return fixed(Double.parseDouble(value));
            double min = Double.parseDouble(value.substring(0, separator));
            double max = Double.parseDouble(value.substring(separator + 1));
            return new NumberRange(min, max);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("无法识别的数值: " + raw + "（示例: 10 或 5-20）");
        }
    }

    /** 写回配置：整数范围写成 "5-20"，固定值写成数字。 */
    public Object toConfigValue(boolean integer) {
        if (isFixed()) return integer ? (Object) (long) min : (Object) min;
        return format(min, integer) + "-" + format(max, integer);
    }

    public String display(boolean integer) {
        if (isFixed()) return format(min, integer);
        return format(min, integer) + "~" + format(max, integer);
    }

    private static String format(double value, boolean integer) {
        if (integer) return String.valueOf((long) value);
        String plain = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        if (!plain.contains(".")) return plain;
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
