package com.yiyunafkpond.pond;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.ConfigManager;
import com.yiyunafkpond.config.ConfigMigrator;
import com.yiyunafkpond.config.YamlSync;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * 挂机池的加载、保存、区域查询和"谁在哪个池"的追踪。
 */
public class PondManager {
    /** 池 ID 统一小写字母/数字/下划线/连字符，最长 64：保证占位符解析与数据库列安全。 */
    private static final Pattern POND_ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,64}");
    private static final String FILE_NAME = "ponds.yml";

    private final YiyunAFKpond plugin;
    private final File pondsFile;
    private final Map<String, Pond> ponds = new ConcurrentHashMap<>();
    private volatile Map<String, List<Pond>> pondsByWorld = Map.of();
    private final Map<String, Set<UUID>> playersByPool = new ConcurrentHashMap<>();

    /** 当前 ponds.yml 的内存镜像（保留注释），保存时在其上原地修改。 */
    private YamlConfiguration pondsConfig = new YamlConfiguration();
    /** 解析失败的池：保存时原样保留，避免把服主写错的池直接删掉。 */
    private final Set<String> brokenPondIds = ConcurrentHashMap.newKeySet();
    /** 最近一次读入或写出的文件内容，用于识别插件自己触发的文件变化。 */
    private volatile String lastKnownFileContent = "";
    /** ponds.yml 有语法错误时禁止保存，避免覆盖服主的文件。 */
    private volatile boolean fileBroken;
    /** 异步保存排队执行，重新读取文件前先等它们写完，避免"刚改完就重载"时丢失修改。 */
    private final java.util.concurrent.ExecutorService saveExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "YiyunAFKpond-PondSaver");
                thread.setDaemon(true);
                return thread;
            });

    public PondManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        this.pondsFile = new File(plugin.getDataFolder(), FILE_NAME);
        if (!pondsFile.exists()) {
            plugin.getConfigManager().copyDefault(FILE_NAME, pondsFile);
        }
    }

    // ==================== 加载 ====================

    public void loadPonds() {
        flushPendingSaves();
        loadPondsNow();
    }

    private synchronized void loadPondsNow() {
        YamlConfiguration loaded = new YamlConfiguration();
        String content;
        try {
            content = Files.readString(pondsFile.toPath(), StandardCharsets.UTF_8);
            loaded.loadFromString(content);
        } catch (IOException | InvalidConfigurationException e) {
            fileBroken = true;
            plugin.getLogger().severe("ponds.yml 格式错误，挂机池保持" + (ponds.isEmpty() ? "未加载" : "上一次的状态")
                    + "，修正前插件不会写入该文件：");
            plugin.getLogger().severe(ConfigManager.describeYamlError(e));
            return;
        }
        fileBroken = false;
        lastKnownFileContent = content;

        boolean legacy = ConfigMigrator.versionOf(loaded) < ConfigMigrator.CONFIG_VERSION
                && loaded.isConfigurationSection("ponds");
        List<String> warnings = new ArrayList<>();
        Map<String, Pond> parsed = new LinkedHashMap<>();
        brokenPondIds.clear();

        ConfigurationSection section = loaded.getConfigurationSection("ponds");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection pondSection = section.getConfigurationSection(id);
                if (pondSection == null) continue;
                try {
                    Pond pond = legacy ? readLegacy(id, pondSection, warnings) : readCurrent(id, pondSection, warnings);
                    if (pond != null) {
                        parsed.put(id, pond);
                    } else {
                        brokenPondIds.add(id);
                    }
                } catch (Exception e) {
                    brokenPondIds.add(id);
                    plugin.getLogger().log(Level.SEVERE, "无法加载挂机池 " + id + "，已跳过", e);
                }
            }
        }

        for (String warning : warnings) {
            plugin.getLogger().warning("ponds.yml → " + warning);
        }

        ponds.clear();
        ponds.putAll(parsed);
        playersByPool.keySet().retainAll(ponds.keySet());
        rebuildWorldIndex();

        if (legacy) {
            pondsConfig = freshTemplate();
            plugin.getConfigManager().backupAndSave(pondsFile, buildLegacyMigration(), "v1");
            plugin.getLogger().info("已将 ponds.yml 升级到新版格式，旧文件备份为 ponds.yml.v1.bak");
            reloadSnapshotFromDisk();
        } else {
            pondsConfig = loaded;
        }

        long inactive = ponds.values().stream().filter(p -> p.getWorld() == null).count();
        plugin.getLogger().info("已加载 " + ponds.size() + " 个挂机池"
                + (inactive > 0 ? "（其中 " + inactive + " 个所在世界尚未加载，世界加载后自动生效）" : ""));
        checkPondOverlaps();
    }

    private Pond readCurrent(String id, ConfigurationSection s, List<String> warnings) {
        String worldName = s.getString("region.world");
        if (worldName == null || worldName.isBlank()) {
            warnings.add("ponds." + id + ".region.world：没有填写世界名，已跳过该池");
            return null;
        }
        World world = plugin.getServer().getWorld(worldName);
        return PondConfigCodec.readV2(id, s, world, worldName, warnings::add);
    }

    private Pond readLegacy(String id, ConfigurationSection s, List<String> warnings) {
        String worldName = s.getString("world");
        if (worldName == null || worldName.isBlank()) {
            warnings.add("ponds." + id + ".world：没有填写世界名，已跳过该池");
            return null;
        }
        World world = plugin.getServer().getWorld(worldName);
        return PondConfigCodec.readV1(id, s, world, worldName, warnings::add);
    }

    private YamlConfiguration freshTemplate() {
        YamlConfiguration template = plugin.getConfigManager().loadBundled(FILE_NAME);
        YamlConfiguration fresh = new YamlConfiguration();
        fresh.options().setHeader(template.options().getHeader());
        fresh.set("config-version", ConfigMigrator.CONFIG_VERSION);
        fresh.createSection("ponds");
        return fresh;
    }

    private YamlConfiguration buildLegacyMigration() {
        ConfigurationSection section = pondsConfig.getConfigurationSection("ponds");
        for (Pond pond : ponds.values()) {
            YamlSync.sync(section.createSection(pond.getId()), PondConfigCodec.write(pond));
        }
        return pondsConfig;
    }

    private void reloadSnapshotFromDisk() {
        try {
            lastKnownFileContent = Files.readString(pondsFile.toPath(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    /** 检测同一世界内的池是否有区域重叠，输出警告。 */
    private void checkPondOverlaps() {
        for (Map.Entry<String, List<Pond>> entry : pondsByWorld.entrySet()) {
            List<Pond> worldPonds = entry.getValue();
            for (int i = 0; i < worldPonds.size(); i++) {
                for (int j = i + 1; j < worldPonds.size(); j++) {
                    Pond a = worldPonds.get(i);
                    Pond b = worldPonds.get(j);
                    if (a.getMinX() <= b.getMaxX() && a.getMaxX() >= b.getMinX()
                            && a.getMinY() <= b.getMaxY() && a.getMaxY() >= b.getMinY()
                            && a.getMinZ() <= b.getMaxZ() && a.getMaxZ() >= b.getMinZ()) {
                        // 列表已按"范围小的在前"排序，重叠部分算作 a
                        plugin.getLogger().warning(String.format(
                                "挂机池 %s 与 %s 在世界 %s 中区域重叠，重叠部分算作范围更小的 %s",
                                a.getId(), b.getId(), entry.getKey(), a.getId()));
                    }
                }
            }
        }
    }

    /**
     * 按世界分组，区域查询时只遍历玩家所在世界的池。
     * 每个世界内按区域从小到大（相同大小按 ID）排序：重叠时范围更小的池优先，
     * 适合"大池里套一个 VIP 小池"的布局，而且每次重载结果都一样。
     */
    private void rebuildWorldIndex() {
        Map<String, List<Pond>> index = new ConcurrentHashMap<>();
        for (Pond pond : ponds.values()) {
            if (pond.getWorld() == null) continue;
            index.computeIfAbsent(pond.getWorld().getName(), k -> new ArrayList<>()).add(pond);
        }
        Comparator<Pond> order = Comparator.comparingLong(PondManager::volume).thenComparing(Pond::getId);
        index.replaceAll((k, v) -> {
            v.sort(order);
            return List.copyOf(v);
        });
        pondsByWorld = index;
    }

    private static long volume(Pond pond) {
        return ((long) pond.getMaxX() - pond.getMinX() + 1)
                * ((long) pond.getMaxY() - pond.getMinY() + 1)
                * ((long) pond.getMaxZ() - pond.getMinZ() + 1);
    }

    public void reloadPonds() {
        loadPonds();
    }

    /**
     * 世界加载后，把属于该世界的池绑定到世界上。
     *
     * @return 本次生效的池 ID
     */
    public List<String> loadPondsForWorld(String worldName) {
        World world = plugin.getServer().getWorld(worldName);
        if (world == null) return List.of();
        List<String> activated = new ArrayList<>();
        for (Pond pond : ponds.values()) {
            if (pond.getWorld() == null && worldName.equals(pond.getWorldName())) {
                pond.updateWorld(world);
                activated.add(pond.getId());
            }
        }
        if (!activated.isEmpty()) {
            rebuildWorldIndex();
            plugin.getLogger().info("世界 " + worldName + " 已加载，挂机池生效: " + activated);
            checkPondOverlaps();
        }
        return activated;
    }

    /** 世界卸载后解除绑定，避免持有已卸载世界的引用。 */
    public void unloadPondsForWorld(String worldName) {
        boolean changed = false;
        for (Pond pond : ponds.values()) {
            if (pond.getWorld() != null && worldName.equals(pond.getWorld().getName())) {
                pond.setWorld(null);
                pond.setWorldName(worldName);
                changed = true;
            }
        }
        if (changed) rebuildWorldIndex();
    }

    // ==================== 保存 ====================

    public void savePonds() {
        savePonds(false);
    }

    public void savePonds(boolean async) {
        if (async && !saveExecutor.isShutdown()) {
            try {
                saveExecutor.execute(this::performSave);
                return;
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // 正在关闭，改为同步保存
            }
        }
        flushPendingSaves();
        performSave();
    }

    /** 等待已排队的异步保存全部写完。 */
    public void flushPendingSaves() {
        if (saveExecutor.isShutdown()) return;
        try {
            saveExecutor.submit(() -> { }).get(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            plugin.getLogger().warning("等待 ponds.yml 保存完成时出错: " + e.getMessage());
        }
    }

    /**
     * 插件关闭时调用：写完最后一次保存后停止保存线程。
     * 如果 ponds.yml 在运行期间被手动修改过、但还没来得及重新加载，就不覆盖它，下次启动以文件为准。
     */
    public void shutdown() {
        flushPendingSaves();
        if (fileBroken || isPondsFileModifiedOnDisk()) {
            plugin.getLogger().info("ponds.yml 在运行期间被手动修改过且尚未重新加载，关闭时不覆盖该文件（下次启动以文件为准）");
        } else {
            performSave();
        }
        saveExecutor.shutdown();
    }

    private synchronized void performSave() {
        if (fileBroken) {
            plugin.getLogger().warning("ponds.yml 存在语法错误，本次修改只保存在内存中。修正文件后执行 /yafk reload 会以文件为准");
            return;
        }
        backupUnloadedExternalChanges();
        try {
            YamlConfiguration config = pondsConfig;
            config.set("config-version", ConfigMigrator.CONFIG_VERSION);
            ConfigurationSection section = config.getConfigurationSection("ponds");
            if (section == null) section = config.createSection("ponds");

            for (String key : new ArrayList<>(section.getKeys(false))) {
                if (!ponds.containsKey(key) && !brokenPondIds.contains(key)) {
                    section.set(key, null);
                }
            }
            for (Pond pond : ponds.values()) {
                ConfigurationSection pondSection = section.getConfigurationSection(pond.getId());
                if (pondSection == null) pondSection = section.createSection(pond.getId());
                YamlSync.sync(pondSection, PondConfigCodec.write(pond));
            }

            String content = config.saveToString();
            lastKnownFileContent = content;
            ConfigManager.saveAtomically(pondsFile, config);
            plugin.debug("已保存 " + ponds.size() + " 个挂机池");
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "保存 ponds.yml 失败", e);
        }
    }

    /**
     * 磁盘上的 ponds.yml 和插件最后一次读写的内容不同，说明有手动修改还没加载（比如刚保存完文件就执行了命令）。
     * 这时先把磁盘上的文件备份一份再写入，服主的修改不会无声无息地丢掉。
     */
    private void backupUnloadedExternalChanges() {
        Path path = pondsFile.toPath();
        try {
            if (!Files.exists(path)) return;
            String onDisk = Files.readString(path, StandardCharsets.UTF_8);
            if (onDisk.equals(lastKnownFileContent)) return;
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            Path backup = path.resolveSibling(FILE_NAME + "." + stamp + ".bak");
            Files.writeString(backup, onDisk, StandardCharsets.UTF_8);
            plugin.getLogger().warning("ponds.yml 有尚未加载的手动修改，保存前已备份为 " + backup.getFileName()
                    + "，如需恢复请对照该文件修改后执行 /yafk reload");
        } catch (IOException e) {
            plugin.getLogger().warning("检查 ponds.yml 是否被手动修改时出错: " + e.getMessage());
        }
    }

    /** 热重载用：磁盘上的 ponds.yml 是否与插件最后一次读写的内容不同。 */
    public boolean isPondsFileModifiedOnDisk() {
        try {
            return !Files.readString(pondsFile.toPath(), StandardCharsets.UTF_8).equals(lastKnownFileContent);
        } catch (IOException e) {
            return false;
        }
    }

    public boolean isFileBroken() {
        return fileBroken;
    }

    /** 热重载 ponds.yml：重载池 → 重建玩家追踪。 */
    public void reloadPondsFromDisk() {
        loadPonds();
        if (!fileBroken) {
            plugin.rescanPlayersInPonds();
            plugin.getLogger().info("ponds.yml 已重新加载");
        }
    }

    // ==================== 创建 / 删除 ====================

    /** 池 ID 只允许小写字母、数字、下划线和连字符（1-64 字符）。 */
    public static boolean isValidPondId(String id) {
        return id != null && POND_ID_PATTERN.matcher(id).matches();
    }

    public Pond createPond(String id, String name, World world, Location minPoint, Location maxPoint) {
        if (!isValidPondId(id) || ponds.containsKey(id)) return null;
        if (world == null || minPoint == null || maxPoint == null) return null;
        if (!world.equals(minPoint.getWorld()) || !world.equals(maxPoint.getWorld())) return null;

        Pond pond = new Pond(id, name, world, null, null);
        pond.setRegion(minPoint, maxPoint);
        ponds.put(id, pond);
        rebuildWorldIndex();
        return pond;
    }

    public Pond createPond(String id, String name, String worldName,
                           double minX, double minY, double minZ,
                           double maxX, double maxY, double maxZ) {
        World world = plugin.getServer().getWorld(worldName);
        if (world == null) return null;
        return createPond(id, name, world, new Location(world, minX, minY, minZ), new Location(world, maxX, maxY, maxZ));
    }

    public void removePond(String id) {
        deletePond(id);
    }

    public boolean deletePond(String id) {
        Pond pond = ponds.remove(id);
        if (pond == null) return false;
        playersByPool.remove(id);
        rebuildWorldIndex();
        return true;
    }

    /** 池的世界或区域发生变化后调用。 */
    public void refreshIndex() {
        rebuildWorldIndex();
    }

    // ==================== 查询 ====================

    public Pond getPond(String id) {
        return id == null ? null : ponds.get(id);
    }

    public List<Pond> getPonds() {
        List<Pond> list = new ArrayList<>(ponds.values());
        list.sort((a, b) -> a.getId().compareTo(b.getId()));
        return list;
    }

    public Collection<Pond> getAllPonds() {
        return List.copyOf(ponds.values());
    }

    public List<String> getPondIds() {
        List<String> ids = new ArrayList<>(ponds.keySet());
        Collections.sort(ids);
        return ids;
    }

    public boolean pondExists(String id) {
        return id != null && ponds.containsKey(id);
    }

    /** 坐标所在的已启用挂机池。 */
    public Pond getPondByLocation(Location location) {
        if (location == null || location.getWorld() == null) return null;
        List<Pond> worldPonds = pondsByWorld.get(location.getWorld().getName());
        if (worldPonds == null) return null;
        for (Pond pond : worldPonds) {
            if (pond.isEnabled() && pond.isInPond(location)) return pond;
        }
        return null;
    }

    /**
     * 玩家实际所在的挂机池。玩家坐在椅子或骑乘时，使用放宽的竖直判定，
     * 并把座位实体本身的位置也算进来。
     */
    public Pond resolvePondFor(Player player, Location location) {
        Pond direct = getPondByLocation(location);
        if (direct != null || player == null || !player.isInsideVehicle()) return direct;

        double tolerance = plugin.getConfigManager().getSettings().seatTolerance;
        if (tolerance <= 0 || location == null || location.getWorld() == null) return null;
        List<Pond> worldPonds = pondsByWorld.get(location.getWorld().getName());
        if (worldPonds == null) return null;
        Entity vehicle = player.getVehicle();
        Location vehicleLocation = vehicle != null ? vehicle.getLocation() : null;
        for (Pond pond : worldPonds) {
            if (!pond.isEnabled()) continue;
            if (pond.isInPondSeated(location, tolerance)) return pond;
            if (vehicleLocation != null && pond.isInPond(vehicleLocation)) return pond;
        }
        return null;
    }

    /** 玩家现在是否真的在指定池内（发奖前的复核用）。 */
    public boolean isPlayerInside(Player player, Pond pond) {
        return player != null && isInside(player, player.getLocation(), pond);
    }

    /** 玩家位于 location 时是否算在指定池内（骑乘时使用放宽判定，并把座位实体的位置也算进来）。 */
    public boolean isInside(Player player, Location location, Pond pond) {
        if (location == null || pond == null) return false;
        if (pond.isInPond(location)) return true;
        if (player == null || !player.isInsideVehicle()) return false;
        double tolerance = plugin.getConfigManager().getSettings().seatTolerance;
        if (pond.isInPondSeated(location, tolerance)) return true;
        Entity vehicle = player.getVehicle();
        return vehicle != null && pond.isInPond(vehicle.getLocation());
    }

    // ==================== 玩家追踪 ====================

    public List<Player> getPlayersInPond(Pond pond) {
        Set<UUID> uuids = playersByPool.get(pond.getId());
        if (uuids == null || uuids.isEmpty()) return Collections.emptyList();
        List<Player> players = new ArrayList<>();
        for (UUID uuid : uuids) {
            Player player = plugin.getServer().getPlayer(uuid);
            if (player != null && player.isOnline()) players.add(player);
        }
        return players;
    }

    public void addPlayerToPool(String pondId, UUID playerUuid) {
        playersByPool.computeIfAbsent(pondId, k -> ConcurrentHashMap.newKeySet()).add(playerUuid);
    }

    public void removePlayerFromPool(String pondId, UUID playerUuid) {
        Set<UUID> uuids = playersByPool.get(pondId);
        if (uuids != null) uuids.remove(playerUuid);
    }

    public boolean isPlayerTracked(String pondId, UUID playerUuid) {
        Set<UUID> uuids = playersByPool.get(pondId);
        return uuids != null && uuids.contains(playerUuid);
    }

    public void removePlayerFromAllPools(UUID playerUuid) {
        for (Set<UUID> uuids : playersByPool.values()) {
            uuids.remove(playerUuid);
        }
    }

    public void clearPlayerTracking() {
        playersByPool.clear();
    }

    /** 当前被追踪在指定池中的玩家数。 */
    public int getTrackedPlayerCount(String pondId) {
        Set<UUID> uuids = playersByPool.get(pondId);
        return uuids == null ? 0 : uuids.size();
    }

    public int getTotalTrackedPlayers() {
        Set<UUID> all = new HashSet<>();
        playersByPool.values().forEach(all::addAll);
        return all.size();
    }
}
