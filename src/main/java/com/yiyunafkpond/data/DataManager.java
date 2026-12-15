package com.yiyunafkpond.data;

import com.tcoded.folialib.wrapper.task.WrappedTask;
import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.data.storage.PlayerStorage;
import com.yiyunafkpond.data.storage.SqlPlayerStorage;
import com.yiyunafkpond.data.storage.YamlPlayerStorage;
import com.yiyunafkpond.libs.LibraryLoader;
import com.yiyunafkpond.util.DailyClock;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 玩家数据管理。
 * <ul>
 *     <li>内存中只保留在线玩家的数据；离线玩家按需从存储读取</li>
 *     <li>所有磁盘/数据库操作都在一个专用的存储线程上按顺序执行：
 *     不会卡主线程，也不会出现两个线程同时写同一份数据</li>
 *     <li>玩家登录时在异步阶段预加载数据，退出时异步保存</li>
 *     <li>数据变化只做"脏标记"，每 10 秒批量写一次</li>
 * </ul>
 */
public class DataManager {
    private static final long FLUSH_INTERVAL_TICKS = 200L;
    private static final long CLEANUP_INTERVAL_TICKS = 20L * 60L * 60L;
    private static final int DAILY_DATA_RETENTION_DAYS = 30;
    /** 预读结果的有效期：覆盖下载资源包等较慢的登录流程。 */
    private static final long PRELOAD_TTL_MS = 5 * 60_000L;

    private final YiyunAFKpond plugin;
    private final Logger logger;
    private final Map<UUID, PlayerData> online = new ConcurrentHashMap<>();
    private final Map<UUID, Preloaded> preloaded = new ConcurrentHashMap<>();
    private final Set<UUID> dirty = ConcurrentHashMap.newKeySet();
    private final ExecutorService io;
    private final PlayerStorage storage;

    private WrappedTask flushTask;
    private WrappedTask cleanupTask;

    /** 登录阶段预读的结果；data 为 null 表示已确认存储里没有这个玩家（新玩家）。 */
    private record Preloaded(PlayerData data, long time) {
    }

