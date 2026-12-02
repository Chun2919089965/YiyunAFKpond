package com.yiyunafkpond.pond;

import com.yiyunafkpond.reward.item.ItemRewardSettings;
import com.yiyunafkpond.util.NumberRange;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * 挂机池。对外 API（getter/setter）与 1.0.x 保持兼容。
 */
public class Pond {

    /** 可按池覆盖的提示文字：池内键名 → messages.yml 中的默认文字键。 */
    public static final Map<String, String> MESSAGE_KEYS;
    static {
        Map<String, String> keys = new LinkedHashMap<>();
        keys.put("enter", "pond.enter");
        keys.put("leave", "pond.leave");
        keys.put("exp-reward", "reward.exp");
        keys.put("money-reward", "reward.money");
        keys.put("points-reward", "reward.points");
        keys.put("exp-limit", "limit.pool-exp");
        keys.put("money-limit", "limit.pool-money");
        keys.put("points-limit", "limit.pool-points");
        MESSAGE_KEYS = Collections.unmodifiableMap(keys);
    }

    private static volatile Function<String, String> defaultMessageProvider = key -> "";

    /** 由 LanguageManager 设置：按 messages.yml 键取默认文字。 */
    public static void setDefaultMessageProvider(Function<String, String> provider) {
        defaultMessageProvider = provider == null ? key -> "" : provider;
    }

    private String id;
    private String name;
    private World world;
    private String worldName;
    private Location minPoint;
    private Location maxPoint;
    private volatile boolean enabled;
    private double xpRate;
    private double moneyRate;
    private double pointRate;

    private boolean expEnabled;
    private boolean moneyEnabled;
    private boolean pointEnabled;
    private final ItemRewardSettings itemRewardSettings;

    private Map<String, Double> customRewards;

    private String expDistributionMode;
    private long expInterval;
    private String expRewardMode;
    private long expRandomMin;
    private long expRandomMax;
    private long expFixedAmount;
    private long expMaxDaily;
    private boolean expApplyMending;

    private String moneyRewardMode;
    private double moneyRandomMin;
    private double moneyRandomMax;
    private double moneyFixedAmount;
    private long moneyInterval;
    private double moneyMaxDaily;

    private String pointRewardMode;
    private double pointRandomMin;
    private double pointRandomMax;
    private double pointFixedAmount;
    private long pointInterval;
    private double pointMaxDaily;

    /** 按池覆盖的文字，未设置时使用 messages.yml 中的默认文字。 */
    private final Map<String, String> messageOverrides = new ConcurrentHashMap<>();

    private List<String> commands;
    private long commandInterval;
    private boolean commandsEnabled = true;

    private String requiredPermission;
    private Location teleportEntryPoint;

    private int cachedMinBlockX;
    private int cachedMinBlockY;
    private int cachedMinBlockZ;
    private int cachedMaxBlockX;
    private int cachedMaxBlockY;
    private int cachedMaxBlockZ;

    public Pond(String id, String name, World world, Location minPoint, Location maxPoint) {
        this.id = id;
        this.name = name;
        this.world = world;
        this.worldName = world != null ? world.getName() : null;
        this.minPoint = minPoint;
        this.maxPoint = maxPoint;
        this.enabled = true;
        this.xpRate = 1.0;
        this.moneyRate = 1.0;
        this.pointRate = 1.0;
        this.customRewards = new ConcurrentHashMap<>();

        this.expEnabled = true;
        this.moneyEnabled = true;
        this.pointEnabled = false;
        this.itemRewardSettings = new ItemRewardSettings();

        this.expDistributionMode = "interval";
        this.expInterval = 5;
        this.expRewardMode = "random";
        this.expRandomMin = 5;
        this.expRandomMax = 20;
        this.expFixedAmount = 10;
        this.expMaxDaily = 0;
        this.expApplyMending = true;

        this.moneyRewardMode = "random";
        this.moneyRandomMin = 5.0;
        this.moneyRandomMax = 15.0;
        this.moneyFixedAmount = 10.0;
        this.moneyInterval = 30;
        this.moneyMaxDaily = 0.0;

        this.pointRewardMode = "random";
        this.pointRandomMin = 1.0;
        this.pointRandomMax = 5.0;
        this.pointFixedAmount = 3.0;
        this.pointInterval = 60;
        this.pointMaxDaily = 0;

        this.commands = new CopyOnWriteArrayList<>();
        this.commandInterval = 120;
        this.requiredPermission = null;

        updateCachedPoints();
    }

