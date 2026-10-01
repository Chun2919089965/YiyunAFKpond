package com.yiyunafkpond.security;

import org.bukkit.event.player.PlayerTeleportEvent;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityManagerTest {

    @Test
    void ipLimitDoesNotCountThePlayerBeingChecked() {
        UUID currentPlayer = UUID.randomUUID();
        UUID otherPlayer = UUID.randomUUID();

        assertEquals(0, SecurityManager.countOtherPlayers(Set.of(currentPlayer), currentPlayer));
        assertEquals(1, SecurityManager.countOtherPlayers(
                Set.of(currentPlayer, otherPlayer), currentPlayer));
    }

    @Test
    void handlesMissingIpPoolIndex() {
        assertEquals(0, SecurityManager.countOtherPlayers(null, UUID.randomUUID()));
        assertEquals(0, SecurityManager.countOtherPlayers(Set.of(), UUID.randomUUID()));
    }

    @Test
    void resolvesInterceptModeFromConfiguredValue() {
        assertEquals(SecurityManager.InterceptMode.ALL, SecurityManager.resolveInterceptMode("all", false));
        assertEquals(SecurityManager.InterceptMode.RESTRICTED, SecurityManager.resolveInterceptMode(" Restricted ", true));
        assertEquals(SecurityManager.InterceptMode.REDIRECT, SecurityManager.resolveInterceptMode("redirect", false));
        assertEquals(SecurityManager.InterceptMode.OFF, SecurityManager.resolveInterceptMode("off", true));
    }

    @Test
    void fallsBackToLegacyEnabledWhenModeMissingOrInvalid() {
        // 未配置 mode：按旧版 enabled 布尔值回退
        assertEquals(SecurityManager.InterceptMode.ALL, SecurityManager.resolveInterceptMode(null, true));
        assertEquals(SecurityManager.InterceptMode.OFF, SecurityManager.resolveInterceptMode(" ", false));
        // 非法 mode 值同样回退旧版行为
        assertEquals(SecurityManager.InterceptMode.ALL, SecurityManager.resolveInterceptMode("banana", true));
        assertEquals(SecurityManager.InterceptMode.OFF, SecurityManager.resolveInterceptMode("banana", false));
    }

    @Test
    void parsesIgnoredTeleportCausesSkippingInvalidEntries() {
        Set<PlayerTeleportEvent.TeleportCause> causes = SecurityManager.parseIgnoredCauses(
                java.util.Arrays.asList("ender_pearl", "CHORUS_FRUIT", "not-a-cause", " ", null));
        assertEquals(EnumSet.of(PlayerTeleportEvent.TeleportCause.ENDER_PEARL,
                PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT), causes);

        assertTrue(SecurityManager.parseIgnoredCauses(null).isEmpty());
        assertTrue(SecurityManager.parseIgnoredCauses(List.of()).isEmpty());
    }
}
