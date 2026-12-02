package com.yiyunafkpond.config;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.pond.PondManager;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * 负责 config.yml 的加载、旧版本迁移、缺失项补全，以及三个配置文件的热重载监听。
 */
public class ConfigManager {
    private static final String CONFIG_FILE_NAME = "config.yml";
    private static final String PONDS_FILE_NAME = "ponds.yml";
    private static final String MESSAGES_FILE_NAME = "messages.yml";
    private static final long RELOAD_COOLDOWN_MS = 1000;

    private final YiyunAFKpond plugin;
    private final File configFile;
    private volatile YamlConfiguration config;
    private volatile Settings settings;

    /** 迁移旧 config.yml 时发现的自定义文字，交给 messages.yml 迁移使用。 */
    private final Map<String, String> pendingMessageOverrides = new LinkedHashMap<>();

    private WatchService watchService;
    private final AtomicBoolean watching = new AtomicBoolean(false);
    private Thread watchThread;
    private final Map<String, Long> lastReloadTimes = new ConcurrentHashMap<>();

    public ConfigManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        this.configFile = new File(plugin.getDataFolder(), CONFIG_FILE_NAME);
        loadConfig(true);
        startConfigWatcher();
    }

    /**
     * 加载 config.yml。
     *
     * @param allowWrite 是否允许迁移/补全时写回文件（热重载触发时不写，避免循环触发）
     */
    public final void loadConfig(boolean allowWrite) {
        if (!plugin.getDataFolder().exists()) {
            plugin.getDataFolder().mkdirs();
        }
        if (!configFile.exists()) {
            copyDefault(CONFIG_FILE_NAME, configFile);
        }

        YamlConfiguration loaded = new YamlConfiguration();
        try {
            loaded.load(configFile);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("config.yml 格式错误，本次沿用"
                    + (config != null ? "上一次成功加载的配置" : "默认配置") + "，请修正后保存：");
            plugin.getLogger().severe(describeYamlError(e));
            if (config == null) {
                config = loadBundled(CONFIG_FILE_NAME);
                applySettings();
            }
            return;
        }

        YamlConfiguration defaults = loadBundled(CONFIG_FILE_NAME);
        if (ConfigMigrator.versionOf(loaded) < ConfigMigrator.CONFIG_VERSION) {
            YamlConfiguration migrated = loadBundled(CONFIG_FILE_NAME);
            ConfigMigrator.migrateConfig(loaded, migrated, pendingMessageOverrides);
            if (allowWrite) {
                backupAndSave(configFile, migrated, "v1");
                plugin.getLogger().info("已将 config.yml 升级到新版格式，旧文件备份为 config.yml.v1.bak");
            }
            loaded = migrated;
        } else if (allowWrite && loaded.getBoolean("general.auto-complete", true)
                && ConfigMigrator.complete(loaded, defaults, Set.of())) {
            saveQuietly(configFile, loaded);
            plugin.getLogger().info("已自动补全 config.yml 中缺失的配置项");
        }

        loaded.setDefaults(defaults);
        config = loaded;
        applySettings();
    }

    private void applySettings() {
        Settings fresh = new Settings(config);
        settings = fresh;
        com.yiyunafkpond.util.DailyClock.setResetTime(fresh.resetTime);
        for (String warning : fresh.getWarnings()) {
            plugin.getLogger().warning(warning);
        }
        // 兼容仍通过 JavaPlugin#getConfig() 读取配置的第三方代码
        plugin.reloadConfig();
    }

    public FileConfiguration getConfig() {
        return config;
    }

    public Settings getSettings() {
        return settings;
    }

    public void reloadConfig() {
        loadConfig(true);
    }

    /** 取走（并清空）迁移旧配置时留下的自定义文字。 */
    public Map<String, String> drainPendingMessageOverrides() {
        Map<String, String> copy = new LinkedHashMap<>(pendingMessageOverrides);
        pendingMessageOverrides.clear();
        return copy;
    }

    // ==================== 文件工具 ====================

    public YamlConfiguration loadBundled(String name) {
        YamlConfiguration yaml = new YamlConfiguration();
        try (InputStream in = plugin.getResource(name)) {
            if (in != null) {
                yaml.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "无法读取插件内置的 " + name, e);
        }
        return yaml;
    }

    public void copyDefault(String name, File target) {
        try (InputStream in = plugin.getResource(name)) {
            if (in != null) {
                Files.copy(in, target.toPath());
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "无法创建 " + name, e);
        }
    }

    /** 先把原文件复制为 name.<tag>.bak（已存在则不覆盖），再原子写入新内容。 */
    public void backupAndSave(File file, YamlConfiguration yaml, String tag) {
        Path backup = file.toPath().resolveSibling(file.getName() + "." + tag + ".bak");
        try {
            if (file.exists() && !Files.exists(backup)) {
                Files.copy(file.toPath(), backup);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("无法备份 " + file.getName() + ": " + e.getMessage());
        }
        saveQuietly(file, yaml);
    }

    public void saveQuietly(File file, YamlConfiguration yaml) {
        try {
            saveAtomically(file, yaml);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "无法保存 " + file.getName(), e);
        }
    }

    public static void saveAtomically(File file, YamlConfiguration yaml) throws IOException {
        Path target = file.toPath();
        Path temporary = target.resolveSibling(file.getName() + ".tmp");
        Files.writeString(temporary, yaml.saveToString(), StandardCharsets.UTF_8);
        try {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** SnakeYAML 的报错里带有行号和列号，直接展示给服主。 */
    public static String describeYamlError(Exception e) {
        String message = e.getMessage();
        if (message == null) return e.getClass().getSimpleName();
        return message.trim();
    }

    // ==================== 热重载 ====================

    private void startConfigWatcher() {
        if (watching.get()) return;
        try {
            watchService = FileSystems.getDefault().newWatchService();
            configFile.getParentFile().toPath().register(watchService,
                    StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_CREATE);
            watching.set(true);
            watchThread = new Thread(this::watchLoop, "YiyunAFKpond-ConfigWatcher");
            watchThread.setDaemon(true);
            watchThread.start();
        } catch (IOException e) {
            plugin.getLogger().warning("无法启动配置文件监听，热重载不可用: " + e.getMessage());
            watching.set(false);
        }
    }

    public void stopConfigWatcher() {
        if (!watching.getAndSet(false)) return;
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException ignored) {
            }
            watchService = null;
        }
        if (watchThread != null && watchThread.isAlive()) {
            watchThread.interrupt();
            try {
                watchThread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        watchThread = null;
    }

    private void watchLoop() {
        while (watching.get()) {
            WatchKey key;
            try {
                key = watchService.poll(100, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ClosedWatchServiceException e) {
                break;
            } catch (Exception e) {
                plugin.getLogger().warning("配置文件监听异常: " + e.getMessage());
                break;
            }
            if (key == null) continue;

            for (WatchEvent<?> event : key.pollEvents()) {
                if (event.kind() == StandardWatchEventKinds.OVERFLOW) continue;
                String fileName = String.valueOf(event.context());
                if (CONFIG_FILE_NAME.equals(fileName) || PONDS_FILE_NAME.equals(fileName)
                        || MESSAGES_FILE_NAME.equals(fileName)) {
                    handleWatchedFileChange(fileName);
                }
            }
            if (!key.reset()) break;
        }
        watching.set(false);
    }

    private void handleWatchedFileChange(String fileName) {
        long now = System.currentTimeMillis();
        Long last = lastReloadTimes.get(fileName);
        if (last != null && now - last < RELOAD_COOLDOWN_MS) return;
        lastReloadTimes.put(fileName, now);

        // 等编辑器写完
        try {
            Thread.sleep(150);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        try {
            plugin.getSchedulerManager().getAdapter().runSync(() -> {
                if (!plugin.isEnabled() || !plugin.isFullyInitialized()) return;
                switch (fileName) {
                    case PONDS_FILE_NAME -> reloadPondsFromWatcher();
                    case MESSAGES_FILE_NAME -> {
                        if (plugin.getLanguageManager().isModifiedOnDisk()) {
                            plugin.getLanguageManager().reload(false);
                            plugin.getLogger().info("messages.yml 已重新加载");
                        }
                    }
                    default -> {
                        if (isConfigModifiedOnDisk()) {
                            plugin.getLogger().info("检测到 config.yml 变化，正在应用新配置...");
                            loadConfig(false);
                            plugin.onConfigReloaded();
                        }
                    }
                }
            });
        } catch (IllegalStateException e) {
            plugin.debug("调度器不可用，跳过 " + fileName + " 的热重载: " + e.getMessage());
        }
    }

    private boolean isConfigModifiedOnDisk() {
        YamlConfiguration onDisk = new YamlConfiguration();
        try {
            onDisk.load(configFile);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("config.yml 格式错误，暂不应用修改：");
            plugin.getLogger().severe(describeYamlError(e));
            return false;
        }
        YamlConfiguration current = config;
        return current == null || !onDisk.saveToString().equals(current.saveToString());
    }

    private void reloadPondsFromWatcher() {
        PondManager pondManager = plugin.getPondManager();
        if (pondManager == null || !pondManager.isPondsFileModifiedOnDisk()) return;
        plugin.getLogger().info("检测到 ponds.yml 被修改，正在重新加载挂机池...");
        pondManager.reloadPondsFromDisk();
    }
}
