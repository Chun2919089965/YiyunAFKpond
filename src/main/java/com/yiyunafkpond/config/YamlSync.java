package com.yiyunafkpond.config;

import org.bukkit.configuration.ConfigurationSection;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 把"期望的配置树"同步进一个已加载的配置节，而不是整份重建。
 * <p>
 * 这样插件自己保存 ponds.yml 时，服主手写在键上的注释、键的顺序都能保留下来；
 * 只有真正变化的值会被改写，不再需要的键会被删除。
 */
public final class YamlSync {
    private YamlSync() {
    }

    /**
     * @param target  要被修改的配置节
     * @param desired 期望的结构：值为 Map 表示子节，其余为叶子值
     */
    @SuppressWarnings("unchecked")
    public static void sync(ConfigurationSection target, Map<String, Object> desired) {
        Set<String> existing = target.getKeys(false);
        for (String key : existing) {
            if (!desired.containsKey(key)) {
                target.set(key, null);
            }
        }

        for (Map.Entry<String, Object> entry : desired.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Map<?, ?> map) {
                ConfigurationSection child = target.getConfigurationSection(key);
                if (child == null) {
                    target.set(key, null);
                    child = target.createSection(key);
                }
                sync(child, (Map<String, Object>) map);
            } else if (!valueEquals(target.get(key), value)) {
                target.set(key, value);
            }
        }
    }

    private static boolean valueEquals(Object current, Object desired) {
        if (current instanceof ConfigurationSection) return false;
        if (current instanceof Number a && desired instanceof Number b) {
            return Double.compare(a.doubleValue(), b.doubleValue()) == 0
                    && (isIntegral(a) == isIntegral(b));
        }
        if (current instanceof List<?> a && desired instanceof List<?> b) {
            if (a.size() != b.size()) return false;
            for (int i = 0; i < a.size(); i++) {
                if (!valueEquals(a.get(i), b.get(i))) return false;
            }
            return true;
        }
        return Objects.equals(current, desired);
    }

    private static boolean isIntegral(Number number) {
        return number instanceof Integer || number instanceof Long
                || number instanceof Short || number instanceof Byte;
    }

    /** 便捷构造有序 Map。 */
    public static Map<String, Object> section() {
        return new LinkedHashMap<>();
    }
}
