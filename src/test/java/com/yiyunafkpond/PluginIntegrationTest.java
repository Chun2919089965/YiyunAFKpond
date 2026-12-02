package com.yiyunafkpond;

import be.seeseemelk.mockbukkit.MockBukkit;
import be.seeseemelk.mockbukkit.ServerMock;
import be.seeseemelk.mockbukkit.WorldMock;
import be.seeseemelk.mockbukkit.command.ConsoleCommandSenderMock;
import be.seeseemelk.mockbukkit.entity.PlayerMock;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.util.ColorUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 在 MockBukkit 模拟服务器上加载整个插件，验证启动、旧配置迁移、命令、进出池、坐椅子和发奖。
 */
class PluginIntegrationTest {
    private ServerMock server;
    private WorldMock world;
    private YiyunAFKpond plugin;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private void start(Map<String, String> files) throws IOException {
        plugin = MockBukkit.load(YiyunAFKpond.class);
        if (!files.isEmpty()) {
            server.getPluginManager().disablePlugin(plugin);
            File folder = plugin.getDataFolder();
            for (String name : List.of("config.yml", "messages.yml", "ponds.yml")) {
                Files.deleteIfExists(new File(folder, name).toPath());
            }
            for (Map.Entry<String, String> file : files.entrySet()) {
                File target = new File(folder, file.getKey());
                target.getParentFile().mkdirs();
                Files.writeString(target.toPath(), file.getValue(), StandardCharsets.UTF_8);
            }
            server.getPluginManager().enablePlugin(plugin);
        }
        server.getScheduler().performTicks(10);
        assertTrue(plugin.isFullyInitialized(), "插件应完成初始化");
    }

    private String read(String name) throws IOException {
        return Files.readString(new File(plugin.getDataFolder(), name).toPath(), StandardCharsets.UTF_8);
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private List<String> drain(ConsoleCommandSenderMock console) {
        List<String> lines = new ArrayList<>();
        Component next;
        while ((next = console.nextComponentMessage()) != null) {
            lines.add(plain(next));
        }
        return lines;
    }

    private List<String> drain(PlayerMock player) {
        List<String> lines = new ArrayList<>();
        Component next;
        while ((next = player.nextComponentMessage()) != null) {
            lines.add(plain(next));
        }
        return lines;
    }

    private List<String> run(String command) {
        ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) server.getConsoleSender();
        drain(console);
        server.dispatchCommand(console, command);
        server.getScheduler().performTicks(2);
        return drain(console);
    }

    /** MockBukkit 没有实现带经验修补参数的 giveExp，这里补上。 */
    private static final class TestPlayer extends PlayerMock {
        TestPlayer(ServerMock server, String name) {
            super(server, name);
        }

        @Override
        public void giveExp(int amount, boolean applyMending) {
            giveExp(amount);
        }
    }

    private PlayerMock addPlayer(String name) {
        PlayerMock player = new TestPlayer(server, name);
        server.addPlayer(player);
        return player;
    }

    private static boolean anyContains(List<String> lines, String text) {
        return lines.stream().anyMatch(line -> line.contains(text));
    }

    // ==================== 启动与迁移 ====================

    @Test
    void freshInstallCreatesCurrentFiles() throws IOException {
        start(Map.of());
        assertTrue(read("config.yml").contains("config-version: 2"));
        assertTrue(read("messages.yml").contains("config-version: 2"));
        assertTrue(read("ponds.yml").contains("config-version: 2"));
        assertNotNull(plugin.getPondManager().getPond("example"));
        assertFalse(plugin.getPondManager().getPond("example").isEnabled());
    }

