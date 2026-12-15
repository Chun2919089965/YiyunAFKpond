package com.yiyunafkpond.config;

import com.yiyunafkpond.security.SecurityManager;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    void serverDailyLimitSupportsOffZeroAndNumbers() {
        Settings bundled = new Settings(TestResources.bundled("config.yml"));
        assertFalse(bundled.serverExp.disabled());
        assertFalse(bundled.serverExp.limited(), "默认经验全服不限");
        assertEquals(100000, bundled.serverMoney.max());
        assertFalse(bundled.bossbarHideWhenUnlimited, "默认在没有上限时显示倒计时进度");

        YamlConfiguration config = TestResources.yaml("""
                server-daily-limit:
                  exp: off
                  money: "关闭"
                  points: -1
                """);
        Settings settings = new Settings(config);
        assertTrue(settings.serverExp.disabled(), "不带引号的 off 会被 YAML 读成 false，也应视为禁用");
        assertTrue(settings.serverMoney.disabled());
        assertFalse(settings.serverPoints.disabled());
        assertFalse(settings.serverPoints.limited(), "负数按不限处理");
        assertTrue(settings.getWarnings().isEmpty(), settings.getWarnings()::toString);

        settings = new Settings(TestResources.yaml("""
                server-daily-limit:
                  exp: "2000"
                  money: 12.5
                  points: lots
                """));
        assertEquals(2000, settings.serverExp.max());
        assertEquals(12.5, settings.serverMoney.max());
        assertFalse(settings.serverPoints.limited());
        assertFalse(settings.serverPoints.disabled());
        assertEquals(1, settings.getWarnings().size(), settings.getWarnings()::toString);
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
