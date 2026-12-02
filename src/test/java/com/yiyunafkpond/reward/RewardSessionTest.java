package com.yiyunafkpond.reward;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RewardSessionTest {

    @Test
    void firesOnlyAfterAFullInterval() {
        RewardSession session = new RewardSession("pool");
        for (int i = 0; i < 4; i++) {
            assertFalse(session.tick(RewardSession.Kind.EXP, 5));
        }
        assertEquals(1, session.remaining(RewardSession.Kind.EXP, 5));
        assertTrue(session.tick(RewardSession.Kind.EXP, 5));
        assertEquals(5, session.remaining(RewardSession.Kind.EXP, 5));
    }

    @Test
    void kindsAreIndependent() {
        RewardSession session = new RewardSession("pool");
        assertTrue(session.tick(RewardSession.Kind.MONEY, 1));
        assertFalse(session.tick(RewardSession.Kind.POINTS, 2));
        assertTrue(session.tick(RewardSession.Kind.POINTS, 2));
    }

    @Test
    void shrinkingTheIntervalFiresImmediately() {
        RewardSession session = new RewardSession("pool");
        for (int i = 0; i < 10; i++) session.tick(RewardSession.Kind.ITEMS, 60);
        assertTrue(session.tick(RewardSession.Kind.ITEMS, 5));
    }
}
