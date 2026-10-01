package com.yiyunafkpond.pond;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PondManagerTest {

    @Test
    void acceptsLowercaseIdsWithUnderscoreAndHyphen() {
        assertTrue(PondManager.isValidPondId("vip-pool"));
        assertTrue(PondManager.isValidPondId("vip_pool"));
        assertTrue(PondManager.isValidPondId("p1"));
        assertTrue(PondManager.isValidPondId("x".repeat(64)));
    }

    @Test
    void rejectsInvalidPondIds() {
        assertFalse(PondManager.isValidPondId(null));
        assertFalse(PondManager.isValidPondId(""));
        assertFalse(PondManager.isValidPondId("VIP"));
        assertFalse(PondManager.isValidPondId("a.b"));
        assertFalse(PondManager.isValidPondId("../etc"));
        assertFalse(PondManager.isValidPondId("a b"));
        assertFalse(PondManager.isValidPondId("a:b"));
        assertFalse(PondManager.isValidPondId("a\\b"));
        assertFalse(PondManager.isValidPondId("x".repeat(65)));
    }
}