    public DataManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        this.logger = plugin.getLogger();
        this.io = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "YiyunAFKpond-Storage");
            thread.setDaemon(true);
            return thread;
        });
        this.storage = openStorage();
        logger.info("数据存储: " + storage.type());

        flushTask = plugin.getSchedulerManager().getAdapter()
                .runAsyncRepeating(this::flushDirty, FLUSH_INTERVAL_TICKS, FLUSH_INTERVAL_TICKS);
        cleanupTask = plugin.getSchedulerManager().getAdapter()
                .runAsyncRepeating(this::periodicCleanup, CLEANUP_INTERVAL_TICKS, CLEANUP_INTERVAL_TICKS);
    }

    private PlayerStorage openStorage() {
        FileConfiguration config = plugin.getConfigManager().getConfig();
        String type = config.getString("storage.type", "yaml").toLowerCase(java.util.Locale.ROOT);
        ConfigurationSection storageSection = config.getConfigurationSection("storage");
        if (("mysql".equals(type) || "sqlite".equals(type)) && storageSection != null) {
            if (!LibraryLoader.isDriverLoaded(type)) {
                logger.severe("数据库驱动不可用，本次改用 YAML 存储（请检查网络或手动放入 libs 目录）");
            } else {
                try {
                    return new SqlPlayerStorage("mysql".equals(type), storageSection, plugin.getDataFolder(), logger);
                } catch (Exception e) {
                    logger.severe("无法连接到 " + type + " 数据库，本次改用 YAML 存储: " + e.getMessage());
                }
            }
        } else if (!"yaml".equals(type)) {
            logger.warning("config.yml → storage.type = " + type + "：只能是 yaml / sqlite / mysql，已使用 yaml");
        }
        return new YamlPlayerStorage(new File(plugin.getDataFolder(), "data"), logger);
    }

    public String getStorageType() {
        return storage.type();
    }

    // ==================== 在线玩家 ====================

    /**
     * 在 AsyncPlayerPreLoginEvent（异步线程）中调用：提前把数据读进来，进服时不再卡主线程。
     */
    public void preload(UUID uuid) {
        if (online.containsKey(uuid)) return;
        try {
            PlayerData data = io.submit(() -> storage.load(uuid)).get(10, TimeUnit.SECONDS);
            // 新玩家也记一笔"没有数据"，进服时就不用再在主线程查一次存储
            preloaded.put(uuid, new Preloaded(data, System.currentTimeMillis()));
        } catch (Exception e) {
            logger.warning("预加载玩家数据失败（进服时会重试）: " + uuid + " - " + e.getMessage());
        }
    }

    /** 在线玩家的数据；不在内存中时（极少见）同步读取一次。 */
    public PlayerData getOrCreatePlayerData(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerData data = online.get(uuid);
        if (data == null) {
            data = online.computeIfAbsent(uuid, id -> {
                Preloaded cached = preloaded.remove(id);
                PlayerData loaded;
                if (cached != null && System.currentTimeMillis() - cached.time() <= PRELOAD_TTL_MS) {
                    loaded = cached.data();
                } else {
                    // 没有预读结果（插件热加载、预读失败等少见情况）才在这里同步读取
                    loaded = loadBlocking(id);
                }
                return loaded != null ? loaded : new PlayerData(id, player.getName());
            });
        }
        if (data.getName() == null || !data.getName().equals(player.getName())) {
            data.setName(player.getName());
            markDirty(data);
        }
        if (data.resetIfNewDay()) markDirty(data);
        return data;
    }

    /** 只查内存，不触发读取。高频调用（每秒发奖、界面刷新）用这个。 */
    public PlayerData getPlayerDataIfLoaded(UUID uuid) {
        return online.get(uuid);
    }

    /**
     * 同步获取任意玩家的数据（在线取内存，离线从存储读取并阻塞等待）。
     * 只为兼容旧代码保留，新代码请用 {@link #loadAsync(UUID)}。
     */
    public PlayerData getPlayerData(UUID uuid) {
        PlayerData data = online.get(uuid);
        if (data != null) return data;
        PlayerData loaded = loadBlocking(uuid);
        return loaded != null ? loaded : new PlayerData(uuid, "Unknown");
    }

    private PlayerData loadBlocking(UUID uuid) {
        try {
            return io.submit(() -> storage.load(uuid)).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            logger.warning("读取玩家数据失败: " + uuid + " - " + e.getMessage());
            return null;
        }
    }

    /** 异步读取：在线玩家直接返回内存中的数据。结果在存储线程上回调。 */
    public CompletableFuture<PlayerData> loadAsync(UUID uuid) {
        PlayerData data = online.get(uuid);
        if (data != null) return CompletableFuture.completedFuture(data);
        return CompletableFuture.supplyAsync(() -> {
            try {
                return storage.load(uuid);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, io);
    }

    /** 玩家退出：从内存移除并异步保存。 */
    public void removePlayerData(UUID uuid) {
        PlayerData data = online.remove(uuid);
        dirty.remove(uuid);
        if (data == null) return;
        // 如果同一账号正在重新登录，让预加载拿到最新数据（包括之前预读到"没有数据"的情况）
        preloaded.computeIfPresent(uuid, (id, old) -> new Preloaded(data, System.currentTimeMillis()));
        saveAsync(data);
    }

    public Collection<PlayerData> getAllPlayerData() {
        return new ArrayList<>(online.values());
    }

    public int getLoadedCount() {
        return online.size();
    }

    // ==================== 保存 ====================

    /** 标记数据已变化，下一轮批量保存时写入。 */
    public void markDirty(PlayerData data) {
        if (online.get(data.getUuid()) == data) {
            dirty.add(data.getUuid());
        } else {
            saveAsync(data);
        }
    }

    /** @deprecated 使用 {@link #markDirty(PlayerData)}。 */
    @Deprecated
    public void queuePlayerDataSave(PlayerData data) {
        markDirty(data);
    }

    public CompletableFuture<Void> saveAsync(PlayerData data) {
        PlayerData snapshot = data.copy();
        return CompletableFuture.runAsync(() -> {
            try {
                storage.save(snapshot);
            } catch (Exception e) {
                logger.log(Level.WARNING, "保存玩家 " + snapshot.getName() + " 的数据失败", e);
            }
        }, io);
    }

    /** @deprecated 使用 {@link #saveAsync(PlayerData)}。 */
    @Deprecated
    public void savePlayerData(PlayerData data) {
        saveAsync(data);
    }

    public CompletableFuture<Void> deleteAsync(UUID uuid) {
        return CompletableFuture.runAsync(() -> {
            try {
                storage.delete(uuid);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, io);
    }

    public CompletableFuture<PlayerStorage.GlobalStats> aggregateAsync() {
        flushDirty();
        return CompletableFuture.supplyAsync(() -> {
            try {
                return storage.aggregate();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, io);
    }

    private void flushDirty() {
        if (dirty.isEmpty()) return;
        List<PlayerData> snapshots = new ArrayList<>();
        for (UUID uuid : List.copyOf(dirty)) {
            dirty.remove(uuid);
            PlayerData data = online.get(uuid);
            if (data != null) snapshots.add(data.copy());
        }
        if (snapshots.isEmpty()) return;
        submitQuietly(() -> {
            int saved = 0;
            for (PlayerData snapshot : snapshots) {
                try {
                    storage.save(snapshot);
                    saved++;
                } catch (Exception e) {
                    logger.warning("保存玩家 " + snapshot.getName() + " 的数据失败: " + e.getMessage());
                    dirty.add(snapshot.getUuid());
                }
            }
            plugin.debug("批量保存了 " + saved + " 个玩家的数据");
        });
    }

    public void saveAllPlayerData() {
        for (PlayerData data : online.values()) {
            dirty.add(data.getUuid());
        }
        flushDirty();
    }

    public int getPendingSaveCount() {
        return dirty.size();
    }

    // ==================== 每日重置与清理 ====================

    /** 跨入新的统计日时，重置所有在线玩家的今日数据。离线玩家在下次读取时自动重置。 */
    public int resetOnlineDailyData() {
        int count = 0;
        for (PlayerData data : online.values()) {
            if (data.resetIfNewDay()) {
                dirty.add(data.getUuid());
                count++;
            }
        }
        return count;
    }

    private void periodicCleanup() {
        long now = System.currentTimeMillis();
        preloaded.entrySet().removeIf(entry -> now - entry.getValue().time() > PRELOAD_TTL_MS);
        submitQuietly(() -> {
            try {
                storage.cleanupBefore(DailyClock.today().minusDays(DAILY_DATA_RETENTION_DAYS));
            } catch (Exception e) {
                logger.warning("清理过期每日数据失败: " + e.getMessage());
            }
        });
    }

    private void submitQuietly(Runnable task) {
        try {
            io.execute(task);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // 正在关闭
        }
    }

    // ==================== 兼容旧接口 ====================

    /** 1.1.0 起不再在启动时把所有玩家读进内存；这里只加载当前在线的玩家（/reload 场景）。 */
    public void loadAllPlayerData() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            getOrCreatePlayerData(player);
        }
    }

    // ==================== 关闭 ====================

    public void shutdown() {
        if (flushTask != null) flushTask.cancel();
        if (cleanupTask != null) cleanupTask.cancel();

        List<PlayerData> snapshots = new ArrayList<>();
        for (PlayerData data : online.values()) snapshots.add(data.copy());
        dirty.clear();
        submitQuietly(() -> {
            for (PlayerData snapshot : snapshots) {
                try {
                    storage.save(snapshot);
                } catch (Exception e) {
                    logger.warning("关闭时保存玩家 " + snapshot.getName() + " 的数据失败: " + e.getMessage());
                }
            }
        });
        io.shutdown();
        try {
            if (!io.awaitTermination(30, TimeUnit.SECONDS)) {
                logger.severe("等待数据保存超时，部分数据可能未写入");
                io.shutdownNow();
            }
        } catch (InterruptedException e) {
            io.shutdownNow();
            Thread.currentThread().interrupt();
        }
        storage.close();
        logger.info("玩家数据已全部保存");
    }
}