    private void updateCachedPoints() {
        if (minPoint == null || maxPoint == null) return;
        // 两个端点都表示被选中的方块，最大端点也包含在区域内
        this.cachedMinBlockX = Math.min(minPoint.getBlockX(), maxPoint.getBlockX());
        this.cachedMinBlockY = Math.min(minPoint.getBlockY(), maxPoint.getBlockY());
        this.cachedMinBlockZ = Math.min(minPoint.getBlockZ(), maxPoint.getBlockZ());
        this.cachedMaxBlockX = Math.max(minPoint.getBlockX(), maxPoint.getBlockX());
        this.cachedMaxBlockY = Math.max(minPoint.getBlockY(), maxPoint.getBlockY());
        this.cachedMaxBlockZ = Math.max(minPoint.getBlockZ(), maxPoint.getBlockZ());
    }

    /** 坐标所在方块是否在池内。 */
    public boolean isInPond(Location location) {
        if (location == null || location.getWorld() == null) return false;
        if (this.world == null || this.worldName == null) return false;
        if (!location.getWorld().getName().equals(this.worldName)) return false;
        return contains(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    public boolean contains(int x, int y, int z) {
        return x >= cachedMinBlockX && x <= cachedMaxBlockX
                && y >= cachedMinBlockY && y <= cachedMaxBlockY
                && z >= cachedMinBlockZ && z <= cachedMaxBlockZ;
    }

    /**
     * 坐下/骑乘时的判定：玩家脚底或其上方 tolerance 格内任意一点在池内即可。
     * 坐下后人物位置会比站立时低，单看脚底一个点会被误判为离开。
     */
    public boolean isInPondSeated(Location feet, double tolerance) {
        if (isInPond(feet)) return true;
        if (feet == null || tolerance <= 0) return false;
        Location raised = feet.clone().add(0, tolerance, 0);
        return isInPond(raised) || isInPond(feet.clone().add(0, tolerance / 2.0, 0));
    }

    public void updateWorld(World world) {
        this.world = world;
        if (world != null) {
            this.worldName = world.getName();
            if (minPoint != null) minPoint.setWorld(world);
            if (maxPoint != null) maxPoint.setWorld(world);
            if (teleportEntryPoint != null) teleportEntryPoint.setWorld(world);
        }
    }

    // ==================== 基础属性 ====================

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public World getWorld() { return world; }

    public void setWorld(World world) {
        this.world = world;
        this.worldName = world != null ? world.getName() : null;
    }

    public String getWorldName() { return worldName; }

    /** 世界尚未加载时仅记录世界名，等 WorldLoadEvent 再绑定。 */
    public void setWorldName(String worldName) { this.worldName = worldName; }

    public Location getMinPoint() { return minPoint; }

    public void setMinPoint(Location minPoint) {
        this.minPoint = minPoint;
        updateCachedPoints();
    }

    public Location getMaxPoint() { return maxPoint; }

    public void setMaxPoint(Location maxPoint) {
        this.maxPoint = maxPoint;
        updateCachedPoints();
    }

    /** 同时设置两个角，避免中间状态。 */
    public synchronized void setRegion(Location first, Location second) {
        this.minPoint = new Location(first.getWorld(),
                Math.min(first.getBlockX(), second.getBlockX()),
                Math.min(first.getBlockY(), second.getBlockY()),
                Math.min(first.getBlockZ(), second.getBlockZ()));
        this.maxPoint = new Location(first.getWorld(),
                Math.max(first.getBlockX(), second.getBlockX()),
                Math.max(first.getBlockY(), second.getBlockY()),
                Math.max(first.getBlockZ(), second.getBlockZ()));
        updateCachedPoints();
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public double getXpRate() { return xpRate; }
    public void setXpRate(double xpRate) { this.xpRate = xpRate; }
    public double getMoneyRate() { return moneyRate; }
    public void setMoneyRate(double moneyRate) { this.moneyRate = moneyRate; }
    public double getPointRate() { return pointRate; }
    public void setPointRate(double pointRate) { this.pointRate = pointRate; }

    public Map<String, Double> getCustomRewards() { return customRewards; }
    public void setCustomRewards(Map<String, Double> customRewards) { this.customRewards = customRewards; }
    public void addCustomReward(String type, double amount) { this.customRewards.put(type, amount); }
    public void removeCustomReward(String type) { this.customRewards.remove(type); }

    // ==================== 经验 ====================

    /** @deprecated 1.1.0 起改为直接把经验间隔设为 1 秒，等同于 continuous。 */
    @Deprecated
    public String getExpDistributionMode() { return expDistributionMode; }

    /** @deprecated 见 {@link #getExpDistributionMode()}。 */
    @Deprecated
    public void setExpDistributionMode(String expDistributionMode) {
        this.expDistributionMode = expDistributionMode;
        if ("continuous".equalsIgnoreCase(expDistributionMode)) {
            this.expInterval = 1;
        }
    }

    public long getExpInterval() { return expInterval; }
    public void setExpInterval(long expInterval) { this.expInterval = expInterval; }
    public String getExpRewardMode() { return expRewardMode; }
    public void setExpRewardMode(String expRewardMode) { this.expRewardMode = expRewardMode; }
    public long getExpRandomMin() { return expRandomMin; }
    public void setExpRandomMin(long expRandomMin) { this.expRandomMin = expRandomMin; }
    public long getExpRandomMax() { return expRandomMax; }
    public void setExpRandomMax(long expRandomMax) { this.expRandomMax = expRandomMax; }
    public long getExpFixedAmount() { return expFixedAmount; }
    public void setExpFixedAmount(long expFixedAmount) { this.expFixedAmount = expFixedAmount; }
    public long getExpMaxDaily() { return expMaxDaily; }
    public void setExpMaxDaily(long expMaxDaily) { this.expMaxDaily = expMaxDaily; }
    public boolean isExpApplyMending() { return expApplyMending; }
    public void setExpApplyMending(boolean expApplyMending) { this.expApplyMending = expApplyMending; }

    public NumberRange getExpRange() {
        return "fixed".equalsIgnoreCase(expRewardMode)
                ? NumberRange.fixed(expFixedAmount)
                : new NumberRange(expRandomMin, expRandomMax);
    }

    public void setExpRange(NumberRange range) {
        if (range.isFixed()) {
            expRewardMode = "fixed";
            expFixedAmount = (long) range.min();
        } else {
            expRewardMode = "random";
            expRandomMin = (long) range.min();
            expRandomMax = (long) range.max();
        }
    }

    // ==================== 金币 ====================

    public String getMoneyRewardMode() { return moneyRewardMode; }
    public void setMoneyRewardMode(String moneyRewardMode) { this.moneyRewardMode = moneyRewardMode; }
    public double getMoneyRandomMin() { return moneyRandomMin; }
    public void setMoneyRandomMin(double moneyRandomMin) { this.moneyRandomMin = moneyRandomMin; }
    public double getMoneyRandomMax() { return moneyRandomMax; }
    public void setMoneyRandomMax(double moneyRandomMax) { this.moneyRandomMax = moneyRandomMax; }
    public double getMoneyFixedAmount() { return moneyFixedAmount; }
    public void setMoneyFixedAmount(double moneyFixedAmount) { this.moneyFixedAmount = moneyFixedAmount; }
    public long getMoneyInterval() { return moneyInterval; }
    public void setMoneyInterval(long moneyInterval) { this.moneyInterval = moneyInterval; }
    public double getMoneyMaxDaily() { return moneyMaxDaily; }
    public void setMoneyMaxDaily(double moneyMaxDaily) { this.moneyMaxDaily = moneyMaxDaily; }

    public NumberRange getMoneyRange() {
        return "fixed".equalsIgnoreCase(moneyRewardMode)
                ? NumberRange.fixed(moneyFixedAmount)
                : new NumberRange(moneyRandomMin, moneyRandomMax);
    }

    public void setMoneyRange(NumberRange range) {
        if (range.isFixed()) {
            moneyRewardMode = "fixed";
            moneyFixedAmount = range.min();
        } else {
            moneyRewardMode = "random";
            moneyRandomMin = range.min();
            moneyRandomMax = range.max();
        }
    }

    // ==================== 点券 ====================

    public String getPointRewardMode() { return pointRewardMode; }
    public void setPointRewardMode(String pointRewardMode) { this.pointRewardMode = pointRewardMode; }
    public double getPointRandomMin() { return pointRandomMin; }
    public void setPointRandomMin(double pointRandomMin) { this.pointRandomMin = pointRandomMin; }
    public double getPointRandomMax() { return pointRandomMax; }
    public void setPointRandomMax(double pointRandomMax) { this.pointRandomMax = pointRandomMax; }
    public double getPointFixedAmount() { return pointFixedAmount; }
    public void setPointFixedAmount(double pointFixedAmount) { this.pointFixedAmount = pointFixedAmount; }
    public long getPointInterval() { return pointInterval; }
    public void setPointInterval(long pointInterval) { this.pointInterval = pointInterval; }
    public double getPointMaxDaily() { return pointMaxDaily; }
    public void setPointMaxDaily(double pointMaxDaily) { this.pointMaxDaily = pointMaxDaily; }

    public NumberRange getPointRange() {
        return "fixed".equalsIgnoreCase(pointRewardMode)
                ? NumberRange.fixed(pointFixedAmount)
                : new NumberRange(pointRandomMin, pointRandomMax);
    }

    public void setPointRange(NumberRange range) {
        if (range.isFixed()) {
            pointRewardMode = "fixed";
            pointFixedAmount = Math.floor(range.min());
        } else {
            pointRewardMode = "random";
            pointRandomMin = Math.floor(range.min());
            pointRandomMax = Math.floor(range.max());
        }
    }

    // ==================== 开关 ====================

    public boolean isExpEnabled() { return expEnabled; }
    public void setExpEnabled(boolean expEnabled) { this.expEnabled = expEnabled; }
    public boolean isMoneyEnabled() { return moneyEnabled; }
    public void setMoneyEnabled(boolean moneyEnabled) { this.moneyEnabled = moneyEnabled; }
    public boolean isPointEnabled() { return pointEnabled; }
    public void setPointEnabled(boolean pointEnabled) { this.pointEnabled = pointEnabled; }
    public ItemRewardSettings getItemRewardSettings() { return itemRewardSettings; }

    // ==================== 命令 ====================

    public List<String> getCommands() { return commands; }

    public void setCommands(List<String> commands) {
        this.commands = new CopyOnWriteArrayList<>(commands == null ? List.of() : commands);
    }

    public void addCommand(String command) { this.commands.add(command); }
    public void removeCommand(String command) { this.commands.remove(command); }
    public long getCommandInterval() { return commandInterval; }
    /** 命令奖励开关；关闭时保留命令列表，只是暂停执行。 */
    public boolean isCommandsEnabled() { return commandsEnabled; }
    public void setCommandsEnabled(boolean commandsEnabled) { this.commandsEnabled = commandsEnabled; }
    public void setCommandInterval(long commandInterval) { this.commandInterval = commandInterval; }

    // ==================== 权限与传送 ====================

    public String getRequiredPermission() { return requiredPermission; }

    public void setRequiredPermission(String requiredPermission) {
        this.requiredPermission = requiredPermission == null || requiredPermission.isBlank()
                ? null : requiredPermission.trim();
    }

    public Location getTeleportEntryPoint() { return teleportEntryPoint; }
    public void setTeleportEntryPoint(Location teleportEntryPoint) { this.teleportEntryPoint = teleportEntryPoint; }

    // ==================== 提示文字 ====================

    /** 按池覆盖的文字；未覆盖时返回 null。 */
    public String getMessageOverride(String key) {
        return messageOverrides.get(key);
    }

    /** @param value null 或空字符串表示恢复为 messages.yml 中的默认文字 */
    public void setMessageOverride(String key, String value) {
        if (!MESSAGE_KEYS.containsKey(key)) {
            throw new IllegalArgumentException("未知的消息键: " + key);
        }
        if (value == null || value.isEmpty()) {
            messageOverrides.remove(key);
        } else {
            messageOverrides.put(key, value);
        }
    }

    public Map<String, String> getMessageOverrides() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(messageOverrides));
    }

    /** 实际生效的文字：池覆盖优先，否则使用 messages.yml。 */
    public String getEffectiveMessage(String key) {
        String override = messageOverrides.get(key);
        if (override != null) return override;
        String globalKey = MESSAGE_KEYS.get(key);
        return globalKey == null ? "" : defaultMessageProvider.apply(globalKey);
    }

    public String getEnterMessage() { return getEffectiveMessage("enter"); }
    public void setEnterMessage(String enterMessage) { setMessageOverride("enter", enterMessage); }
    public String getLeaveMessage() { return getEffectiveMessage("leave"); }
    public void setLeaveMessage(String leaveMessage) { setMessageOverride("leave", leaveMessage); }
    public String getExpRewardMessage() { return getEffectiveMessage("exp-reward"); }
    public void setExpRewardMessage(String message) { setMessageOverride("exp-reward", message); }
    public String getMoneyRewardMessage() { return getEffectiveMessage("money-reward"); }
    public void setMoneyRewardMessage(String message) { setMessageOverride("money-reward", message); }
    public String getPointRewardMessage() { return getEffectiveMessage("points-reward"); }
    public void setPointRewardMessage(String message) { setMessageOverride("points-reward", message); }
    public String getExpLimitMessage() { return getEffectiveMessage("exp-limit"); }
    public void setExpLimitMessage(String message) { setMessageOverride("exp-limit", message); }
    public String getMoneyLimitMessage() { return getEffectiveMessage("money-limit"); }
    public void setMoneyLimitMessage(String message) { setMessageOverride("money-limit", message); }
    public String getPointLimitMessage() { return getEffectiveMessage("points-limit"); }
    public void setPointLimitMessage(String message) { setMessageOverride("points-limit", message); }

    // ==================== 区域信息 ====================

    public int getSize() {
        if (minPoint == null || maxPoint == null) return 0;
        long width = (long) cachedMaxBlockX - cachedMinBlockX + 1;
        long height = (long) cachedMaxBlockY - cachedMinBlockY + 1;
        long depth = (long) cachedMaxBlockZ - cachedMinBlockZ + 1;
        long size = width * height * depth;
        return size > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) size;
    }

    public int getMinX() { return minPoint != null ? cachedMinBlockX : 0; }
    public int getMaxX() { return maxPoint != null ? cachedMaxBlockX : 0; }
    public int getMinY() { return minPoint != null ? cachedMinBlockY : 0; }
    public int getMaxY() { return maxPoint != null ? cachedMaxBlockY : 0; }
    public int getMinZ() { return minPoint != null ? cachedMinBlockZ : 0; }
    public int getMaxZ() { return maxPoint != null ? cachedMaxBlockZ : 0; }

    /** 区域几何中心。 */
    public Location getCenterLocation() {
        if (world == null || minPoint == null || maxPoint == null) return null;
        double centerX = (cachedMinBlockX + cachedMaxBlockX + 1) / 2.0;
        double centerZ = (cachedMinBlockZ + cachedMaxBlockZ + 1) / 2.0;
        double centerY = (cachedMinBlockY + cachedMaxBlockY + 1) / 2.0;
        return new Location(world, centerX, centerY, centerZ);
    }

    @Override
    public String toString() {
        return String.format("Pond{id='%s', name='%s', world='%s'}", id, name, worldName);
    }
}
