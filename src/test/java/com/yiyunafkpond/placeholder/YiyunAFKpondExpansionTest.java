package com.yiyunafkpond.placeholder;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class YiyunAFKpondExpansionTest {

    @Test
    void splitsSimplePondIdAndProperty() {
        assertArrayEquals(new String[]{"current", "online"},
                YiyunAFKpondExpansion.splitPondIdentifier("pond_current_online"));
        assertArrayEquals(new String[]{"vip-pool", "today-money"},
                YiyunAFKpondExpansion.splitPondIdentifier("pond_vip-pool_today-money"));
    }

    @Test
    void supportsPondIdsContainingUnderscores() {
        assertArrayEquals(new String[]{"vip_pool", "today-xp"},
                YiyunAFKpondExpansion.splitPondIdentifier("pond_vip_pool_today-xp"));
        assertArrayEquals(new String[]{"a_b_c", "xp-rate"},
                YiyunAFKpondExpansion.splitPondIdentifier("pond_a_b_c_xp-rate"));
    }

    @Test
    void rejectsMalformedPondPlaceholders() {
        assertNull(YiyunAFKpondExpansion.splitPondIdentifier(null));
        assertNull(YiyunAFKpondExpansion.splitPondIdentifier("afk"));
        assertNull(YiyunAFKpondExpansion.splitPondIdentifier("pond_"));
        assertNull(YiyunAFKpondExpansion.splitPondIdentifier("pond_current"));
        assertNull(YiyunAFKpondExpansion.splitPondIdentifier("pond_current_"));
        assertNull(YiyunAFKpondExpansion.splitPondIdentifier("pond__online"));
    }
}
