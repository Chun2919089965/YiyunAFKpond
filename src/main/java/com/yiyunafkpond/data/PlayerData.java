package com.yiyunafkpond.data;

import com.yiyunafkpond.util.DailyClock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 玩家挂机数据。所有读写方法都加锁，游戏线程和存储线程可以安全并发访问；
 * 存储线程保存时使用 {@link #copy()} 得到一致的快照。
 */
public class PlayerData {
    private final UUID uuid;
    private String name;
    private long totalAfkTime;
    private long totalXpGained;
    private double totalMoneyGained;
    private int totalPointGained;
    private final Map<String, Long> pondAfkTimes;
    private long lastRewardTime;
    private boolean isAfk;
    private String currentPondId;

    private long todayExp;
    private double todayMoney;
    private int todayPoint;
    private final Map<String, Long> pondTodayExp;
    private final Map<String, Double> pondTodayMoney;
    private final Map<String, Integer> pondTodayPoint;
    private final Map<String, Long> pondTodayAfkTime;
    private final Map<String, Integer> pondTodayItemRolls;
    /** 上次重置所在的统计日（以 daily-reset.time 为分界）。 */
    private LocalDate lastResetDay;

    public PlayerData(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
        this.pondAfkTimes = new ConcurrentHashMap<>();
        this.lastRewardTime = System.currentTimeMillis();
        this.pondTodayExp = new ConcurrentHashMap<>();
        this.pondTodayMoney = new ConcurrentHashMap<>();
        this.pondTodayPoint = new ConcurrentHashMap<>();
        this.pondTodayAfkTime = new ConcurrentHashMap<>();
        this.pondTodayItemRolls = new ConcurrentHashMap<>();
        this.lastResetDay = DailyClock.today();
    }

    /** 一致的深拷贝，供存储线程保存使用。 */
    public synchronized PlayerData copy() {
        PlayerData copy = new PlayerData(uuid, name);
        copy.totalAfkTime = totalAfkTime;
        copy.totalXpGained = totalXpGained;
        copy.totalMoneyGained = totalMoneyGained;
        copy.totalPointGained = totalPointGained;
        copy.pondAfkTimes.putAll(pondAfkTimes);
        copy.lastRewardTime = lastRewardTime;
        copy.isAfk = isAfk;
        copy.currentPondId = currentPondId;
        copy.todayExp = todayExp;
        copy.todayMoney = todayMoney;
        copy.todayPoint = todayPoint;
        copy.pondTodayExp.putAll(pondTodayExp);
        copy.pondTodayMoney.putAll(pondTodayMoney);
        copy.pondTodayPoint.putAll(pondTodayPoint);
        copy.pondTodayAfkTime.putAll(pondTodayAfkTime);
        copy.pondTodayItemRolls.putAll(pondTodayItemRolls);
        copy.lastResetDay = lastResetDay;
        return copy;
    }

    public UUID getUuid() { return uuid; }
    public synchronized void setName(String name) { this.name = name; }
    public synchronized String getName() { return name; }

    public synchronized long getTotalAfkTime() { return totalAfkTime; }
    public synchronized void setTotalAfkTime(long totalAfkTime) { this.totalAfkTime = totalAfkTime; }
    public synchronized void addAfkTime(long time) { if (time > 0) this.totalAfkTime += time; }

    public synchronized long getTotalXpGained() { return totalXpGained; }
    public synchronized void setTotalXpGained(long totalXpGained) { this.totalXpGained = totalXpGained; }
    public synchronized void addXpGained(long xp) { this.totalXpGained += xp; }

    public synchronized double getTotalMoneyGained() { return totalMoneyGained; }
    public synchronized void setTotalMoneyGained(double totalMoneyGained) { this.totalMoneyGained = totalMoneyGained; }
    public synchronized void addMoneyGained(double money) { this.totalMoneyGained = roundMoney(this.totalMoneyGained + money); }

    public synchronized int getTotalPointGained() { return totalPointGained; }
    public synchronized void setTotalPointGained(int totalPointGained) { this.totalPointGained = totalPointGained; }
    public synchronized void addPointGained(int point) { this.totalPointGained += point; }

    public Map<String, Long> getPondAfkTimes() { return Map.copyOf(pondAfkTimes); }
    public synchronized void setPondAfkTimes(Map<String, Long> pondAfkTimes) {
        this.pondAfkTimes.clear();
        if (pondAfkTimes != null) this.pondAfkTimes.putAll(pondAfkTimes);
    }
    public synchronized void addPondAfkTime(String pondId, long time) {
        this.pondAfkTimes.merge(pondId, time, Long::sum);
        this.pondTodayAfkTime.merge(pondId, time, Long::sum);
    }
    public synchronized void setPondAfkTime(String pondId, long time) { this.pondAfkTimes.put(pondId, time); }
    public synchronized void removePondAfkTime(String pondId) {
        this.pondAfkTimes.remove(pondId);
        this.pondTodayAfkTime.remove(pondId);
    }
    public synchronized void clearPondAfkTimes() { this.pondAfkTimes.clear(); this.pondTodayAfkTime.clear(); }

    public synchronized long getDailyAfkTimeByPool(String pondId) { return pondTodayAfkTime.getOrDefault(pondId, 0L); }
    public Map<String, Long> getPoolTodayAfkTime() { return Map.copyOf(pondTodayAfkTime); }
    public synchronized void setPoolTodayAfkTime(String pondId, long time) { this.pondTodayAfkTime.put(pondId, time); }
    public synchronized void removePoolTodayAfkTime(String pondId) { this.pondTodayAfkTime.remove(pondId); }
    public synchronized void clearPoolTodayAfkTime() { this.pondTodayAfkTime.clear(); }

    public synchronized int getDailyItemRollsByPool(String pondId) { return pondTodayItemRolls.getOrDefault(pondId, 0); }
    public synchronized void addTodayItemRoll(String pondId) { pondTodayItemRolls.merge(pondId, 1, Integer::sum); }
    public synchronized void setPoolTodayItemRolls(String pondId, int rolls) {
        if (rolls <= 0) pondTodayItemRolls.remove(pondId);
        else pondTodayItemRolls.put(pondId, rolls);
    }
    public Map<String, Integer> getPoolTodayItemRolls() { return Map.copyOf(pondTodayItemRolls); }
    public synchronized void removePoolTodayItemRolls(String pondId) { pondTodayItemRolls.remove(pondId); }
    public synchronized void clearPoolTodayItemRolls() { pondTodayItemRolls.clear(); }

    public synchronized long getLastRewardTime() { return lastRewardTime; }
    public synchronized void setLastRewardTime(long lastRewardTime) { this.lastRewardTime = lastRewardTime; }

    public synchronized boolean isAfk() { return isAfk; }
    public synchronized void setAfk(boolean afk) { isAfk = afk; }

    public synchronized String getCurrentPondId() { return currentPondId; }
    public synchronized void setCurrentPondId(String currentPondId) { this.currentPondId = currentPondId; }

    public synchronized long getTodayExp() { return todayExp; }
    public synchronized void setTodayExp(long todayExp) { this.todayExp = todayExp; }
    public synchronized double getTodayMoney() { return todayMoney; }
    public synchronized void setTodayMoney(double todayMoney) { this.todayMoney = todayMoney; }
    public synchronized int getTodayPoint() { return todayPoint; }
    public synchronized void setTodayPoint(int todayPoint) { this.todayPoint = todayPoint; }

    public synchronized void addTodayExp(String pondId, long exp) {
        this.todayExp += exp;
        this.pondTodayExp.merge(pondId, exp, Long::sum);
    }

    public synchronized void addTodayMoney(String pondId, double money) {
        this.todayMoney = roundMoney(this.todayMoney + money);
        this.pondTodayMoney.merge(pondId, money, (a, b) -> roundMoney(a + b));
    }

    public synchronized void addTodayPoint(String pondId, int point) {
        this.todayPoint += point;
        this.pondTodayPoint.merge(pondId, point, Integer::sum);
    }

    public synchronized long getDailyExpByPool(String pondId) { return pondTodayExp.getOrDefault(pondId, 0L); }
    public synchronized double getDailyMoneyByPool(String pondId) { return pondTodayMoney.getOrDefault(pondId, 0.0); }
    public synchronized int getDailyPointByPool(String pondId) { return pondTodayPoint.getOrDefault(pondId, 0); }
    public Map<String, Long> getPoolTodayExp() { return Map.copyOf(pondTodayExp); }
    public Map<String, Double> getPoolTodayMoney() { return Map.copyOf(pondTodayMoney); }
    public Map<String, Integer> getPoolTodayPoint() { return Map.copyOf(pondTodayPoint); }

    public synchronized void setPoolTodayExp(String pondId, long exp) { this.pondTodayExp.put(pondId, exp); }
    public synchronized void setPoolTodayMoney(String pondId, double money) { this.pondTodayMoney.put(pondId, money); }
    public synchronized void setPoolTodayPoint(String pondId, int point) { this.pondTodayPoint.put(pondId, point); }

    public synchronized void removePoolTodayExp(String pondId) { this.pondTodayExp.remove(pondId); }
    public synchronized void removePoolTodayMoney(String pondId) { this.pondTodayMoney.remove(pondId); }
    public synchronized void removePoolTodayPoint(String pondId) { this.pondTodayPoint.remove(pondId); }

    public synchronized void clearPoolTodayExp() { this.pondTodayExp.clear(); }
    public synchronized void clearPoolTodayMoney() { this.pondTodayMoney.clear(); }
    public synchronized void clearPoolTodayPoint() { this.pondTodayPoint.clear(); }

    public synchronized void setPoolTodayExp(Map<String, Long> map) { this.pondTodayExp.clear(); if (map != null) this.pondTodayExp.putAll(map); }
    public synchronized void setPoolTodayMoney(Map<String, Double> map) { this.pondTodayMoney.clear(); if (map != null) this.pondTodayMoney.putAll(map); }
    public synchronized void setPoolTodayPoint(Map<String, Integer> map) { this.pondTodayPoint.clear(); if (map != null) this.pondTodayPoint.putAll(map); }

    /** 按各池今日数据重新计算今日合计（管理员手动修改某个池的数据后调用）。 */
    public synchronized void recalculateTodayTotals() {
        this.todayExp = pondTodayExp.values().stream().mapToLong(Long::longValue).sum();
        this.todayMoney = roundMoney(pondTodayMoney.values().stream().mapToDouble(Double::doubleValue).sum());
        this.todayPoint = pondTodayPoint.values().stream().mapToInt(Integer::intValue).sum();
    }

    public synchronized LocalDate getLastResetDay() { return lastResetDay; }
    public synchronized void setLastResetDay(LocalDate day) { this.lastResetDay = day == null ? DailyClock.today() : day; }

    /** @deprecated 使用 {@link #getLastResetDay()}。 */
    @Deprecated
    public synchronized Date getLastReset() {
        return Date.from(lastResetDay.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    /** @deprecated 使用 {@link #setLastResetDay(LocalDate)}。 */
    @Deprecated
    public synchronized void setLastReset(Date lastReset) {
        this.lastResetDay = lastReset == null ? DailyClock.today() : DailyClock.dayOf(lastReset.getTime());
    }

    /** 如果已经进入新的统计日则清空今日数据。 */
    public synchronized void checkAndResetDailyData() {
        resetIfNewDay();
    }

    /**
     * 如果已经进入新的统计日则清空今日数据。
     *
     * @return 是否发生了重置
     */
    public synchronized boolean resetIfNewDay() {
        LocalDate today = DailyClock.today();
        if (!today.equals(lastResetDay)) {
            resetDailyData();
            return true;
        }
        return false;
    }

    public synchronized void resetDailyData() {
        this.todayExp = 0;
        this.todayMoney = 0.0;
        this.todayPoint = 0;
        this.pondTodayExp.clear();
        this.pondTodayMoney.clear();
        this.pondTodayPoint.clear();
        this.pondTodayAfkTime.clear();
        this.pondTodayItemRolls.clear();
        this.lastResetDay = DailyClock.today();
    }

    /** 清空全部数据（总计与今日）。 */
    public synchronized void resetAll() {
        resetDailyData();
        this.totalAfkTime = 0;
        this.totalXpGained = 0;
        this.totalMoneyGained = 0.0;
        this.totalPointGained = 0;
        this.pondAfkTimes.clear();
    }

    private static double roundMoney(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
