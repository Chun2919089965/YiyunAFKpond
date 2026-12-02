package com.yiyunafkpond.config;

import com.yiyunafkpond.security.SecurityManager;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsTest {

    @Test
    void bundledConfigLoadsWithoutWarnings() {
        Settings settings = new Settings(TestResources.bundled("config.yml"));
        assertTrue(settings.getWarnings().isEmpty(), () -> "默认配置不应有警告: " + settings.getWarnings());
        assertEquals(SecurityManager.InterceptMode.RESTRICTED, settings.interceptMode);
        assertTrue(settings.ignoredCauses.contains(TeleportCause.DISMOUNT));
        assertEquals(Settings.NotifyChannel.ACTIONBAR, settings.rewardChannel);
        assertEquals(2, settings.leaveGraceSeconds);
        assertEquals(1.0, settings.seatTolerance);
        assertEquals(LocalTime.MIDNIGHT, settings.resetTime);
    }

    @Test
    void invalidValuesFallBackWithReadableWarnings() {
        YamlConfiguration config = TestResources.yaml("""
                presence:
                  leave-grace: soon
                  seat-tolerance: 9
                daily-reset:
                  time: "25:99"
                display:
                  notify:
                    rewards: popup
                  bossbar:
                    style: FANCY
                security:
                  teleport-intercept:
                    mode: banana
                    ignored-causes: [ENDER_PEARL, NOT_A_CAUSE]
                """);
        Settings settings = new Settings(config);
        assertEquals(2, settings.leaveGraceSeconds);
        assertEquals(1.0, settings.seatTolerance);
        assertEquals(LocalTime.MIDNIGHT, settings.resetTime);
        assertEquals(Settings.NotifyChannel.ACTIONBAR, settings.rewardChannel);
        assertEquals(SecurityManager.InterceptMode.RESTRICTED, settings.interceptMode);
        assertEquals(1, settings.ignoredCauses.size());
        assertEquals(7, settings.getWarnings().size(), () -> String.join("\n", settings.getWarnings()));
        assertTrue(settings.getWarnings().stream().allMatch(w -> w.startsWith("config.yml → ")));
    }

    @Test
    void parsesDurationsAndSounds() {
        YamlConfiguration config = TestResources.yaml("""
                presence:
                  check-interval: 2s
                  leave-grace: 1m
                display:
                  sounds:
                    enter: "minecraft:block.note_block.chime:0.5:1.2"
                    leave: ""
                """);
        Settings settings = new Settings(config);
        assertEquals(40, settings.checkIntervalTicks);
        assertEquals(60, settings.leaveGraceSeconds);
        assertEquals("minecraft:block.note_block.chime", settings.enterSound.key());
        assertEquals(0.5f, settings.enterSound.volume());
        assertEquals(1.2f, settings.enterSound.pitch());
        assertEquals(null, settings.leaveSound);
    }
}