    @Test
    void upgradesLegacyFilesAndKeepsCustomizations() throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("config.yml", """
                core:
                  debug: false
                storage:
                  type: yaml
                server-limits:
                  total-exp-daily: 777
                reset:
                  enabled: true
                  time: "04:00"
                display:
                  player-message-mode: chat
                  bossbar:
                    style: NOTCHED_10
                security:
                  teleport-intercept:
                    mode: all
                stats:
                  bstats-enabled: false
                """);
        files.put("messages.yml", """
                player:
                  no-permission: "&c这里不让进"
                  teleport-intercept: "&#6CA6CD不能直接传送到挂机池区域！&#ADD8E6请步行进入挂机池~"
                """);
        files.put("ponds.yml", """
                # 老服主的注释
                ponds:
                  vip_pool:
                    name: '&6VIP池'
                    world: world
                    minPoint: {x: 100.5, y: 60.0, z: 100.5}
                    maxPoint: {x: 120.5, y: 75.0, z: 120.5}
                    enabled: true
                    xpRate: 1.5
                    expInterval: 10
                    expRandomMin: 5
                    expRandomMax: 20
                    expMaxDaily: 2000
                    moneyRewardMode: fixed
                    moneyFixedAmount: 12.5
                    moneyInterval: 60
                    moneyMaxDaily: 6666.0
                    pointEnabled: false
                    pointInterval: 0
                    itemReward:
                      enabled: true
                      interval: 120
                      selection: {rolls: 2, chance: 50.0}
                      maxSuccessfulRollsDaily: 10
                      overflow: drop
                      entries: {}
                    commands:
                      - say {player} 在 {pool_name} 挂机
                    commandInterval: 300
                    requiredPermission: yiyunafkpond.pool.vip
                    teleport-entry-point: {x: 110.0, y: 61.0, z: 99.0}
                    enterMessage: '&a欢迎来到VIP池！'
                    leaveMessage: '&#87CEEB(｡･ω･｡)ﾉ 感谢使用 &#B0E0E6&6VIP池 &#87CEEB挂机池，期待下次光临~'
                  missing_world_pool:
                    name: 地狱池
                    world: world_nether
                    minPoint: {x: 0, y: 50, z: 0}
                    maxPoint: {x: 5, y: 55, z: 5}
                """);
        start(files);

