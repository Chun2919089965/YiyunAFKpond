package com.yiyunafkpond.ui;

/**
 * BossBar 按哪个每日上限显示进度。
 * <p>
 * 本池上限和全服上限都会截断奖励，真正先卡住玩家的是"剩余额度更少"的那个，
 * 所以两个都有时显示剩余更少的一个（剩余相同时显示本池）。
 *
 * @param scope 按本池还是全服上限计算
 * @param today 对应范围内今天已获得的数量（全服 = 各池合计）
 * @param max   对应的上限
 */
public record LimitView(Scope scope, double today, double max) {

    public enum Scope { POND, SERVER }

    /**
     * @param pondToday   今天在本池获得的数量
     * @param pondMax     本池每日上限，0 或负数表示不限
     * @param serverToday 今天在所有池合计获得的数量
     * @param serverMax   全服每日上限，0 或负数表示不限
     * @return 应该显示的上限；两个都不限时返回 null
     */
    public static LimitView pick(double pondToday, double pondMax, double serverToday, double serverMax) {
        boolean pondLimited = pondMax > 0;
        boolean serverLimited = serverMax > 0;
        if (!pondLimited && !serverLimited) return null;
        if (!serverLimited) return new LimitView(Scope.POND, pondToday, pondMax);
        if (!pondLimited) return new LimitView(Scope.SERVER, serverToday, serverMax);
        double pondLeft = pondMax - pondToday;
        double serverLeft = serverMax - serverToday;
        return serverLeft < pondLeft
                ? new LimitView(Scope.SERVER, serverToday, serverMax)
                : new LimitView(Scope.POND, pondToday, pondMax);
    }

    /** 进度 0~1。 */
    public double progress() {
        if (max <= 0) return 0;
        return Math.min(1.0, Math.max(0.0, today / max));
    }

    /** 是否已经领满。 */
    public boolean full() {
        return today >= max;
    }
}
