package com.yiyunafkpond.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 1.0.x（无 config-version）配置到 1.1.0（config-version: 2）的迁移规则，
 * 以及"缺失配置项自动补全"。全部是纯函数，方便单元测试。
 */
public final class ConfigMigrator {
    public static final int CONFIG_VERSION = 2;

    private ConfigMigrator() {
    }

    /** 旧路径 → 新路径（值原样搬过去）。 */
    private static final Map<String, String> CONFIG_MOVES = new LinkedHashMap<>();
    static {
        CONFIG_MOVES.put("core.debug", "general.debug");
        CONFIG_MOVES.put("core.auto-complete", "general.auto-complete");
        CONFIG_MOVES.put("stats.bstats-enabled", "general.bstats");
        CONFIG_MOVES.put("core.presence-reconcile-interval", "presence.check-interval");
        CONFIG_MOVES.put("reset.time", "daily-reset.time");
        CONFIG_MOVES.put("server-limits.total-exp-daily", "server-daily-limit.exp");
        CONFIG_MOVES.put("server-limits.total-money-daily", "server-daily-limit.money");
        CONFIG_MOVES.put("server-limits.total-point-daily", "server-daily-limit.points");
        CONFIG_MOVES.put("display.update-interval", "display.update-interval");
        CONFIG_MOVES.put("display.title.enabled", "display.title.enabled");
        CONFIG_MOVES.put("display.title.fade-in", "display.title.fade-in");
        CONFIG_MOVES.put("display.title.stay", "display.title.stay");
        CONFIG_MOVES.put("display.title.fade-out", "display.title.fade-out");
        CONFIG_MOVES.put("display.bossbar.enabled", "display.bossbar.enabled");
        CONFIG_MOVES.put("display.bossbar.style", "display.bossbar.style");
        CONFIG_MOVES.put("display.bossbar.dynamic-color", "display.bossbar.dynamic-color");
        CONFIG_MOVES.put("display.bossbar.hide-when-max", "display.bossbar.hide-when-full");
        CONFIG_MOVES.put("display.bossbar.hide-when-no-limit", "display.bossbar.hide-when-unlimited");
        CONFIG_MOVES.put("display.bossbar.exp.color", "display.bossbar.colors.exp");
        CONFIG_MOVES.put("display.bossbar.money.color", "display.bossbar.colors.money");
        CONFIG_MOVES.put("display.bossbar.point.color", "display.bossbar.colors.points");
        CONFIG_MOVES.put("display.actionbar.enabled", "display.actionbar-status");
        CONFIG_MOVES.put("security.enter-permission-check.enabled", "security.require-pool-permission");
        CONFIG_MOVES.put("security.teleport-intercept.mode", "security.teleport-intercept.mode");
        CONFIG_MOVES.put("security.teleport-intercept.ignored-causes", "security.teleport-intercept.ignored-causes");
        CONFIG_MOVES.put("security.teleport-intercept.bypass-permission", "security.teleport-intercept.bypass-permission");
        CONFIG_MOVES.put("security.ip-limit.enabled", "security.ip-limit.enabled");
        CONFIG_MOVES.put("security.ip-limit.mode", "security.ip-limit.mode");
        CONFIG_MOVES.put("security.ip-limit.max-per-ip", "security.ip-limit.max-per-ip");
        CONFIG_MOVES.put("security.ip-limit.bypass-permission", "security.ip-limit.bypass-permission");
        CONFIG_MOVES.put("storage.type", "storage.type");
        CONFIG_MOVES.put("storage.prefix", "storage.table-prefix");
        CONFIG_MOVES.put("storage.mysql.host", "storage.mysql.host");
        CONFIG_MOVES.put("storage.mysql.port", "storage.mysql.port");
        CONFIG_MOVES.put("storage.mysql.database", "storage.mysql.database");
        CONFIG_MOVES.put("storage.mysql.username", "storage.mysql.username");
        CONFIG_MOVES.put("storage.mysql.password", "storage.mysql.password");
        CONFIG_MOVES.put("storage.mysql.useSSL", "storage.mysql.use-ssl");
        CONFIG_MOVES.put("storage.mysql.useConnectionPool", "storage.mysql.pool.enabled");
        CONFIG_MOVES.put("storage.mysql.pool-size", "storage.mysql.pool.max-size");
        CONFIG_MOVES.put("storage.mysql.pool-min-idle", "storage.mysql.pool.min-idle");
        CONFIG_MOVES.put("storage.mysql.connection-timeout", "storage.mysql.pool.connection-timeout");
        CONFIG_MOVES.put("storage.mysql.idle-timeout", "storage.mysql.pool.idle-timeout");
        CONFIG_MOVES.put("storage.mysql.max-lifetime", "storage.mysql.pool.max-lifetime");
        CONFIG_MOVES.put("libraries.download.connect-timeout-ms", "storage.library-download.connect-timeout-ms");
        CONFIG_MOVES.put("libraries.download.read-timeout-ms", "storage.library-download.read-timeout-ms");
        CONFIG_MOVES.put("libraries.download.repositories", "storage.library-download.mirrors");
    }