        // config.yml
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "config.yml"));
        assertEquals(2, config.getInt("config-version"));
        assertEquals(777, config.getInt("server-daily-limit.exp"));
        assertEquals("04:00", config.getString("daily-reset.time"));
        assertEquals("NOTCHED_10", config.getString("display.bossbar.style"));
        assertEquals("all", config.getString("security.teleport-intercept.mode"));
        assertFalse(config.getBoolean("general.bstats"));
        assertTrue(new File(plugin.getDataFolder(), "config.yml.v1.bak").exists());

        // messages.yml：改过的文字保留，没改过的用新默认值
        YamlConfiguration messages = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "messages.yml"));
        assertEquals("&c这里不让进", messages.getString("pond.no-permission"));
        assertFalse(messages.getString("teleport.blocked").contains("6CA6CD"));
        assertTrue(new File(plugin.getDataFolder(), "messages.yml.v1.bak").exists());

        // ponds.yml
        String ponds = read("ponds.yml");
        assertTrue(ponds.contains("config-version: 2"));
        assertTrue(ponds.contains("rewards:"));
        assertFalse(ponds.contains("minPoint"));
        assertTrue(ponds.contains("missing_world_pool"), "世界未加载的池也要保留在文件里");
        assertTrue(new File(plugin.getDataFolder(), "ponds.yml.v1.bak").exists());

        Pond vip = plugin.getPondManager().getPond("vip_pool");
        assertNotNull(vip);
        assertEquals(100, vip.getMinX());
        assertEquals(120, vip.getMaxX());
        assertEquals(1.5, vip.getXpRate());
        assertEquals(10, vip.getExpInterval());
        assertEquals("fixed", vip.getMoneyRewardMode());
        assertEquals(12.5, vip.getMoneyFixedAmount());
        assertFalse(vip.isPointEnabled());
        assertTrue(vip.getItemRewardSettings().isEnabled());
        assertEquals(2, vip.getItemRewardSettings().getRolls());
        assertEquals(List.of("say {player} 在 {pool_name} 挂机"), vip.getCommands());
        assertEquals("yiyunafkpond.pool.vip", vip.getRequiredPermission());
        assertNotNull(vip.getTeleportEntryPoint());
        assertEquals("&a欢迎来到VIP池！", vip.getMessageOverride("enter"));
        assertNull(vip.getMessageOverride("leave"), "旧版自动生成的离开提示应改用新默认文字");

        Pond nether = plugin.getPondManager().getPond("missing_world_pool");
        assertNotNull(nether);
        assertNull(nether.getWorld());

        // 世界后加载时自动生效
        server.addSimpleWorld("world_nether");
        plugin.getPondManager().loadPondsForWorld("world_nether");
        assertNotNull(plugin.getPondManager().getPond("missing_world_pool").getWorld());
    }

    @Test
    void brokenPondsFileIsNotOverwritten() throws IOException {
        String broken = "ponds:\n  a: [unclosed\n";
        start(Map.of("ponds.yml", broken));
        assertTrue(plugin.getPondManager().isFileBroken());
        plugin.getPondManager().savePonds();
        assertEquals(broken, read("ponds.yml"));
    }

    // ==================== 命令 ====================

    @Test
    void consoleCommandsWork() throws IOException {
        start(Map.of());
        assertTrue(anyContains(run("yafk help"), "/yafk create"));
        assertTrue(anyContains(run("yafk list"), "示例挂机池"));
        assertTrue(anyContains(run("yafk info example"), "经验"));
        assertTrue(anyContains(run("yafk info nope"), "找不到挂机池"));
        assertTrue(anyContains(run("yafk foo"), "没有 foo 这个命令"));

        assertTrue(anyContains(run("yafk set example exp.amount 3-9"), "5~20 → 3-9"));
        assertTrue(anyContains(run("yafk set example money.every 2m"), "30秒 → 2m"));
        assertTrue(anyContains(run("yafk set example expRandomMin 4"), "exprandommin"));
        assertTrue(anyContains(run("yafk set example exp.every soon"), "无效"));
        assertTrue(anyContains(run("yafk set example message.enter &b你好"), "message.enter"));
        assertTrue(anyContains(run("yafk set example commands.add say hi {player}"), "commands.add"));
        assertTrue(anyContains(run("yafk toggle example"), "已启用"));

        Pond pond = plugin.getPondManager().getPond("example");
        assertEquals(4, pond.getExpRandomMin());
        assertEquals(9, pond.getExpRandomMax());
        assertEquals(120, pond.getMoneyInterval());
        assertTrue(pond.isEnabled());
        assertEquals(List.of("say hi {player}"), pond.getCommands());

        // 保存是异步的，等一会儿再读文件
        server.getScheduler().performTicks(5);
        awaitFile("ponds.yml", "say hi {player}");
        String saved = read("ponds.yml");
        assertTrue(saved.contains("every: 2m"), saved);
        assertTrue(saved.contains("enter: '&b你好'") || saved.contains("enter: \"&b你好\""), saved);

        assertTrue(anyContains(run("yafk perf"), "运行状态"));
        assertTrue(anyContains(run("yafk reload"), "已重新加载"));
        assertEquals(120, plugin.getPondManager().getPond("example").getMoneyInterval(), "重载后设置应从文件读回");

        assertTrue(anyContains(run("yafk remove example"), "确认删除"));
        assertNotNull(plugin.getPondManager().getPond("example"));
        assertTrue(anyContains(run("yafk remove example confirm"), "已删除"));
        assertNull(plugin.getPondManager().getPond("example"));
    }

    private void awaitFile(String name, String expected) throws IOException {
        for (int i = 0; i < 50; i++) {
            if (read(name).contains(expected)) return;
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new AssertionError(name + " 中没有出现: " + expected + "\n" + read(name));
    }

    // ==================== 挂机流程 ====================

    private Pond createTestPond() {
        Pond pond = plugin.getPondManager().createPond("test", "测试池", world,
                new Location(world, 0, 64, 0), new Location(world, 10, 70, 10));
        pond.setExpInterval(1);
        pond.setExpRange(com.yiyunafkpond.util.NumberRange.fixed(5));
        pond.setMoneyEnabled(false);
        return pond;
    }

    @Test
    void playerEntersEarnsAndLeaves() throws IOException {
        start(Map.of());
        createTestPond();
        PlayerMock player = addPlayer("Steve");
        player.teleport(new Location(world, 50, 64, 50));
        server.getScheduler().performTicks(5);
        drain(player);

        player.simulatePlayerMove(new Location(world, 5, 64, 5));
        server.getScheduler().performTicks(2);
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId());
        assertTrue(data.isAfk());
        assertEquals("test", data.getCurrentPondId());
        assertTrue(anyContains(drain(player), "测试池"), "进入时应有提示");

        server.getScheduler().performTicks(20 * 3 + 5);
        assertTrue(data.getDailyExpByPool("test") >= 10, "待满间隔后应发放经验: " + data.getDailyExpByPool("test"));
        assertTrue(data.getTotalAfkTime() >= 2000);

        player.simulatePlayerMove(new Location(world, 50, 64, 50));
        server.getScheduler().performTicks(2);
        assertFalse(data.isAfk());
        assertFalse(anyContains(drain(player), "离开"), "宽限时间内不提示离开");
        long expAfterLeave = data.getDailyExpByPool("test");
        server.getScheduler().performTicks(20 * 3);
        assertTrue(anyContains(drain(player), "离开"), "宽限时间结束后提示离开");
        assertEquals(expAfterLeave, data.getDailyExpByPool("test"), "离开后不再发奖");
    }

    @Test
    void quickReturnWithinGraceKeepsProgressSilently() throws IOException {
        start(Map.of());
        createTestPond().setExpInterval(5);
        PlayerMock player = addPlayer("Alex");
        player.teleport(new Location(world, 5, 64, 5));
        player.simulatePlayerMove(new Location(world, 5, 64, 6));
        server.getScheduler().performTicks(20 * 3 + 2);
        drain(player);

        player.simulatePlayerMove(new Location(world, 50, 64, 50));
        server.getScheduler().performTicks(10);
        player.simulatePlayerMove(new Location(world, 5, 64, 5));
        server.getScheduler().performTicks(2);
        List<String> messages = drain(player);
        assertFalse(anyContains(messages, "离开"), messages::toString);
        assertFalse(anyContains(messages, "进入"), messages::toString);
        long remaining = plugin.getRewardManager().getSecondsUntil(player.getUniqueId(),
                com.yiyunafkpond.reward.RewardSession.Kind.EXP);
        assertTrue(remaining <= 2, "回到池内应继续之前的计时，剩余 " + remaining + " 秒");
    }

    @Test
    void seatedPlayerBelowTheFloorStaysInPond() throws IOException {
        start(Map.of());
        createTestPond();
        PlayerMock player = addPlayer("Sitter");
        player.teleport(new Location(world, 5, 64, 5));
        player.simulatePlayerMove(new Location(world, 5, 64, 6));
        server.getScheduler().performTicks(2);
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId());
        assertTrue(data.isAfk());

        // 坐上椅子：座位实体在地板高度，人物坐标比站着低零点几格，落到了池子最底层以下
        ArmorStand seat = world.spawn(new Location(world, 5, 63.7, 6), ArmorStand.class);
        assertTrue(seat.addPassenger(player));
        player.setLocation(new Location(world, 5, 63.65, 6));
        assertTrue(player.isInsideVehicle());

        plugin.getPlayerListener().reconcilePlayerPondState(player, true);
        server.getScheduler().performTicks(20 * 3);
        assertTrue(data.isAfk(), "坐在椅子上应仍算在挂机池内");
        assertFalse(anyContains(drain(player), "离开"));
        long before = data.getDailyExpByPool("test");
        server.getScheduler().performTicks(20 * 2);
        assertTrue(data.getDailyExpByPool("test") > before, "坐着也应继续获得奖励");

        // 站起来离开座位后走出池子，正常判定离开
        seat.removePassenger(player);
        player.simulatePlayerMove(new Location(world, 50, 64, 50));
        server.getScheduler().performTicks(2);
        assertFalse(data.isAfk());
    }

    @Test
    void restrictedPondDeniesPlayersWithoutPermission() throws IOException {
        start(Map.of());
        Pond pond = createTestPond();
        pond.setRequiredPermission("yiyunafkpond.pool.test");
        PlayerMock player = addPlayer("Guest");
        player.teleport(new Location(world, 50, 64, 50));
        server.getScheduler().performTicks(2);
        drain(player);

        player.simulatePlayerMove(new Location(world, 5, 64, 5));
        server.getScheduler().performTicks(2);
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId());
        assertFalse(data.isAfk());
        assertTrue(anyContains(drain(player), "没有进入"));
    }

    @Test
    void playerCommandsShowPersonalStatus() throws IOException {
        start(Map.of());
        createTestPond();
        PlayerMock player = addPlayer("Viewer");
        // MockBukkit 不会套用 plugin.yml 里 default: true 的权限，这里手动给上
        player.addAttachment(plugin, "yiyunafkpond.use", true);
        player.teleport(new Location(world, 5, 64, 5));
        player.simulatePlayerMove(new Location(world, 5, 64, 6));
        server.getScheduler().performTicks(20 * 2 + 2);
        drain(player);

        player.performCommand("yafk me");
        server.getScheduler().performTicks(1);
        List<String> lines = drain(player);
        assertTrue(anyContains(lines, "我的挂机"), lines::toString);
        assertTrue(anyContains(lines, "测试池"), lines::toString);
        assertTrue(anyContains(lines, "累计"), lines::toString);
    }

    @Test
    void dataIsSavedWhenPlayerQuits() throws Exception {
        start(Map.of());
        createTestPond();
        PlayerMock player = addPlayer("Saver");
        player.teleport(new Location(world, 5, 64, 5));
        player.simulatePlayerMove(new Location(world, 5, 64, 6));
        server.getScheduler().performTicks(20 * 3 + 2);
        long exp = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId()).getTotalXpGained();
        assertTrue(exp > 0);

        player.disconnect();
        server.getScheduler().performTicks(2);
        assertNull(plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId()));
        PlayerData stored = plugin.getDataManager().loadAsync(player.getUniqueId()).get();
        assertEquals(exp, stored.getTotalXpGained());
        assertTrue(new File(plugin.getDataFolder(), "data/" + player.getUniqueId() + ".yml").exists());
    }

    @Test
    void legacyColorTextRendersWithPalette() throws IOException {
        start(Map.of());
        assertEquals("挂机池 » 你好", plain(plugin.getLanguageManager().getPrefix()
                .append(ColorUtil.parseToComponent("<primary>你好"))));
    }
}
