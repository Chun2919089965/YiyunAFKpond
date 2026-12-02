package com.yiyunafkpond.data.storage;

import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.util.DailyClock;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.logging.Logger;

/** 每个玩家一个 YAML 文件：plugins/YiyunAFKpond/data/&lt;uuid&gt;.yml */
public final class YamlPlayerStorage implements PlayerStorage {
    private final File folder;
    private final Logger logger;

    public YamlPlayerStorage(File folder, Logger logger) {
        this.folder = folder;
        this.logger = logger;
        if (!folder.exists()) folder.mkdirs();
    }

    @Override
    public String type() {
        return "yaml";
    }

    private File fileOf(UUID uuid) {
        return new File(folder, uuid + ".yml");
    }

    @Override
    public PlayerData load(UUID uuid) throws IOException {
        File file = fileOf(uuid);
        if (!file.exists()) return null;
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(file);
        } catch (InvalidConfigurationException e) {
            // 文件损坏：改名保留现场，避免下一次保存把它覆盖掉
            Path broken = file.toPath().resolveSibling(file.getName() + ".broken-" + System.currentTimeMillis());
            Files.move(file.toPath(), broken);
            logger.severe("玩家数据文件 " + file.getName() + " 已损坏，已改名为 " + broken.getFileName()
                    + "，该玩家将使用新数据: " + e.getMessage());
            return null;
        }
        return read(uuid, config);
    }

    static PlayerData read(UUID uuid, YamlConfiguration config) {
        PlayerData data = new PlayerData(uuid, config.getString("name", "Unknown"));
        data.setTotalAfkTime(config.getLong("totalAfkTime", 0));
        data.setTotalXpGained(config.getLong("totalXpGained", 0));
        data.setTotalMoneyGained(config.getDouble("totalMoneyGained", 0.0));
        data.setTotalPointGained(config.getInt("totalPointGained", 0));
        data.setLastRewardTime(config.getLong("lastRewardTime", 0));
        data.setTodayExp(config.getLong("todayExp", 0));
        data.setTodayMoney(config.getDouble("todayMoney", 0.0));
        data.setTodayPoint((int) config.getDouble("todayPoint", 0.0));

        readMap(config, "pondTodayExp", (k, v) -> data.setPoolTodayExp(k, (long) Double.parseDouble(v)));
        readMap(config, "pondTodayMoney", (k, v) -> data.setPoolTodayMoney(k, Double.parseDouble(v)));
        readMap(config, "pondTodayPoint", (k, v) -> data.setPoolTodayPoint(k, (int) Double.parseDouble(v)));
        readMap(config, "pondTodayAfkTime", (k, v) -> data.setPoolTodayAfkTime(k, (long) Double.parseDouble(v)));
        readMap(config, "pondTodayItemRolls", (k, v) -> data.setPoolTodayItemRolls(k, (int) Double.parseDouble(v)));
        readMap(config, "pondAfkTimes", (k, v) -> data.setPondAfkTime(k, (long) Double.parseDouble(v)));

        LocalDate day = null;
        String dayText = config.getString("lastResetDay");
        if (dayText != null) {
            try {
                day = LocalDate.parse(dayText);
            } catch (DateTimeParseException ignored) {
            }
        }
        if (day == null && config.contains("lastReset")) {
            day = DailyClock.dayOf(config.getLong("lastReset"));
        }
        data.setLastResetDay(day);
        data.checkAndResetDailyData();
        return data;
    }

    private static void readMap(YamlConfiguration config, String path, BiConsumer<String, String> consumer) {
        ConfigurationSection section = config.getConfigurationSection(path);
        if (section == null) return;
        for (Map.Entry<String, Object> entry : section.getValues(false).entrySet()) {
            if (entry.getValue() == null) continue;
            try {
                consumer.accept(entry.getKey(), entry.getValue().toString());
            } catch (NumberFormatException ignored) {
            }
        }
    }

    static YamlConfiguration write(PlayerData data) {
        YamlConfiguration config = new YamlConfiguration();
        config.set("name", data.getName());
        config.set("totalAfkTime", data.getTotalAfkTime());
        config.set("totalXpGained", data.getTotalXpGained());
        config.set("totalMoneyGained", data.getTotalMoneyGained());
        config.set("totalPointGained", data.getTotalPointGained());
        config.set("lastRewardTime", data.getLastRewardTime());
        config.set("todayExp", data.getTodayExp());
        config.set("todayMoney", data.getTodayMoney());
        config.set("todayPoint", data.getTodayPoint());
        config.set("pondTodayExp", data.getPoolTodayExp());
        config.set("pondTodayMoney", data.getPoolTodayMoney());
        config.set("pondTodayPoint", data.getPoolTodayPoint());
        config.set("pondTodayAfkTime", data.getPoolTodayAfkTime());
        config.set("pondTodayItemRolls", data.getPoolTodayItemRolls());
        config.set("pondAfkTimes", data.getPondAfkTimes());
        config.set("lastResetDay", data.getLastResetDay().toString());
        return config;
    }

    @Override
    public void save(PlayerData snapshot) throws IOException {
        File file = fileOf(snapshot.getUuid());
        Path target = file.toPath();
        Path temporary = target.resolveSibling(file.getName() + ".tmp");
        Files.writeString(temporary, write(snapshot).saveToString(), StandardCharsets.UTF_8);
        try {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Override
    public void delete(UUID uuid) throws IOException {
        Files.deleteIfExists(fileOf(uuid).toPath());
    }

    @Override
    public GlobalStats aggregate() {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) return new GlobalStats(0, 0, 0, 0, 0);
        int players = 0;
        long afk = 0;
        long exp = 0;
        double money = 0;
        long points = 0;
        for (File file : files) {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            players++;
            afk += config.getLong("totalAfkTime", 0);
            exp += config.getLong("totalXpGained", 0);
            money += config.getDouble("totalMoneyGained", 0);
            points += config.getLong("totalPointGained", 0);
        }
        return new GlobalStats(players, afk, exp, money, points);
    }

    @Override
    public void cleanupBefore(LocalDate cutoff) {
        // YAML 只保存当天数据，跨日时自动清空，无需额外清理
    }

    @Override
    public void close() {
    }
}