    /**
     * 旧 config.yml 里的文字类配置 → 新 messages.yml 的键。
     * 只有被服主改过（不等于旧默认值）的文字才会搬过去。
     */
    private static final Map<String, String[]> CONFIG_TEXT_MOVES = new LinkedHashMap<>();
    static {
        CONFIG_TEXT_MOVES.put("display.bossbar.exp.title", new String[]{"bossbar.exp",
                "&#87CEEB【{pool_name}】 &#B0E0E6经验: &#ADD8E6{pond_today_exp}/&#87CEEB{pond_exp_max}"});
        CONFIG_TEXT_MOVES.put("display.bossbar.money.title", new String[]{"bossbar.money",
                "&#87CEEB【{pool_name}】 &#B0E0E6金币: &#ADD8E6{pond_today_money}/&#87CEEB{pond_money_max}"});
        CONFIG_TEXT_MOVES.put("display.bossbar.point.title", new String[]{"bossbar.points",
                "&#87CEEB【{pool_name}】 &#B0E0E6点券: &#ADD8E6{pond_today_point}/&#87CEEB{pond_point_max}"});
        CONFIG_TEXT_MOVES.put("display.actionbar.format", new String[]{"actionbar.status",
                "&#B0E0E6【{pool_name}】 &#87CEEB+{exp} 经验 &#ADD8E6| &#87CEEB+{money} 金币"});
        CONFIG_TEXT_MOVES.put("display.title.enter-title", new String[]{"title.enter",
                "&#87CEEB欢迎来到 &#B0E0E6{pool_name}"});
        CONFIG_TEXT_MOVES.put("display.title.enter-subtitle", new String[]{"title.enter-subtitle",
                "&#ADD8E6享受您的挂机时光~"});
        CONFIG_TEXT_MOVES.put("display.title.leave-title", new String[]{"title.leave", "&#87CEEB感谢光临"});
        CONFIG_TEXT_MOVES.put("display.title.leave-subtitle", new String[]{"title.leave-subtitle",
                "&#ADD8E6期待下次再见~"});
        CONFIG_TEXT_MOVES.put("security.ip-limit.message", new String[]{"pond.ip-limited",
                "&#6CA6CD检测到同IP已有其他角色在挂机池中，已阻止进入！"});
    }

