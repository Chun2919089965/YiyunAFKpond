package com.yiyunafkpond.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigMigratorTest {

    private static final String OLD_CONFIG = """
            core:
              debug: true
              presence-reconcile-interval: 3
            storage:
              type: mysql
              prefix: myafk_
              mysql:
                host: db.local
                useConnectionPool: false
                pool-size: 20
            libraries:
              download:
                repositories:
                  - "https://example.com/maven/"
            server-limits:
              total-exp-daily: 500
            reset:
              time: "04:00"
            display:
              player-message-mode: actionbar
              bossbar:
                hide-when-max: false
                exp:
                  title: "&a自定义经验 {pond_today_exp}"
                money:
                  title: "&#87CEEB【{pool_name}】 &#B0E0E6金币: &#ADD8E6{pond_today_money}/&#87CEEB{pond_money_max}"
            security:
              teleport-intercept:
                enabled: true
                ignored-causes: [ENDER_PEARL]
            """;

    @Test
    void movesOldKeysIntoNewLayout() {
        YamlConfiguration old = TestResources.yaml(OLD_CONFIG);
        YamlConfiguration fresh = TestResources.bundled("config.yml");
        Map<String, String> texts = new LinkedHashMap<>();
        ConfigMigrator.migrateConfig(old, fresh, texts);

        assertEquals(2, fresh.getInt("config-version"));
        assertTrue(fresh.getBoolean("general.debug"));
        assertEquals(3, fresh.getInt("presence.check-interval"));
        assertEquals("mysql", fresh.getString("storage.type"));
        assertEquals("myafk_", fresh.getString("storage.table-prefix"));
        assertEquals("db.local", fresh.getString("storage.mysql.host"));
        assertFalse(fresh.getBoolean("storage.mysql.pool.enabled"));
        assertEquals(20, fresh.getInt("storage.mysql.pool.max-size"));
        assertEquals(List.of("https://example.com/maven/"), fresh.getStringList("storage.library-download.mirrors"));
        assertEquals(500, fresh.getInt("server-daily-limit.exp"));
        assertEquals("04:00", fresh.getString("daily-reset.time"));
        assertFalse(fresh.getBoolean("display.bossbar.hide-when-full"));
        assertEquals("actionbar", fresh.getString("display.notify.enter-leave"));
        // 未写的项保留新默认值
        assertEquals(100000, fresh.getInt("server-daily-limit.money"));
    }

    @Test
    void mapsLegacyTeleportSwitchAndAddsDismount() {
        YamlConfiguration old = TestResources.yaml(OLD_CONFIG);
        YamlConfiguration fresh = TestResources.bundled("config.yml");
        ConfigMigrator.migrateConfig(old, fresh, new LinkedHashMap<>());

        assertEquals("all", fresh.getString("security.teleport-intercept.mode"));
        assertEquals(List.of("ENDER_PEARL", "DISMOUNT"), fresh.getStringList("security.teleport-intercept.ignored-causes"));
    }

    @Test
    void onlyCustomizedTextsAreCarriedOver() {
        YamlConfiguration old = TestResources.yaml(OLD_CONFIG);
        Map<String, String> texts = new LinkedHashMap<>();
        ConfigMigrator.migrateConfig(old, TestResources.bundled("config.yml"), texts);

        assertEquals("&a自定义经验 {pond_today_exp}", texts.get("bossbar.exp"));
        assertFalse(texts.containsKey("bossbar.money"), "未修改过的旧默认文字应改用新默认文字");
    }

    @Test
    void migratesCustomizedMessagesAndPlaceholders() {
        YamlConfiguration old = TestResources.yaml("""
                player:
                  no-permission: "&c进不去！"
                  teleport-intercept: "&#6CA6CD不能直接传送到挂机池区域！&#ADD8E6请步行进入挂机池~"
                  item-inventory-full: "&c背包满了 %item_name% x%amount%"
                """);
        YamlConfiguration fresh = TestResources.bundled("messages.yml");
        String defaultBlocked = fresh.getString("teleport.blocked");
        ConfigMigrator.migrateMessages(old, fresh);

        assertEquals("&c进不去！", fresh.getString("pond.no-permission"));
        assertEquals(defaultBlocked, fresh.getString("teleport.blocked"));
        assertEquals("&c背包满了 {item} x{amount}", fresh.getString("reward.inventory-full"));
    }

    @Test
    void completesMissingKeysWithoutTouchingExistingOnes() {
        YamlConfiguration defaults = TestResources.bundled("config.yml");
        YamlConfiguration user = TestResources.yaml("""
                config-version: 2
                general:
                  debug: true
                display:
                  bossbar: false
                """);
        assertTrue(ConfigMigrator.complete(user, defaults, Set.of()));
        assertTrue(user.getBoolean("general.debug"));
        assertTrue(user.contains("presence.seat-tolerance", true));
        assertFalse(user.isConfigurationSection("display.bossbar"), "服主写成单值的节点不应被改结构");
        assertFalse(ConfigMigrator.complete(user, defaults, Set.of()), "第二次补全不应再有改动");
    }

    @Test
    void refreshesOnlyUntouchedOldDefaultTexts() {
        YamlConfiguration defaults = TestResources.bundled("messages.yml");
        String oldExp = ConfigMigrator.REVISED_MESSAGE_DEFAULTS.get("bossbar.exp").get(0);
        YamlConfiguration user = TestResources.yaml("""
                config-version: 2
                bossbar:
                  money: "<gold>我自己改的金币条 {today}/{max}"
                """);
        user.set("bossbar.exp", oldExp);

        assertTrue(ConfigMigrator.refreshUnchangedDefaults(user, defaults, ConfigMigrator.REVISED_MESSAGE_DEFAULTS));
        assertEquals(defaults.getString("bossbar.exp"), user.getString("bossbar.exp"), "没改过的旧默认文字换成新版");
        assertTrue(user.getString("bossbar.exp").contains("{scope}"));
        assertEquals("<gold>我自己改的金币条 {today}/{max}", user.getString("bossbar.money"), "改过的文字保持不动");
        assertFalse(ConfigMigrator.refreshUnchangedDefaults(user, defaults, ConfigMigrator.REVISED_MESSAGE_DEFAULTS));
    }

    @Test
    void revisedDefaultsStillExistInBundledMessages() {
        YamlConfiguration defaults = TestResources.bundled("messages.yml");
        for (String key : ConfigMigrator.REVISED_MESSAGE_DEFAULTS.keySet()) {
            assertTrue(defaults.isString(key), "messages.yml 缺少 " + key);
            assertFalse(ConfigMigrator.REVISED_MESSAGE_DEFAULTS.get(key).contains(defaults.getString(key)),
                    key + " 的新默认文字不应和旧默认文字相同");
        }
    }

    @Test
    void bundledFilesAreCurrentVersion() {
        assertEquals(ConfigMigrator.CONFIG_VERSION, TestResources.bundled("config.yml").getInt("config-version"));
        assertEquals(ConfigMigrator.CONFIG_VERSION, TestResources.bundled("messages.yml").getInt("config-version"));
        assertEquals(ConfigMigrator.CONFIG_VERSION, TestResources.bundled("ponds.yml").getInt("config-version"));
    }
}
