package com.yiyunafkpond.config;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.pond.PondManager;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.nio.file.ClosedWatchServiceException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class ConfigManager {
    private static final String PONDS_FILE_NAME = "ponds.yml";
    private static final String MESSAGES_FILE_NAME = "messages.yml";

    private final YiyunAFKpond plugin;
    private FileConfiguration config;
    private File configFile;
    
    // 配置热加载相关
    private WatchService watchService;
    private AtomicBoolean isWatching = new AtomicBoolean(false);
    private Thread watchThread;
    private final Map<String, Long> lastReloadTimes = new ConcurrentHashMap<>();
    private static final long RELOAD_COOLDOWN = 1000; // 单个文件的重载冷却时间（毫秒）
    
    public ConfigManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        loadConfig();
        startConfigWatcher();
    }
    
    // 加载配置文件
    public void loadConfig() {
        // 如果配置文件不存在，从资源文件夹复制
        if (!plugin.getDataFolder().exists()) {
            plugin.getDataFolder().mkdirs();
        }
        
        configFile = new File(plugin.getDataFolder(), "config.yml");
        if (!configFile.exists()) {
            try (InputStream in = plugin.getResource("config.yml")) {
                if (in != null) {
                    Files.copy(in, configFile.toPath());
                }
            } catch (IOException e) {
                plugin.getLogger().severe("无法创建配置文件: " + e.getMessage());
            }
        }
        
        // 加载配置
        config = YamlConfiguration.loadConfiguration(configFile);
        // 多数运行时模块通过 JavaPlugin#getConfig() 读取配置，同步刷新 Bukkit 的配置缓存。
        plugin.reloadConfig();
        
        // 只在调试模式下输出配置加载信息
        if (plugin.isDebugMode()) {
            plugin.getLogger().info("配置文件已加载!");
        }
    }
    
    // 保存配置文件
    public void saveConfig() {
        try {
            config.save(configFile);
            if (plugin.isDebugMode()) {
                plugin.getLogger().info("配置文件已保存!");
            }
        } catch (IOException e) {
            plugin.getLogger().severe("无法保存配置文件: " + e.getMessage());
        }
    }
    
    // 获取配置
    public FileConfiguration getConfig() {
        return config;
    }
    
    // 重载配置
    public void reloadConfig() {
        loadConfig();
    }
    
    // 设置配置值
    public void setValue(String path, Object value) {
        config.set(path, value);
    }
    
    // 启动配置文件监听
    private void startConfigWatcher() {
        if (isWatching.get()) {
            return;
        }
        
        try {
            // 初始化WatchService
            watchService = FileSystems.getDefault().newWatchService();
            
            // 获取配置文件所在目录
            Path configDir = configFile.getParentFile().toPath();
            
            // 注册监听事件：修改、创建
            configDir.register(watchService, StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_CREATE);
            
            isWatching.set(true);
            
            // 启动监听线程
            watchThread = new Thread(this::watchConfigChanges, "YiyunAFKpond-ConfigWatcher");
            watchThread.setDaemon(true); // 设置为守护线程，随插件关闭而终止
            watchThread.start();
            
            // 只在调试模式下输出配置热加载信息
            if (plugin.isDebugMode()) {
                plugin.getLogger().info("配置文件热加载已启动!");
            }
        } catch (IOException e) {
            plugin.getLogger().severe("无法启动配置文件监听: " + e.getMessage());
            isWatching.set(false);
        }
    }
    
    // 停止配置文件监听
    public void stopConfigWatcher() {
        if (!isWatching.get()) {
            return;
        }
        
        isWatching.set(false);
        
        if (watchService != null) {
            try {
                watchService.close();
                watchService = null; // 置空，防止重复关闭和资源泄漏
            } catch (IOException e) {
                plugin.getLogger().severe("无法关闭WatchService: " + e.getMessage());
            }
        }
        
        if (watchThread != null && watchThread.isAlive()) {
            watchThread.interrupt();
            try {
                // 等待线程终止，最多1秒
                watchThread.join(1000);
            } catch (InterruptedException e) {
                plugin.getLogger().warning("等待配置文件监听线程终止时被中断: " + e.getMessage());
                Thread.currentThread().interrupt();
            }
            watchThread = null; // 置空，防止重复中断和资源泄漏
        }
        
        if (plugin.isDebugMode()) {
            plugin.getLogger().info("配置文件热加载已停止!");
        }
    }
    
    // 监听配置文件变化
    private void watchConfigChanges() {
        while (isWatching.get()) {
            WatchKey key;
            try {
                // 等待事件，超时100ms，便于检查isWatching状态
                key = watchService.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ClosedWatchServiceException e) {
                // WatchService 已被关闭，正常退出循环
                if (plugin.isDebugMode()) {
                    plugin.getLogger().info("配置文件监听服务已关闭");
                }
                break;
            } catch (Exception e) {
                // 捕获其他异常，避免线程崩溃
                plugin.getLogger().warning("配置文件监听异常: " + e.getMessage());
                break;
            }
            
            if (key == null) {
                continue;
            }
            
            // 处理事件
            for (WatchEvent<?> event : key.pollEvents()) {
                WatchEvent.Kind<?> kind = event.kind();
                
                // 忽略OVERFLOW事件
                if (kind == StandardWatchEventKinds.OVERFLOW) {
                    continue;
                }
                
                // 获取文件名
                @SuppressWarnings("unchecked")
                WatchEvent<Path> ev = (WatchEvent<Path>) event;
                Path fileName = ev.context();
                
                // 检查是否是受监听的配置文件（config.yml / ponds.yml / messages.yml）
                if (isWatchedConfigFile(fileName.toString())) {
                    handleWatchedFileChange(fileName.toString());
                }
            }
            
            // 重置WatchKey
            boolean valid = key.reset();
            if (!valid) {
                // 监听目录可能已被删除或不可访问
                break;
            }
        }
        
        isWatching.set(false);
    }

    private boolean isWatchedConfigFile(String fileName) {
        return configFile.getName().equals(fileName)
                || PONDS_FILE_NAME.equals(fileName)
                || MESSAGES_FILE_NAME.equals(fileName);
    }

    /** 处理受监听配置文件的变化：冷却去重后回到主线程执行对应重载。 */
    private void handleWatchedFileChange(String fileName) {
        // 每个文件独立冷却，避免短时间内多次重载
        long currentTime = System.currentTimeMillis();
        Long lastTime = lastReloadTimes.get(fileName);
        if (lastTime != null && currentTime - lastTime < RELOAD_COOLDOWN) {
            return;
        }
        lastReloadTimes.put(fileName, currentTime);

        // 等待编辑器/插件完成写入
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        if (plugin.isDebugMode()) {
            plugin.getLogger().info("检测到配置文件变化，正在重载: " + fileName);
        }

        try {
            plugin.getSchedulerManager().getAdapter().runSync(() -> {
                if (!plugin.isEnabled()) return;

                if (PONDS_FILE_NAME.equals(fileName)) {
                    reloadPondsFromWatcher();
                } else if (MESSAGES_FILE_NAME.equals(fileName)) {
                    plugin.getLanguageManager().reload();
                } else {
                    reloadConfig();
                    plugin.onConfigReloaded();
                }
            });
        } catch (IllegalStateException e) {
            // 插件正在关闭、调度器不再接受任务时忽略本次重载
            plugin.debug("调度器不可用，跳过 " + fileName + " 的热重载: " + e.getMessage());
        }
    }

    private void reloadPondsFromWatcher() {
        PondManager pondManager = plugin.getPondManager();
        if (pondManager == null) return;

        // 插件自身保存 ponds.yml 后文件内容与内存快照一致，直接跳过
        if (!pondManager.isPondsFileModifiedOnDisk()) {
            plugin.debug("ponds.yml 内容与内存快照一致（插件自身保存触发），跳过热重载");
            return;
        }

        plugin.getLogger().info("检测到 ponds.yml 被外部修改，正在热重载挂机池...");
        pondManager.reloadPondsFromDisk();
        plugin.getLogger().info("ponds.yml 热重载完成!");
    }
}