    /** 旧 messages.yml 键 → 新键（同样只搬改过的）。 */
    private static final Map<String, String[]> MESSAGE_MOVES = new LinkedHashMap<>();
    static {
        MESSAGE_MOVES.put("player.no-permission", new String[]{"pond.no-permission",
                "&#6CA6CD你没有权限进入这个挂机池！"});
        MESSAGE_MOVES.put("player.teleport-intercept", new String[]{"teleport.blocked",
                "&#6CA6CD不能直接传送到挂机池区域！&#ADD8E6请步行进入挂机池~"});
        MESSAGE_MOVES.put("player.teleport-redirect", new String[]{"teleport.redirected",
                "&#87CEEB已将您传送至挂机池入口，&#ADD8E6请步行进入挂机池~"});
        MESSAGE_MOVES.put("player.total-exp-limit", new String[]{"limit.server-exp",
                "&#6CA6CD(｡･ω･｡) 你今天的经验已达服务器每日总上限~"});
        MESSAGE_MOVES.put("player.total-money-limit", new String[]{"limit.server-money",
                "&#6CA6CD(｡･ω･｡) 你今天的金币已达服务器每日总上限~"});
        MESSAGE_MOVES.put("player.total-point-limit", new String[]{"limit.server-points",
                "&#6CA6CD(｡･ω･｡) 你今天的点券已达服务器每日总上限~"});
        MESSAGE_MOVES.put("player.item-limit", new String[]{"limit.items",
                "&#87CEEB你今天在 &#B0E0E6%pool_name% &#87CEEB挂机池的物品奖励次数已达上限~"});
        MESSAGE_MOVES.put("player.item-inventory-full", new String[]{"reward.inventory-full",
                "&#6CA6CD背包空间不足，未能领取 &#ADD8E6%item_name% x%amount%&#6CA6CD。"});
    }

    /**
     * 同一配置版本内调整过的默认文字：键 → 以前版本的默认值。
     * 服主没改过（仍等于旧默认值）的会换成新默认文字，改过的保持不动。
     */
    public static final Map<String, List<String>> REVISED_MESSAGE_DEFAULTS = new LinkedHashMap<>();
    static {
        // 1.1.0 → 1.1.1：BossBar 标题加入 {scope}（本池/全服）
        REVISED_MESSAGE_DEFAULTS.put("bossbar.exp", List.of(
                "<exp>经验</exp> <white>{today}</white><gray>/{max}</gray>  <dark_gray>|</dark_gray>  <muted>{next}后发放"));
        REVISED_MESSAGE_DEFAULTS.put("bossbar.money", List.of(
                "<money>金币</money> <white>{today}</white><gray>/{max}</gray>  <dark_gray>|</dark_gray>  <muted>{next}后发放"));
        REVISED_MESSAGE_DEFAULTS.put("bossbar.points", List.of(
                "<points>点券</points> <white>{today}</white><gray>/{max}</gray>  <dark_gray>|</dark_gray>  <muted>{next}后发放"));
        REVISED_MESSAGE_DEFAULTS.put("bossbar.combined-exp", List.of(
                "<exp>经验</exp> <white>{today}</white><gray>/{max}"));
        REVISED_MESSAGE_DEFAULTS.put("bossbar.combined-money", List.of(
                "<money>金币</money> <white>{today}</white><gray>/{max}"));
        REVISED_MESSAGE_DEFAULTS.put("bossbar.combined-points", List.of(
                "<points>点券</points> <white>{today}</white><gray>/{max}"));
        // 1.1.0 → 1.1.1：/yafk tp 的提示改为显示实际需要的权限
        REVISED_MESSAGE_DEFAULTS.put("command.tp.no-access", List.of(
                "<error>你没有进入 <accent>{pool_name}</accent><error> 的权限。<muted>需要 yiyunafkpond.pool.{id} 或 yiyunafkpond.bypass.teleport"));
    }

    /**
     * 把仍等于旧默认值的文字换成 defaults 中的新默认值。
     *
     * @return 是否有改动
     */
    public static boolean refreshUnchangedDefaults(ConfigurationSection target, ConfigurationSection defaults,
                                                   Map<String, List<String>> previousDefaults) {
        boolean changed = false;
        for (Map.Entry<String, List<String>> entry : previousDefaults.entrySet()) {
            String key = entry.getKey();
            String current = target.getString(key);
            String fresh = defaults.getString(key);
            if (current == null || fresh == null || current.equals(fresh)) continue;
            if (entry.getValue().contains(current)) {
                target.set(key, fresh);
                changed = true;
            }
        }
        return changed;
    }

    public static int versionOf(ConfigurationSection config) {
        return config.getInt("config-version", 1);
    }

