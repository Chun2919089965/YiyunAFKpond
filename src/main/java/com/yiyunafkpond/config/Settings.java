package com.yiyunafkpond.config;

import com.yiyunafkpond.security.SecurityManager.InterceptMode;
import com.yiyunafkpond.util.DailyClock;
import com.yiyunafkpond.util.DurationParser;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * config.yml 的强类型视图。每次加载/热重载时整体重建，
 * 各模块只读这里的字段，非法值在这里统一校验并给出带路径的提示。
 */
public final class Settings {

    public enum NotifyChannel {
        CHAT, ACTIONBAR, OFF;

        static NotifyChannel parse(String raw, NotifyChannel fallback) {
            if (raw == null) return fallback;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "chat" -> CHAT;
                case "actionbar", "action-bar", "action_bar" -> ACTIONBAR;
                case "off", "none", "false", "disabled" -> OFF;
                default -> null;
            };
        }
    }

    public enum BossbarMode { SEPARATE, COMBINED }

    /**
     * 全服每日上限（server-daily-limit）。
     * <ul>
     *     <li>{@code disabled} 为 true：全服都不发这种奖励（配置写 off）</li>
     *     <li>{@code max > 0}：一个玩家在所有池里加起来每天最多获得多少</li>
     *     <li>其余情况（0 或负数）：不限</li>
     * </ul>
     */
    public record ServerLimit(boolean disabled, double max) {
        public static final ServerLimit UNLIMITED = new ServerLimit(false, 0);
        public static final ServerLimit DISABLED = new ServerLimit(true, 0);

        /** 是否有生效的数值上限。 */
        public boolean limited() {
            return !disabled && max > 0;
        }
    }

    /** 音效配置："音效名:音量:音调"。 */
    public record SoundSpec(String key, float volume, float pitch) {
        static SoundSpec parse(String raw) {
            if (raw == null || raw.isBlank()) return null;
            String[] parts = raw.trim().split(":");
            String key = parts[0].toLowerCase(Locale.ROOT);
            int index = 1;
            // 允许写 minecraft:block.note_block.chime:1:1
            if (parts.length > 1 && !isNumber(parts[1])) {
                key = parts[0] + ":" + parts[1];
                index = 2;
            }
            float volume = parts.length > index ? Float.parseFloat(parts[index]) : 1.0f;
            float pitch = parts.length > index + 1 ? Float.parseFloat(parts[index + 1]) : 1.0f;
            return new SoundSpec(key.toLowerCase(Locale.ROOT), volume, pitch);
        }

        private static boolean isNumber(String value) {
            try {
                Float.parseFloat(value);
                return true;
            } catch (NumberFormatException e) {
                return false;
            }
        }
    }

    private static final List<String> DEFAULT_IGNORED_CAUSES =
            List.of("ENDER_PEARL", "CHORUS_FRUIT", "SPECTATE", "EXIT_BED", "DISMOUNT");

    private final List<String> warnings = new ArrayList<>();

    // general
    public final boolean debug;
    public final boolean autoComplete;
    public final boolean bstats;

    // presence
    public final long checkIntervalTicks;
    public final double seatTolerance;
    public final long leaveGraceSeconds;

    // daily
    public final LocalTime resetTime;
    public final ServerLimit serverExp;
    public final ServerLimit serverMoney;
    public final ServerLimit serverPoints;

    // display
    public final NotifyChannel rewardChannel;
    public final NotifyChannel enterLeaveChannel;
    public final NotifyChannel limitChannel;
    public final boolean titleEnabled;
    public final int titleFadeIn;
    public final int titleStay;
    public final int titleFadeOut;
    public final SoundSpec enterSound;
    public final SoundSpec leaveSound;
    public final SoundSpec rewardSound;
    public final boolean bossbarEnabled;
    public final BossbarMode bossbarMode;
    public final BossBar.Overlay bossbarStyle;
    public final boolean bossbarDynamicColor;
    public final boolean bossbarHideWhenFull;
    public final boolean bossbarHideWhenUnlimited;
    public final BossBar.Color expBarColor;
    public final BossBar.Color moneyBarColor;
    public final BossBar.Color pointBarColor;
    public final boolean actionbarStatus;
    public final long uiUpdateTicks;

    // security
    public final boolean requirePoolPermission;
    public final InterceptMode interceptMode;
    public final Set<TeleportCause> ignoredCauses;
    public final String teleportBypassPermission;
    public final boolean ipLimitEnabled;
    public final boolean ipLimitPerPool;
    public final int maxPerIp;
    public final String ipBypassPermission;

    public Settings(FileConfiguration c) {
        debug = c.getBoolean("general.debug", false);
        autoComplete = c.getBoolean("general.auto-complete", true);
        bstats = c.getBoolean("general.bstats", true);

        checkIntervalTicks = Math.max(1L, seconds(c, "presence.check-interval", 1L)) * 20L;
        double tolerance = c.getDouble("presence.seat-tolerance", 1.0);
        if (tolerance < 0 || tolerance > 3) {
            warn("presence.seat-tolerance", tolerance, "应在 0 到 3 之间", "1.0");
            tolerance = 1.0;
        }
        seatTolerance = tolerance;
        leaveGraceSeconds = Math.max(0L, seconds(c, "presence.leave-grace", 2L));

        String rawReset = c.getString("daily-reset.time", "00:00");
        LocalTime parsedReset = DailyClock.parseResetTime(rawReset);
        if (parsedReset == null) {
            warn("daily-reset.time", rawReset, "格式应为 HH:mm", "00:00");
            parsedReset = LocalTime.MIDNIGHT;
        }
        resetTime = parsedReset;
        serverExp = serverLimit(c, "server-daily-limit.exp", true);
        serverMoney = serverLimit(c, "server-daily-limit.money", false);
        serverPoints = serverLimit(c, "server-daily-limit.points", true);

        rewardChannel = channel(c, "display.notify.rewards", NotifyChannel.ACTIONBAR);
        enterLeaveChannel = channel(c, "display.notify.enter-leave", NotifyChannel.CHAT);
        limitChannel = channel(c, "display.notify.limits", NotifyChannel.CHAT);

        titleEnabled = c.getBoolean("display.title.enabled", true);
        titleFadeIn = Math.max(0, c.getInt("display.title.fade-in", 10));
        titleStay = Math.max(0, c.getInt("display.title.stay", 40));
        titleFadeOut = Math.max(0, c.getInt("display.title.fade-out", 10));

        enterSound = sound(c, "display.sounds.enter");
        leaveSound = sound(c, "display.sounds.leave");
        rewardSound = sound(c, "display.sounds.reward");

        bossbarEnabled = c.getBoolean("display.bossbar.enabled", true);
        String mode = c.getString("display.bossbar.mode", "separate");
        if ("combined".equalsIgnoreCase(mode)) {
            bossbarMode = BossbarMode.COMBINED;
        } else {
            if (!"separate".equalsIgnoreCase(mode)) {
                warn("display.bossbar.mode", mode, "只能是 separate 或 combined", "separate");
            }
            bossbarMode = BossbarMode.SEPARATE;
        }
        bossbarStyle = enumValue(c, "display.bossbar.style", BossBar.Overlay.class, BossBar.Overlay.NOTCHED_20);
        bossbarDynamicColor = c.getBoolean("display.bossbar.dynamic-color", true);
        bossbarHideWhenFull = c.getBoolean("display.bossbar.hide-when-full", true);
        bossbarHideWhenUnlimited = c.getBoolean("display.bossbar.hide-when-unlimited", false);
        expBarColor = enumValue(c, "display.bossbar.colors.exp", BossBar.Color.class, BossBar.Color.GREEN);
        moneyBarColor = enumValue(c, "display.bossbar.colors.money", BossBar.Color.class, BossBar.Color.YELLOW);
        pointBarColor = enumValue(c, "display.bossbar.colors.points", BossBar.Color.class, BossBar.Color.PURPLE);
        actionbarStatus = c.getBoolean("display.actionbar-status", false);
        uiUpdateTicks = Math.max(1L, seconds(c, "display.update-interval", 1L)) * 20L;

        requirePoolPermission = c.getBoolean("security.require-pool-permission", false);
        String rawMode = c.getString("security.teleport-intercept.mode", "restricted");
        InterceptMode parsedMode;
        try {
            parsedMode = InterceptMode.valueOf(rawMode.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            warn("security.teleport-intercept.mode", rawMode, "可选 restricted / all / redirect / off", "restricted");
            parsedMode = InterceptMode.RESTRICTED;
        }
        interceptMode = parsedMode;
        List<String> causes = c.isList("security.teleport-intercept.ignored-causes")
                ? c.getStringList("security.teleport-intercept.ignored-causes")
                : DEFAULT_IGNORED_CAUSES;
        Set<TeleportCause> parsedCauses = EnumSet.noneOf(TeleportCause.class);
        for (String cause : causes) {
            if (cause == null || cause.isBlank()) continue;
            try {
                parsedCauses.add(TeleportCause.valueOf(cause.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                warnings.add("config.yml → security.teleport-intercept.ignored-causes: 当前服务端没有传送原因 "
                        + cause + "，已忽略");
            }
        }
        ignoredCauses = Collections.unmodifiableSet(parsedCauses);
        teleportBypassPermission = c.getString("security.teleport-intercept.bypass-permission",
                "yiyunafkpond.bypass.teleport");

        ipLimitEnabled = c.getBoolean("security.ip-limit.enabled", false);
        String ipMode = c.getString("security.ip-limit.mode", "global");
        ipLimitPerPool = "per-pool".equalsIgnoreCase(ipMode);
        if (!ipLimitPerPool && !"global".equalsIgnoreCase(ipMode)) {
            warn("security.ip-limit.mode", ipMode, "只能是 global 或 per-pool", "global");
        }
        maxPerIp = Math.max(1, c.getInt("security.ip-limit.max-per-ip", 1));
        ipBypassPermission = c.getString("security.ip-limit.bypass-permission", "yiyunafkpond.bypass.ip");
    }

    public List<String> getWarnings() {
        return Collections.unmodifiableList(warnings);
    }

    private long seconds(FileConfiguration c, String path, long fallback) {
        Object raw = c.get(path);
        if (raw == null) return fallback;
        try {
            return DurationParser.parseSeconds(raw);
        } catch (IllegalArgumentException e) {
            warn(path, raw, "不是有效的时长", DurationParser.formatConfig(fallback));
            return fallback;
        }
    }

    /**
     * 解析全服上限：数字 = 上限，0 或负数 = 不限，off = 全服禁用。
     * YAML 会把不带引号的 off / no / false 读成布尔值 false，这里一并按"禁用"处理。
     */
    private ServerLimit serverLimit(FileConfiguration c, String path, boolean integer) {
        Object raw = c.get(path);
        if (raw == null) return ServerLimit.UNLIMITED;
        if (raw instanceof Boolean enabled) {
            return enabled ? ServerLimit.UNLIMITED : ServerLimit.DISABLED;
        }
        if (raw instanceof Number number) {
            return limitOf(path, raw, number.doubleValue(), integer);
        }
        String text = raw.toString().trim().toLowerCase(Locale.ROOT);
        switch (text) {
            case "off", "false", "no", "disabled", "disable", "关闭", "禁用" -> {
                return ServerLimit.DISABLED;
            }
            case "", "unlimited", "不限" -> {
                return ServerLimit.UNLIMITED;
            }
            default -> {
                try {
                    return limitOf(path, raw, Double.parseDouble(text), integer);
                } catch (NumberFormatException e) {
                    warn(path, raw, "应为数字（0 = 不限）或 off（全服禁用）", "0（不限）");
                    return ServerLimit.UNLIMITED;
                }
            }
        }
    }

    private ServerLimit limitOf(String path, Object raw, double value, boolean integer) {
        if (!Double.isFinite(value)) {
            warn(path, raw, "应为有限的数字", "0（不限）");
            return ServerLimit.UNLIMITED;
        }
        if (value <= 0) return ServerLimit.UNLIMITED;
        return new ServerLimit(false, integer ? Math.floor(value) : value);
    }

    private NotifyChannel channel(FileConfiguration c, String path, NotifyChannel fallback) {
        String raw = c.getString(path);
        NotifyChannel parsed = NotifyChannel.parse(raw, fallback);
        if (parsed == null) {
            warn(path, raw, "可选 chat / actionbar / off", fallback.name().toLowerCase(Locale.ROOT));
            return fallback;
        }
        return parsed;
    }

    private SoundSpec sound(FileConfiguration c, String path) {
        String raw = c.getString(path, "");
        try {
            return SoundSpec.parse(raw);
        } catch (NumberFormatException e) {
            warn(path, raw, "格式应为 音效名:音量:音调", "不播放");
            return null;
        }
    }

    private <E extends Enum<E>> E enumValue(FileConfiguration c, String path, Class<E> type, E fallback) {
        String raw = c.getString(path);
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            warn(path, raw, "不是可用的选项", fallback.name());
            return fallback;
        }
    }

    private void warn(String path, Object value, String reason, String fallback) {
        warnings.add("config.yml → " + path + " = " + value + "：" + reason + "，已使用 " + fallback);
    }
}
