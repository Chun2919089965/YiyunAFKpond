package com.yiyunafkpond.reward;

/**
 * 玩家在某个池里的一次挂机会话：记录每种奖励已经累计了多少秒。
 * <p>
 * 奖励按"玩家在池内连续待满一个间隔"发放，而不是全池共用一个定时器，
 * 这样临近发奖时才走进池子的玩家拿不到整份奖励。
 */
public final class RewardSession {
    public enum Kind { EXP, MONEY, POINTS, ITEMS, COMMANDS }

    private final String pondId;
    private final long[] elapsed = new long[Kind.values().length];
    private final long startedAt = System.currentTimeMillis();

    public RewardSession(String pondId) {
        this.pondId = pondId;
    }

    public String getPondId() {
        return pondId;
    }

    public long getStartedAt() {
        return startedAt;
    }

    /**
     * 累计 1 秒。
     *
     * @return 是否到了发放时间（到点后计时归零）
     */
    public synchronized boolean tick(Kind kind, long intervalSeconds) {
        long interval = Math.max(1L, intervalSeconds);
        int index = kind.ordinal();
        elapsed[index]++;
        if (elapsed[index] >= interval) {
            elapsed[index] = 0;
            return true;
        }
        return false;
    }

    /** 距离下一次发放还有多少秒。 */
    public synchronized long remaining(Kind kind, long intervalSeconds) {
        long interval = Math.max(1L, intervalSeconds);
        return Math.max(1L, interval - elapsed[kind.ordinal()]);
    }

    /** 这一轮已经累计了多少秒。 */
    public synchronized long elapsed(Kind kind) {
        return elapsed[kind.ordinal()];
    }

    /** 奖励关闭时清零，避免重新开启后立刻发放。 */
    public synchronized void reset(Kind kind) {
        elapsed[kind.ordinal()] = 0;
    }
}