    /**
     * 把旧 config.yml 的值写进新模板。
     *
     * @param old           旧配置
     * @param fresh         新模板（带注释），会被直接修改
     * @param textOverrides 输出：需要写进 messages.yml 的自定义文字
     */
    public static void migrateConfig(ConfigurationSection old, ConfigurationSection fresh,
                                     Map<String, String> textOverrides) {
        for (Map.Entry<String, String> move : CONFIG_MOVES.entrySet()) {
            if (old.contains(move.getKey()) && !old.isConfigurationSection(move.getKey())) {
                fresh.set(move.getValue(), old.get(move.getKey()));
            }
        }

        // 旧版 teleport-intercept.enabled 布尔值 → mode
        if (!old.contains("security.teleport-intercept.mode")
                && old.contains("security.teleport-intercept.enabled")) {
            fresh.set("security.teleport-intercept.mode",
                    old.getBoolean("security.teleport-intercept.enabled") ? "all" : "off");
        }

        // 下坐骑是修复"坐椅子被判离开"的一部分，旧列表里没有就补上
        if (fresh.isList("security.teleport-intercept.ignored-causes")) {
            List<String> causes = new ArrayList<>(fresh.getStringList("security.teleport-intercept.ignored-causes"));
            if (causes.stream().noneMatch("DISMOUNT"::equalsIgnoreCase)) {
                causes.add("DISMOUNT");
                fresh.set("security.teleport-intercept.ignored-causes", causes);
            }
        }

        // 旧版 player-message-mode 统一控制所有玩家消息
        String messageMode = old.getString("display.player-message-mode");
        if ("actionbar".equalsIgnoreCase(messageMode)) {
            fresh.set("display.notify.enter-leave", "actionbar");
            fresh.set("display.notify.limits", "actionbar");
        }

        for (Map.Entry<String, String[]> move : CONFIG_TEXT_MOVES.entrySet()) {
            String value = old.getString(move.getKey());
            if (value != null && !value.equals(move.getValue()[1])) {
                textOverrides.put(move.getValue()[0], value);
            }
        }

        fresh.set("config-version", CONFIG_VERSION);
    }

    /** 把旧 messages.yml 中改过的文字写进新模板。 */
    public static void migrateMessages(ConfigurationSection old, ConfigurationSection fresh) {
        for (Map.Entry<String, String[]> move : MESSAGE_MOVES.entrySet()) {
            String value = old.getString(move.getKey());
            if (value != null && !value.equals(move.getValue()[1])) {
                fresh.set(move.getValue()[0], convertPercentPlaceholders(value));
            }
        }
        fresh.set("config-version", CONFIG_VERSION);
    }

    /** 旧消息用 %item_name% 风格，新消息统一为 {item} 风格。 */
    static String convertPercentPlaceholders(String value) {
        return value.replace("%item_name%", "{item}")
                .replace("%amount%", "{amount}")
                .replace("%pool_name%", "{pool_name}")
                .replace("%pool_id%", "{pool_id}")
                .replace("%reward_id%", "{reward_id}");
    }

    /**
     * 把 defaults 中有、target 中缺失的配置项补进 target，注释一并复制。
     *
     * @return 是否有改动
     */
    public static boolean complete(YamlConfiguration target, YamlConfiguration defaults, Set<String> skipPrefixes) {
        boolean changed = false;
        for (String path : defaults.getKeys(true)) {
            if (skipPrefixes.stream().anyMatch(path::startsWith)) continue;
            if (target.contains(path, true)) continue;
            if (hasScalarAncestor(target, path)) {
                // 服主把上层某一节写成了单个值，不要强行改结构
                continue;
            }
            if (defaults.isConfigurationSection(path)) {
                target.createSection(path);
            } else {
                target.set(path, defaults.get(path));
            }
            target.setComments(path, defaults.getComments(path));
            target.setInlineComments(path, defaults.getInlineComments(path));
            changed = true;
        }
        return changed;
    }

    private static boolean hasScalarAncestor(YamlConfiguration target, String path) {
        int index = path.indexOf('.');
        while (index > 0) {
            String ancestor = path.substring(0, index);
            if (target.contains(ancestor, true) && !target.isConfigurationSection(ancestor)) return true;
            index = path.indexOf('.', index + 1);
        }
        return false;
    }
}
