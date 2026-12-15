package com.yiyunafkpond.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LimitViewTest {

    @Test
    void noLimitsAtAll() {
        assertNull(LimitView.pick(100, 0, 500, 0));
    }

    @Test
    void onlyOneSideLimited() {
        LimitView pond = LimitView.pick(300, 2000, 900, 0);
        assertEquals(LimitView.Scope.POND, pond.scope());
        assertEquals(300, pond.today());
        assertEquals(2000, pond.max());

        LimitView server = LimitView.pick(300, 0, 900, 100000);
        assertEquals(LimitView.Scope.SERVER, server.scope());
        assertEquals(900, server.today(), "全服进度按各池合计计算");
        assertEquals(100000, server.max());
    }

    @Test
    void showsWhicheverRunsOutFirst() {
        // 本池还剩 1700，全服只剩 100：全服先卡住
        LimitView view = LimitView.pick(300, 2000, 900, 1000);
        assertEquals(LimitView.Scope.SERVER, view.scope());
        assertEquals(0.9, view.progress(), 1e-9);

        // 本池还剩 200，全服还剩 80000：本池先卡住
        view = LimitView.pick(4800, 5000, 20000, 100000);
        assertEquals(LimitView.Scope.POND, view.scope());

        // 剩余相同时显示本池
        assertEquals(LimitView.Scope.POND, LimitView.pick(0, 100, 900, 1000).scope());
    }

    @Test
    void progressAndFull() {
        LimitView view = LimitView.pick(2500, 2000, 0, 0);
        assertEquals(1.0, view.progress());
        assertTrue(view.full());
        assertFalse(LimitView.pick(10, 2000, 0, 0).full());
    }
}
