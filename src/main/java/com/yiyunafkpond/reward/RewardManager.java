package com.yiyunafkpond.reward;

import com.tcoded.folialib.wrapper.task.WrappedTask;
import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.config.Settings;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.reward.RewardSession.Kind;
import com.yiyunafkpond.reward.item.ItemRewardService;
import com.yiyunafkpond.reward.item.ItemRewardSettings;
import com.yiyunafkpond.scheduler.FoliaSchedulerAdapter;
import com.yiyunafkpond.util.NumberRange;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 奖励发放。
 * <p>
 * 1.1.0 起由一个每秒执行一次的计时器驱动：每个在池内的玩家各自累计时间，
 * 待满对应间隔才发放（Folia 下每个玩家在自己所在的区域线程上处理）。
 * 修改间隔、开关奖励都即时生效，不再需要重启任务。
 */
public class RewardManager {
    private static final long LIMIT_MESSAGE_COOLDOWN_MS = 60_000L;

    private final YiyunAFKpond plugin;
    private final Map<String, RewardType> rewardTypes = new ConcurrentHashMap<>();
    private final Map<UUID, RewardSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, Long> lastLimitMessage = new ConcurrentHashMap<>();
    private final ItemRewardService itemRewardService;
    private WrappedTask ticker;

    public RewardManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        this.itemRewardService = new ItemRewardService(plugin);
        registerRewardType(new XpReward(plugin));
        registerRewardType(new MoneyReward(plugin));
        registerRewardType(new PointReward(plugin));
    }

    public void registerRewardType(RewardType type) {
        rewardTypes.put(type.getName().toLowerCase(java.util.Locale.ROOT), type);
    }

    // ==================== 计时器 ====================

    public void startAllRewardTasks() {
        stopAllRewardTasks();
        ticker = plugin.getSchedulerManager().getAdapter().runSyncRepeating(this::tickAll, 20L, 20L);
    }

    public void stopAllRewardTasks() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    public void restartAllRewardTasks() {
        startAllRewardTasks();
    }

    public void rebuildRewardTasks() {
        startAllRewardTasks();
    }

    /** @deprecated 1.1.0 起所有池共用一个计时器，无需单独启动。 */
    @Deprecated
    public void startPoolRewardTasks(Pond pond) {
    }

    /** @deprecated 1.1.0 起所有池共用一个计时器，无需单独停止。 */
    @Deprecated
    public void stopPoolRewardTasks(Pond pond) {
    }

    // ==================== 会话 ====================

    /** 玩家进入池时开始计时；resumed 不为空表示在宽限时间内回到了同一个池，继续之前的进度。 */
    public void beginSession(UUID uuid, String pondId, RewardSession resumed) {
        sessions.put(uuid, resumed != null && resumed.getPondId().equals(pondId) ? resumed : new RewardSession(pondId));
    }

    public RewardSession endSession(UUID uuid) {
        return sessions.remove(uuid);
    }

    public RewardSession getSession(UUID uuid) {
        return sessions.get(uuid);
    }

    public void cleanupPlayerData(UUID uuid) {
        sessions.remove(uuid);
        lastLimitMessage.keySet().removeIf(key -> key.startsWith(uuid.toString()));
    }

    /** 玩家距离指定奖励的下一次发放还有多少秒；不在池内或该奖励未开启返回 -1。 */
    public long getSecondsUntil(UUID uuid, Kind kind) {
        RewardSession session = sessions.get(uuid);
        if (session == null) return -1;
        Pond pond = plugin.getPondManager().getPond(session.getPondId());
        if (pond == null) return -1;
        long interval = intervalOf(pond, kind);
        return interval <= 0 ? -1 : session.remaining(kind, interval);
    }

    /** 最近的一次奖励还有多少秒；没有任何奖励时返回 -1。 */
    public long getSecondsUntilNextReward(UUID uuid) {
        long best = Long.MAX_VALUE;
        for (Kind kind : Kind.values()) {
            long seconds = getSecondsUntil(uuid, kind);
            if (seconds > 0) best = Math.min(best, seconds);
        }
        return best == Long.MAX_VALUE ? -1 : best;
    }

    /** 兼容旧接口：池内玩家中最近一次奖励的剩余秒数。 */
    public int getNextRemainingSeconds(String poolId) {
        long best = Long.MAX_VALUE;
        for (Map.Entry<UUID, RewardSession> entry : sessions.entrySet()) {
            if (!entry.getValue().getPondId().equals(poolId)) continue;
            long seconds = getSecondsUntilNextReward(entry.getKey());
            if (seconds > 0) best = Math.min(best, seconds);
        }
        return best == Long.MAX_VALUE ? 0 : (int) best;
    }

    /** 奖励间隔（秒）；未开启返回 0。 */
    public static long intervalOf(Pond pond, Kind kind) {
        return switch (kind) {
            case EXP -> pond.isExpEnabled() ? pond.getExpInterval() : 0;
            case MONEY -> pond.isMoneyEnabled() ? pond.getMoneyInterval() : 0;
            case POINTS -> pond.isPointEnabled() ? pond.getPointInterval() : 0;
            case ITEMS -> {
                ItemRewardSettings items = pond.getItemRewardSettings();
                yield items.isEnabled() && items.hasEnabledEntries() ? items.getIntervalSeconds() : 0;
            }
            case COMMANDS -> pond.isCommandsEnabled() && !pond.getCommands().isEmpty() ? pond.getCommandInterval() : 0;
        };
    }

    // ==================== 每秒处理 ====================

    private void tickAll() {
        FoliaSchedulerAdapter adapter = plugin.getSchedulerManager().getAdapter();
        for (Map.Entry<UUID, RewardSession> entry : sessions.entrySet()) {
            Player player = plugin.getServer().getPlayer(entry.getKey());
            if (player == null || !player.isOnline()) continue;
            RewardSession session = entry.getValue();
            adapter.runForEntity(player, () -> tickPlayer(player, session));
        }
    }

    private void tickPlayer(Player player, RewardSession session) {
        if (sessions.get(player.getUniqueId()) != session) return;
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId());
        Pond pond = plugin.getPondManager().getPond(session.getPondId());
        if (data == null || pond == null || !isEligibleForReward(player, data, pond)) return;

        if (data.resetIfNewDay()) plugin.getUiManager().markDirty(player);
        data.addAfkTime(1000L);
        data.addPondAfkTime(pond.getId(), 1000L);

        List<Component> granted = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            long interval = intervalOf(pond, kind);
            if (interval <= 0) {
                session.reset(kind);
                continue;
            }
            if (!session.tick(kind, interval)) continue;
            switch (kind) {
                case EXP -> grantExp(player, data, pond, granted);
                case MONEY -> grantMoney(player, data, pond, granted);
                case POINTS -> grantPoints(player, data, pond, granted);
                case ITEMS -> itemRewardService.processScheduledRolls(player, data, pond, granted);
                case COMMANDS -> runCommands(player, pond);
            }
        }

        plugin.getDataManager().markDirty(data);
        if (!granted.isEmpty()) {
            data.setLastRewardTime(System.currentTimeMillis());
            plugin.getUiManager().markDirty(player);
            plugin.getUiManager().notifyRewards(player, granted);
        }
    }

    /**
     * 发奖前复核：玩家确实在池内（含坐椅子的放宽判定）、仍有进入权限、未超出同 IP 限制。
     */
    private boolean isEligibleForReward(Player player, PlayerData data, Pond pond) {
        return player.isOnline()
                && pond.isEnabled()
                && data.isAfk()
                && pond.getId().equals(data.getCurrentPondId())
                && plugin.getPondManager().isPlayerTracked(pond.getId(), player.getUniqueId())
                && plugin.getPondManager().isPlayerInside(player, pond)
                && plugin.getSecurityManager().canPlayerEnterPool(player, pond)
                && plugin.getSecurityManager().canPlayerEnterPoolByIp(player, pond);
    }

    // ==================== 各类奖励 ====================

    private void grantExp(Player player, PlayerData data, Pond pond, List<Component> granted) {
        long amount = (long) Math.floor(roll(pond.getExpRange(), true) * pond.getXpRate());
        if (amount <= 0) return;
        Settings settings = plugin.getConfigManager().getSettings();
        long capped = (long) cap(player, pond, "exp", amount, data.getTodayExp(), settings.serverExpLimit,
                data.getDailyExpByPool(pond.getId()), pond.getExpMaxDaily());
        if (capped <= 0) return;

        player.giveExp((int) Math.min(capped, Integer.MAX_VALUE), pond.isExpApplyMending());
        data.addXpGained(capped);
        data.addTodayExp(pond.getId(), capped);
        granted.add(rewardPart(pond, "exp-reward", String.valueOf(capped), "xp_amount"));
    }

    private void grantMoney(Player player, PlayerData data, Pond pond, List<Component> granted) {
        if (!player.hasPermission("yiyunafkpond.reward.money")) return;
        double amount = roundMoney(roll(pond.getMoneyRange(), false) * pond.getMoneyRate());
        if (amount < 0.01) return;
        Settings settings = plugin.getConfigManager().getSettings();
        double capped = roundMoney(cap(player, pond, "money", amount, data.getTodayMoney(), settings.serverMoneyLimit,
                data.getDailyMoneyByPool(pond.getId()), pond.getMoneyMaxDaily()));
        if (capped < 0.01) return;
        if (!plugin.getHookManager().depositMoney(player, capped)) return;

        data.addMoneyGained(capped);
        data.addTodayMoney(pond.getId(), capped);
        granted.add(rewardPart(pond, "money-reward", formatMoney(capped), "money_amount"));
    }

    private void grantPoints(Player player, PlayerData data, Pond pond, List<Component> granted) {
        if (!player.hasPermission("yiyunafkpond.reward.point")) return;
        int amount = (int) Math.floor(roll(pond.getPointRange(), true) * pond.getPointRate());
        if (amount < 1) return;
        Settings settings = plugin.getConfigManager().getSettings();
        int capped = (int) cap(player, pond, "points", amount, data.getTodayPoint(), settings.serverPointLimit,
                data.getDailyPointByPool(pond.getId()), pond.getPointMaxDaily());
        if (capped < 1) return;
        if (!plugin.getHookManager().depositPoint(player, capped)) return;

        data.addPointGained(capped);
        data.addTodayPoint(pond.getId(), capped);
        granted.add(rewardPart(pond, "points-reward", String.valueOf(capped), "point_amount"));
    }

    private Component rewardPart(Pond pond, String messageKey, String amount, String legacyPlaceholder) {
        return plugin.getLanguageManager().render(pond.getEffectiveMessage(messageKey),
                "amount", amount, legacyPlaceholder, amount,
                "pool_name", pond.getName(), "pool_id", pond.getId());
    }

    private void runCommands(Player player, Pond pond) {
        if (!player.hasPermission("yiyunafkpond.reward.commands")) return;
        List<String> commands = List.copyOf(pond.getCommands());
        String name = player.getName();
        String uuid = player.getUniqueId().toString();
        plugin.getSchedulerManager().getAdapter().runGlobal(() -> {
            for (String command : commands) {
                String processed = command.replace("{player}", name)
                        .replace("{uuid}", uuid)
                        .replace("{pool_id}", pond.getId())
                        .replace("{pool_name}", pond.getName());
                if (processed.startsWith("/")) processed = processed.substring(1);
                try {
                    plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), processed);
                } catch (Exception e) {
                    plugin.getLogger().warning("执行奖励命令失败: " + processed + " - " + e.getMessage());
                }
            }
        });
    }

    /**
     * 按全服上限和池上限截断奖励数量；已经到上限时发送提示并返回 0。
     */
    private double cap(Player player, Pond pond, String type, double amount, double todayTotal, double serverMax,
                       double todayPool, double poolMax) {
        if (serverMax > 0 && todayTotal >= serverMax) {
            sendLimitMessage(player, "server-" + type, plugin.getLanguageManager().raw("limit.server-" + type), pond);
            return 0;
        }
        if (poolMax > 0 && todayPool >= poolMax) {
            sendLimitMessage(player, pond.getId() + "-" + type, pond.getEffectiveMessage(type + "-limit"), pond);
            return 0;
        }
        double result = amount;
        if (serverMax > 0 && todayTotal + result > serverMax) result = serverMax - todayTotal;
        if (poolMax > 0 && todayPool + result > poolMax) result = poolMax - todayPool;
        return Math.max(0, result);
    }

    /** 同一种上限提示每分钟最多一次。 */
    private void sendLimitMessage(Player player, String key, String template, Pond pond) {
        String cooldownKey = player.getUniqueId() + ":" + key;
        long now = System.currentTimeMillis();
        Long last = lastLimitMessage.get(cooldownKey);
        if (last != null && now - last < LIMIT_MESSAGE_COOLDOWN_MS) return;
        lastLimitMessage.put(cooldownKey, now);
        plugin.getUiManager().notify(player, plugin.getConfigManager().getSettings().limitChannel,
                plugin.getLanguageManager().render(template, "pool_name", pond.getName(), "pool_id", pond.getId()));
    }

    // ==================== 工具 ====================

    private static double roll(NumberRange range, boolean integer) {
        if (range.isFixed()) return range.min();
        if (integer) {
            long min = (long) Math.floor(range.min());
            long max = (long) Math.floor(range.max());
            return max <= min ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
        }
        return ThreadLocalRandom.current().nextDouble(range.min(), Math.nextUp(range.max()));
    }

    private static double roundMoney(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    public static String formatMoney(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    public void giveReward(Player player, String rewardType, long amount, Pond pond) {
        RewardType type = rewardTypes.get(rewardType.toLowerCase(java.util.Locale.ROOT));
        if (type != null) {
            type.giveReward(player, amount, pond);
        } else {
            plugin.getLogger().warning("尝试发放未知奖励类型: " + rewardType);
        }
    }

    public void giveReward(Player player, String rewardType, double amount, Pond pond) {
        RewardType type = rewardTypes.get(rewardType.toLowerCase(java.util.Locale.ROOT));
        if (type != null) {
            type.giveReward(player, amount, pond);
        } else {
            plugin.getLogger().warning("尝试发放未知奖励类型: " + rewardType);
        }
    }

    public Map<String, RewardType> getRewardTypes() {
        return rewardTypes;
    }

    public ItemRewardService getItemRewardService() {
        return itemRewardService;
    }

    /** 渲染一条奖励提示的辅助方法，供 RewardType 实现使用。 */
    Component renderPart(Pond pond, String messageKey, String amount) {
        LanguageManager lang = plugin.getLanguageManager();
        return lang.render(pond.getEffectiveMessage(messageKey), "amount", amount,
                "pool_name", pond.getName(), "pool_id", pond.getId());
    }
}
