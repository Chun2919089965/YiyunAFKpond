package com.yiyunafkpond.ui;

import com.tcoded.folialib.wrapper.task.WrappedTask;
import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.config.Settings;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.reward.RewardManager;
import com.yiyunafkpond.reward.RewardSession.Kind;
import com.yiyunafkpond.util.ColorUtil;
import com.yiyunafkpond.util.DurationParser;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 玩家看到的一切：BossBar、动作栏、标题、音效和各类提示的投递。
 */
public class UIManager {
    /** 奖励提示在动作栏停留的时间，期间不显示常驻状态。 */
    private static final long REWARD_ACTIONBAR_HOLD_MS = 3000L;

    private enum BarType { EXP, MONEY, POINT, COMBINED }

    private final YiyunAFKpond plugin;
    private final Map<UUID, EnumMap<BarType, BossBar>> playerBossBars = new ConcurrentHashMap<>();
    private final Set<UUID> registered = ConcurrentHashMap.newKeySet();
    private final Set<UUID> dirtyPlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> actionbarHoldUntil = new ConcurrentHashMap<>();
    private WrappedTask updateTask;

    public UIManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
    }

    private Settings settings() {
        return plugin.getConfigManager().getSettings();
    }

    private LanguageManager lang() {
        return plugin.getLanguageManager();
    }

    // ==================== 生命周期 ====================

    public void loadConfig() {
        // 配置统一在 Settings 中读取
    }

    public void start() {
        if (updateTask != null) updateTask.cancel();
        updateTask = plugin.getSchedulerManager().getAdapter()
                .runSyncRepeating(this::updateUI, 1L, settings().uiUpdateTicks);
    }

    public void stop() {
        if (updateTask != null) {
            updateTask.cancel();
            updateTask = null;
        }
        for (UUID uuid : new HashSet<>(playerBossBars.keySet())) {
            removeAllBossBars(uuid);
        }
        registered.clear();
        dirtyPlayers.clear();
        actionbarHoldUntil.clear();
    }

    public void reload() {
        for (UUID uuid : new HashSet<>(playerBossBars.keySet())) {
            removeAllBossBars(uuid);
        }
        dirtyPlayers.addAll(registered);
        start();
    }

    // ==================== 注册 ====================

    public void markDirty(Player player) {
        dirtyPlayers.add(player.getUniqueId());
    }

    public void markDirty(UUID playerId) {
        dirtyPlayers.add(playerId);
    }

    public void registerPlayerForUpdate(Player player) {
        registered.add(player.getUniqueId());
        // 进池通常发生在移动事件里，此时玩家坐标还是移动前的位置，立刻刷新会被位置复核挡掉；
        // 下一 tick 再刷新，BossBar 马上出现，不用等下一轮定时刷新
        plugin.getSchedulerManager().getAdapter().runAtEntityLater(player, () -> updatePlayerUI(player), 1L);
    }

    /** 玩家当前显示着几条本插件的 BossBar（调试与测试用）。 */
    public int getBossBarCount(UUID uuid) {
        EnumMap<BarType, BossBar> bars = playerBossBars.get(uuid);
        return bars == null ? 0 : bars.size();
    }

    public void unregisterPlayerForUpdate(Player player) {
        registered.remove(player.getUniqueId());
        dirtyPlayers.remove(player.getUniqueId());
        removeAllBossBars(player.getUniqueId());
    }

    public void onPlayerQuit(Player player) {
        UUID uuid = player.getUniqueId();
        registered.remove(uuid);
        dirtyPlayers.remove(uuid);
        actionbarHoldUntil.remove(uuid);
        playerBossBars.remove(uuid);
    }

    public void updateUI() {
        if (!plugin.isEnabled()) return;
        Set<UUID> targets = new HashSet<>(registered);
        targets.addAll(dirtyPlayers);
        dirtyPlayers.clear();
        for (UUID uuid : targets) {
            Player player = plugin.getServer().getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                registered.remove(uuid);
                playerBossBars.remove(uuid);
                continue;
            }
            plugin.getSchedulerManager().getAdapter().runForEntity(player, () -> updatePlayerUI(player));
        }
    }

    private void updatePlayerUI(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(uuid);
        Pond pond = data != null && data.isAfk() ? plugin.getPondManager().getPond(data.getCurrentPondId()) : null;
        if (pond == null || !registered.contains(uuid)) {
            removeAllBossBars(uuid);
            return;
        }
        // 只做显示层面的防御：瞬时位置不在池内时先隐藏，状态由 PlayerListener 修正
        if (!pond.isEnabled() || !plugin.getPondManager().isPlayerInside(player, pond)) {
            removeAllBossBars(uuid);
            return;
        }

        Settings settings = settings();
        if (settings.bossbarEnabled) {
            if (settings.bossbarMode == Settings.BossbarMode.COMBINED) {
                updateCombinedBar(player, pond, data);
            } else {
                updateSeparateBars(player, pond, data);
            }
        } else {
            removeAllBossBars(uuid);
        }

        if (settings.actionbarStatus) {
            long holdUntil = actionbarHoldUntil.getOrDefault(uuid, 0L);
            if (System.currentTimeMillis() >= holdUntil) {
                player.sendActionBar(lang().component("actionbar.status", placeholders(player, pond, data)));
            }
        }
    }

    // ==================== BossBar ====================

    private static final List<Kind> BAR_KINDS = List.of(Kind.EXP, Kind.MONEY, Kind.POINTS);

    /**
     * 一条奖励的显示内容。
     *
     * @param countdown 两个上限都没有，进度表示"距离下次发放"
     */
    private record BarState(double progress, boolean countdown, String today, String max, String scope) {
    }

    /**
     * 计算某种奖励该怎么显示；返回 null 表示不显示。
     * <ul>
     *     <li>池里没开启、全服已禁用、玩家拿不到（缺少 Vault/PlayerPoints 或对应权限）：不显示</li>
     *     <li>本池/全服有上限：按剩余更少的那个显示进度，领满后按 hide-when-full 隐藏</li>
     *     <li>都不限：hide-when-unlimited 为 false 时显示距离下次发放的进度</li>
     * </ul>
     */
    private BarState evaluate(Player player, Pond pond, PlayerData data, Kind kind) {
        RewardManager rewards = plugin.getRewardManager();
        if (rewards == null || rewards.effectiveInterval(pond, kind) <= 0) return null;
        if (!canReceive(player, kind)) return null;

        String id = pond.getId();
        double pondToday;
        double pondMax;
        double serverToday;
        switch (kind) {
            case EXP -> {
                pondToday = data.getDailyExpByPool(id);
                pondMax = pond.getExpMaxDaily();
                serverToday = data.getTodayExp();
            }
            case MONEY -> {
                pondToday = data.getDailyMoneyByPool(id);
                pondMax = pond.getMoneyMaxDaily();
                serverToday = data.getTodayMoney();
            }
            case POINTS -> {
                pondToday = data.getDailyPointByPool(id);
                pondMax = pond.getPointMaxDaily();
                serverToday = data.getTodayPoint();
            }
            default -> {
                return null;
            }
        }

        Settings settings = settings();
        boolean decimal = kind == Kind.MONEY;
        LimitView limit = LimitView.pick(pondToday, pondMax, serverToday, rewards.serverLimit(kind).max());
        if (limit != null) {
            if (limit.full() && settings.bossbarHideWhenFull) return null;
            String scopeKey = limit.scope() == LimitView.Scope.SERVER ? "bossbar.scope-server" : "bossbar.scope-pond";
            return new BarState(limit.progress(), false, amountText(limit.today(), decimal),
                    limitText(limit.max(), decimal), lang().raw(scopeKey));
        }
        if (settings.bossbarHideWhenUnlimited) return null;
        double progress = Math.max(0.0, rewards.getCycleProgress(player.getUniqueId(), kind));
        return new BarState(progress, true, amountText(pondToday, decimal),
                lang().raw("common.unlimited"), lang().raw("bossbar.scope-unlimited"));
    }

    /** 玩家实际拿得到这种奖励：金币需要 Vault 经济和 yiyunafkpond.reward.money 权限，点券同理。 */
    private boolean canReceive(Player player, Kind kind) {
        return switch (kind) {
            case EXP -> true;
            case MONEY -> plugin.getHookManager().isVaultPresent()
                    && player.hasPermission("yiyunafkpond.reward.money");
            case POINTS -> plugin.getHookManager().isPlayerPointsPresent()
                    && player.hasPermission("yiyunafkpond.reward.point");
            default -> false;
        };
    }

    private void updateSeparateBars(Player player, Pond pond, PlayerData data) {
        UUID uuid = player.getUniqueId();
        Object[] common = placeholders(player, pond, data);
        for (Kind kind : BAR_KINDS) {
            BarType type = barType(kind);
            BarState state = evaluate(player, pond, data, kind);
            if (state == null) {
                hideBar(uuid, type);
                continue;
            }
            Component title = lang().component(titleKey(kind), concat(common, new Object[]{
                    "today", state.today(), "max", state.max(), "scope", state.scope(),
                    "next", nextText(player, kind)}));
            showBar(player, type, title, (float) state.progress(), barColor(state, staticColor(kind)));
        }
        hideBar(uuid, BarType.COMBINED);
    }

    private void updateCombinedBar(Player player, Pond pond, PlayerData data) {
        UUID uuid = player.getUniqueId();
        hideBar(uuid, BarType.EXP);
        hideBar(uuid, BarType.MONEY);
        hideBar(uuid, BarType.POINT);

        List<Component> parts = new ArrayList<>();
        BarState shown = null;
        for (Kind kind : BAR_KINDS) {
            BarState state = evaluate(player, pond, data, kind);
            if (state == null) continue;
            parts.add(lang().component("bossbar.combined-" + kindKey(kind),
                    "today", state.today(), "max", state.max(), "scope", state.scope()));
            // 合并后的进度：有上限的部分里最接近领满的；全都不限时取最快要发放的
            if (shown == null || (shown.countdown() && !state.countdown())
                    || (shown.countdown() == state.countdown() && state.progress() > shown.progress())) {
                shown = state;
            }
        }
        if (shown == null) {
            hideBar(uuid, BarType.COMBINED);
            return;
        }
        Component joined = Component.join(JoinConfiguration.separator(lang().component("bossbar.combined-separator")), parts);
        Component title = lang().component("bossbar.combined", placeholders(player, pond, data))
                .replaceText(builder -> builder.matchLiteral("{parts}").once().replacement(joined));
        showBar(player, BarType.COMBINED, title, (float) shown.progress(), barColor(shown, settings().expBarColor));
    }

    private BossBar.Color barColor(BarState state, BossBar.Color staticColor) {
        // 倒计时进度不是"离上限多近"，不套用蓝→红的动态颜色
        if (state.countdown() || !settings().bossbarDynamicColor) return staticColor;
        return ColorUtil.getBossBarColorByProgress(state.progress());
    }

    private BossBar.Color staticColor(Kind kind) {
        Settings settings = settings();
        return switch (kind) {
            case MONEY -> settings.moneyBarColor;
            case POINTS -> settings.pointBarColor;
            default -> settings.expBarColor;
        };
    }

    private static BarType barType(Kind kind) {
        return switch (kind) {
            case MONEY -> BarType.MONEY;
            case POINTS -> BarType.POINT;
            default -> BarType.EXP;
        };
    }

    private static String kindKey(Kind kind) {
        return switch (kind) {
            case MONEY -> "money";
            case POINTS -> "points";
            default -> "exp";
        };
    }

    private static String titleKey(Kind kind) {
        return "bossbar." + kindKey(kind);
    }

    private static String amountText(double value, boolean decimal) {
        return decimal ? RewardManager.formatMoney(value) : String.valueOf((long) value);
    }

    private void showBar(Player player, BarType type, Component title, float progress, BossBar.Color color) {
        EnumMap<BarType, BossBar> bars = playerBossBars.computeIfAbsent(player.getUniqueId(), k -> new EnumMap<>(BarType.class));
        BossBar bar = bars.get(type);
        BossBar.Overlay overlay = settings().bossbarStyle;
        if (bar == null) {
            bar = BossBar.bossBar(title, progress, color, overlay);
            bars.put(type, bar);
            player.showBossBar(bar);
        } else {
            bar.name(title);
            bar.progress(progress);
            bar.color(color);
            bar.overlay(overlay);
        }
    }

    private void hideBar(UUID uuid, BarType type) {
        EnumMap<BarType, BossBar> bars = playerBossBars.get(uuid);
        if (bars == null) return;
        BossBar bar = bars.remove(type);
        if (bar == null) return;
        Player player = plugin.getServer().getPlayer(uuid);
        if (player != null) player.hideBossBar(bar);
    }

    private void removeAllBossBars(UUID uuid) {
        EnumMap<BarType, BossBar> bars = playerBossBars.remove(uuid);
        if (bars == null) return;
        Player player = plugin.getServer().getPlayer(uuid);
        if (player == null) return;
        for (BossBar bar : bars.values()) {
            player.hideBossBar(bar);
        }
    }

    // ==================== 提示投递 ====================

    /** 按配置的显示位置发送一条提示（聊天栏带前缀）。 */
    public void notify(Player player, Settings.NotifyChannel channel, Component message) {
        if (player == null || message == null || channel == Settings.NotifyChannel.OFF) return;
        if (channel == Settings.NotifyChannel.ACTIONBAR) {
            player.sendActionBar(message);
            actionbarHoldUntil.put(player.getUniqueId(), System.currentTimeMillis() + REWARD_ACTIONBAR_HOLD_MS);
        } else {
            player.sendMessage(lang().withPrefix(message));
        }
    }

    /** 同一秒内获得的多种奖励合并成一行。 */
    public void notifyRewards(Player player, List<Component> parts) {
        if (parts == null || parts.isEmpty()) return;
        Settings settings = settings();
        Component joined = Component.join(JoinConfiguration.separator(lang().component("reward.separator")), parts);
        notify(player, settings.rewardChannel, joined);
        playSound(player, settings.rewardSound);
    }

    public void playSound(Player player, Settings.SoundSpec sound) {
        if (player == null || sound == null) return;
        try {
            player.playSound(player.getLocation(), sound.key(), sound.volume(), sound.pitch());
        } catch (Exception e) {
            plugin.debug("播放音效失败: " + sound.key() + " - " + e.getMessage());
        }
    }

    /** 进入/离开挂机池：提示文字、标题和音效。 */
    public void showEnter(Player player, Pond pond) {
        Settings settings = settings();
        notify(player, settings.enterLeaveChannel,
                lang().render(pond.getEnterMessage(), "pool_name", pond.getName(), "pool_id", pond.getId(),
                        "player", player.getName()));
        if (settings.titleEnabled) {
            showTitle(player, pond, "title.enter", "title.enter-subtitle");
        }
        playSound(player, settings.enterSound);
    }

    public void showLeave(Player player, Pond pond) {
        Settings settings = settings();
        notify(player, settings.enterLeaveChannel,
                lang().render(pond.getLeaveMessage(), "pool_name", pond.getName(), "pool_id", pond.getId(),
                        "player", player.getName()));
        if (settings.titleEnabled) {
            showTitle(player, pond, "title.leave", "title.leave-subtitle");
        }
        playSound(player, settings.leaveSound);
    }

    private void showTitle(Player player, Pond pond, String titleKey, String subtitleKey) {
        Settings settings = settings();
        Title.Times times = Title.Times.times(
                Duration.ofMillis(settings.titleFadeIn * 50L),
                Duration.ofMillis(settings.titleStay * 50L),
                Duration.ofMillis(settings.titleFadeOut * 50L));
        player.showTitle(Title.title(
                lang().component(titleKey, "pool_name", pond.getName(), "pool_id", pond.getId()),
                lang().component(subtitleKey, "pool_name", pond.getName(), "pool_id", pond.getId()),
                times));
    }

    // ==================== 占位符 ====================

    private Object[] placeholders(Player player, Pond pond, PlayerData data) {
        String id = pond.getId();
        long nextAny = plugin.getRewardManager().getSecondsUntilNextReward(player.getUniqueId());
        return new Object[]{
                "pool_name", pond.getName(), "pool_id", id,
                "player", player.getName(),
                "online_players", plugin.getPondManager().getTrackedPlayerCount(id),
                "next", nextAny > 0 ? DurationParser.formatHuman(nextAny) : "-",
                "next_exp", nextText(player, Kind.EXP),
                "next_money", nextText(player, Kind.MONEY),
                "next_point", nextText(player, Kind.POINTS),
                "today_exp", data.getTodayExp(),
                "today_money", RewardManager.formatMoney(data.getTodayMoney()),
                "today_point", data.getTodayPoint(),
                "pond_today_exp", data.getDailyExpByPool(id),
                "pond_today_money", RewardManager.formatMoney(data.getDailyMoneyByPool(id)),
                "pond_today_point", data.getDailyPointByPool(id),
                "pond_exp_max", limitText(pond.getExpMaxDaily(), false),
                "pond_money_max", limitText(pond.getMoneyMaxDaily(), true),
                "pond_point_max", limitText(pond.getPointMaxDaily(), false),
                "exp_max", limitText(pond.getExpMaxDaily(), false),
                "money_max", limitText(pond.getMoneyMaxDaily(), true),
                "point_max", limitText(pond.getPointMaxDaily(), false),
                "exp", pond.getExpRange().display(true),
                "money", pond.getMoneyRange().display(false),
                "point", pond.getPointRange().display(true),
                "exp_rate", pond.getXpRate(),
                "money_rate", pond.getMoneyRate(),
                "point_rate", pond.getPointRate()
        };
    }

    private String nextText(Player player, Kind kind) {
        long seconds = plugin.getRewardManager().getSecondsUntil(player.getUniqueId(), kind);
        return seconds > 0 ? DurationParser.formatHuman(seconds) : "-";
    }

    public String limitText(double max, boolean decimal) {
        if (max <= 0) return lang().raw("common.unlimited");
        return decimal ? RewardManager.formatMoney(max) : String.valueOf((long) max);
    }

    private static Object[] concat(Object[] a, Object[] b) {
        Object[] result = new Object[a.length + b.length];
        System.arraycopy(b, 0, result, 0, b.length);
        System.arraycopy(a, 0, result, b.length, a.length);
        return result;
    }
}
