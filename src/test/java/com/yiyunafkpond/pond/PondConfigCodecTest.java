package com.yiyunafkpond.pond;

import com.yiyunafkpond.config.YamlSync;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PondConfigCodecTest {

    private static ConfigurationSection section(String yaml) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        return config;
    }

    @Test
    void readsCurrentFormat() throws Exception {
        List<String> warnings = new ArrayList<>();
        Pond pond = PondConfigCodec.readV2("vip", section("""
                name: "VIP挂机池"
                region:
                  world: world
                  min: [10, 60, 10]
                  max: [0, 70, 0]
                permission: yiyunafkpond.pool.vip
                rewards:
                  exp:
                    every: 10s
                    amount: 5-20
                    daily-limit: 2000
                  money:
                    every: 1m
                    amount: 8.5
                    multiplier: 2
                  commands:
                    every: 2m
                    run: ["say hi {player}"]
                messages:
                  enter: "&a欢迎"
                """), null, "world", warnings::add);

        assertTrue(warnings.isEmpty(), warnings::toString);
        assertEquals("VIP挂机池", pond.getName());
        assertEquals(0, pond.getMinX());
        assertEquals(10, pond.getMaxX());
        assertEquals(60, pond.getMinY());
        assertEquals("yiyunafkpond.pool.vip", pond.getRequiredPermission());
        assertTrue(pond.isExpEnabled());
        assertEquals(10, pond.getExpInterval());
        assertEquals("random", pond.getExpRewardMode());
        assertEquals(20, pond.getExpRandomMax());
        assertEquals(2000, pond.getExpMaxDaily());
        assertTrue(pond.isMoneyEnabled());
        assertEquals("fixed", pond.getMoneyRewardMode());
        assertEquals(8.5, pond.getMoneyFixedAmount());
        assertEquals(2.0, pond.getMoneyRate());
        assertFalse(pond.isPointEnabled(), "没写的奖励默认不开启");
        assertFalse(pond.getItemRewardSettings().isEnabled());
        assertEquals(List.of("say hi {player}"), pond.getCommands());
        assertEquals(120, pond.getCommandInterval());
        assertEquals("&a欢迎", pond.getMessageOverride("enter"));
        assertNull(pond.getMessageOverride("leave"));
    }

    @Test
    void invalidValuesProduceWarningsWithPaths() throws Exception {
        List<String> warnings = new ArrayList<>();
        Pond pond = PondConfigCodec.readV2("a", section("""
                region: { world: world, min: [0, 0, 0], max: [1, 1, 1] }
                rewards:
                  exp: { every: soon, amount: lots, multiplier: -1 }
                messages:
                  hello: "x"
                """), null, "world", warnings::add);
        assertEquals(5, pond.getExpInterval());
        assertEquals(1.0, pond.getXpRate());
        assertEquals(4, warnings.size(), warnings::toString);
        assertTrue(warnings.get(0).startsWith("ponds.a.rewards.exp.every"));
    }

    @Test
    void missingRegionSkipsPond() throws Exception {
        List<String> warnings = new ArrayList<>();
        assertNull(PondConfigCodec.readV2("a", section("name: x"), null, "world", warnings::add));
        assertEquals(1, warnings.size());
    }

    @Test
    void writesOnlyWhatIsNeededAndRoundTrips() throws Exception {
        Pond pond = new Pond("p", "池", null, new org.bukkit.Location(null, 0, 60, 0), new org.bukkit.Location(null, 9, 65, 9));
        pond.setWorldName("world");
        Map<String, Object> written = PondConfigCodec.write(pond);

        assertFalse(written.containsKey("messages"), "未覆盖文字时不应写 messages");
        assertFalse(written.containsKey("permission"));
        @SuppressWarnings("unchecked")
        Map<String, Object> rewards = (Map<String, Object>) written.get("rewards");
        assertTrue(rewards.containsKey("exp"));
        assertTrue(rewards.containsKey("money"));
        assertFalse(rewards.containsKey("points"), "未开启且是默认值的奖励不写出");

        YamlConfiguration yaml = new YamlConfiguration();
        YamlSync.sync(yaml.createSection("p"), written);
        Pond reread = PondConfigCodec.readV2("p", yaml.getConfigurationSection("p"), null, "world", w -> {
            throw new AssertionError(w);
        });
        assertEquals(pond.getExpRange(), reread.getExpRange());
        assertEquals(pond.getMoneyRange(), reread.getMoneyRange());
        assertEquals(pond.getExpInterval(), reread.getExpInterval());
        assertEquals(pond.isPointEnabled(), reread.isPointEnabled());
        assertEquals(9, reread.getMaxX());
        assertFalse(written.containsKey("custom-rewards"), "没有自定义数值时不写");
    }

    @Test
    void customRewardsSurviveMigrationAndRoundTrip() throws Exception {
        Pond legacy = PondConfigCodec.readV1("old", section("""
                name: old
                world: world
                minPoint: {x: 0, y: 60, z: 0}
                maxPoint: {x: 5, y: 65, z: 5}
                customRewards:
                  gems: 3
                  tokens: 1.5
                """), null, "world", w -> { });
        Map<String, Object> written = PondConfigCodec.write(legacy);
        assertTrue(written.containsKey("custom-rewards"), "1.0.x 的 customRewards 升级后应保留");

        YamlConfiguration yaml = new YamlConfiguration();
        YamlSync.sync(yaml.createSection("old"), written);
        Pond reread = PondConfigCodec.readV2("old", yaml.getConfigurationSection("old"), null, "world", w -> {
            throw new AssertionError(w);
        });
        assertEquals(Map.of("gems", 3.0, "tokens", 1.5), Map.copyOf(reread.getCustomRewards()));
    }

    @Test
    void migratesLegacyPondAndDropsOldDefaultTexts() throws Exception {
        List<String> warnings = new ArrayList<>();
        Pond pond = PondConfigCodec.readV1("old", section("""
                name: "老池"
                world: world
                minPoint: { x: 100.5, y: 60.0, z: 100.5 }
                maxPoint: { x: 120.5, y: 75.0, z: 120.5 }
                expDistributionMode: continuous
                expRewardMode: fixed
                expFixedAmount: 7
                moneyEnabled: false
                pointEnabled: true
                pointInterval: 90
                requiredPermission: null
                enterMessage: "&#87CEEB(✧ω✧) 欢迎来到 &#B0E0E6老池 &#87CEEB挂机池~(～￣▽￣)～"
                leaveMessage: "&c自定义离开"
                expRewardMessage: "&a经验 +{xp_amount}"
                """), null, "world", warnings::add);

        assertTrue(warnings.isEmpty(), warnings::toString);
        assertEquals(100, pond.getMinX());
        assertEquals(120, pond.getMaxX());
        assertEquals(1, pond.getExpInterval(), "continuous 应转换为每秒发放");
        assertEquals("fixed", pond.getExpRewardMode());
        assertEquals(7, pond.getExpFixedAmount());
        assertFalse(pond.isMoneyEnabled());
        assertTrue(pond.isPointEnabled());
        assertEquals(90, pond.getPointInterval());
        assertNull(pond.getRequiredPermission());
        assertNull(pond.getMessageOverride("enter"), "旧版自动生成的默认文字应改用新默认文字");
        assertEquals("&c自定义离开", pond.getMessageOverride("leave"));
        assertEquals("&a经验 +{amount}", pond.getMessageOverride("exp-reward"));
    }

    @Test
    void acceptsCoordinatesAsTextOrList() throws Exception {
        List<String> warnings = new ArrayList<>();
        Pond text = PondConfigCodec.readV2("a", section("""
                region: { world: world, min: "1, 60, -3", max: "4 70 8" }
                teleport-entry: "2.5, 61, 0, 90, 0"
                """), null, "world", warnings::add);
        assertTrue(warnings.isEmpty(), warnings::toString);
        assertEquals(1, text.getMinX());
        assertEquals(-3, text.getMinZ());
        assertEquals(8, text.getMaxZ());
        assertEquals(2.5, text.getTeleportEntryPoint().getX());
        assertEquals(90f, text.getTeleportEntryPoint().getYaw());
        assertEquals("1, 60, -3", PondConfigCodec.write(text).get("region") instanceof Map<?, ?> region ? region.get("min") : null);
    }

    @Test
    void percentAcceptsSeveralForms() {
        assertEquals(25.0, PondConfigCodec.percent("25%"));
        assertEquals(25.0, PondConfigCodec.percent("25"));
        assertEquals(25.0, PondConfigCodec.percent(25));
    }
}
