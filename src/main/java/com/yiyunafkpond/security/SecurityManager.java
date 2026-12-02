package com.yiyunafkpond.security;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.Settings;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.net.InetSocketAddress;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进入权限、传送拦截和同 IP 限制。
 */
public class SecurityManager {
    /** 传送拦截模式。 */
    public enum InterceptMode {
        /** 拦截所有从池外传送到池内的传送。 */
        ALL,
        /** 只拦截没有该池进入权限的传送（由进入权限检查完成）。 */
        RESTRICTED,
        /** 不取消传送，改为落到该池的传送入口点（未配置入口点的池回退为取消）。 */
        REDIRECT,
        /** 不拦截。 */
        OFF
    }

    private final YiyunAFKpond plugin;
    private final Map<String, Map<String, Set<UUID>>> ipPoolIndex = new ConcurrentHashMap<>();
    private final Map<UUID, String> playerIpCache = new ConcurrentHashMap<>();
    private final Object ipIndexLock = new Object();

    public SecurityManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
    }

    private Settings settings() {
        return plugin.getConfigManager().getSettings();
    }

    public void loadConfig() {
        // 配置由 ConfigManager 统一加载到 Settings，这里保留方法以兼容旧调用
    }

    public void reload() {
        loadConfig();
    }

    // ==================== 传送拦截 ====================

    public void handlePlayerTeleport(PlayerTeleportEvent event) {
        Settings settings = settings();
        InterceptMode mode = settings.interceptMode;
        if (mode == InterceptMode.OFF || mode == InterceptMode.RESTRICTED) return;
        if (settings.ignoredCauses.contains(event.getCause())) return;

        Player player = event.getPlayer();
        Pond targetPool = plugin.getPondManager().getPondByLocation(event.getTo());
        if (targetPool == null) return;
        if (isAlreadyInPool(player, event.getFrom(), targetPool)) return;

        if (player.hasPermission(settings.teleportBypassPermission)) {
            plugin.getLanguageManager().send(player, "teleport.bypassed", "pool_name", targetPool.getName());
            return;
        }

        if (mode == InterceptMode.REDIRECT) {
            Location entry = resolveTeleportEntry(targetPool);
            if (entry != null) {
                event.setTo(entry);
                plugin.getLanguageManager().send(player, "teleport.redirected", "pool_name", targetPool.getName());
                return;
            }
        }
        event.setCancelled(true);
        plugin.getLanguageManager().send(player, "teleport.blocked", "pool_name", targetPool.getName());
    }

    /**
     * 池内传送（包括坐下、站起这类由插件发起的小范围传送）不算"传送进池"：
     * 起点在同一个池，或玩家当前就登记在这个池里，都直接放行。
     */
    private boolean isAlreadyInPool(Player player, Location from, Pond targetPool) {
        Pond sourcePool = plugin.getPondManager().resolvePondFor(player, from);
        if (sourcePool != null && sourcePool.getId().equals(targetPool.getId())) return true;
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId());
        return data != null && data.isAfk() && targetPool.getId().equals(data.getCurrentPondId());
    }

    private Location resolveTeleportEntry(Pond pond) {
        Location entry = pond.getTeleportEntryPoint();
        if (entry == null || pond.getWorld() == null) return null;
        Location target = entry.clone();
        target.setWorld(pond.getWorld());
        return target;
    }

    // ==================== 进入权限 ====================

    public boolean canPlayerEnterPool(Player player, Pond pond) {
        if (pond == null) return true;
        String requiredPermission = pond.getRequiredPermission();
        if (requiredPermission != null && !requiredPermission.isEmpty()) {
            return player.hasPermission(requiredPermission);
        }
        if (!settings().requirePoolPermission) return true;
        return hasPoolNode(player, pond);
    }

    /** yiyunafkpond.pool.&lt;池ID&gt;（兼容 1.0.x 文档中的 yiyunafkpond.pond.&lt;池ID&gt;）。 */
    public static boolean hasPoolNode(Player player, Pond pond) {
        return player.hasPermission("yiyunafkpond.pool.*")
                || player.hasPermission("yiyunafkpond.pool." + pond.getId())
                || player.hasPermission("yiyunafkpond.pond." + pond.getId());
    }

    // ==================== 同 IP 限制 ====================

    public boolean canPlayerEnterPoolByIp(Player player, Pond pond) {
        synchronized (ipIndexLock) {
            return canEnterByIpLocked(player, pond);
        }
    }

    private boolean canEnterByIpLocked(Player player, Pond pond) {
        Settings settings = settings();
        if (!settings.ipLimitEnabled || pond == null) return true;
        if (player.hasPermission(settings.ipBypassPermission)) return true;
        String ip = getPlayerIp(player);
        if (ip == null) return true;
        Map<String, Set<UUID>> poolMap = ipPoolIndex.get(ip);
        if (poolMap == null) return true;
        int others;
        if (settings.ipLimitPerPool) {
            others = countOtherPlayers(poolMap.get(pond.getId()), player.getUniqueId());
        } else {
            Set<UUID> unique = new HashSet<>();
            poolMap.values().forEach(unique::addAll);
            unique.remove(player.getUniqueId());
            others = unique.size();
        }
        return others < settings.maxPerIp;
    }

    /** 原子执行 IP 准入检查与索引登记，避免 Folia 多区域并发进入时突破人数上限。 */
    public boolean tryRegisterPlayerInPool(Player player, Pond pond) {
        if (pond == null) return false;
        synchronized (ipIndexLock) {
            if (!canEnterByIpLocked(player, pond)) return false;
            registerLocked(player, pond.getId());
            return true;
        }
    }

    public void onPlayerEnterPool(Player player, String pondId) {
        synchronized (ipIndexLock) {
            registerLocked(player, pondId);
        }
    }

    private void registerLocked(Player player, String pondId) {
        String ip = getPlayerIp(player);
        if (ip == null) return;
        removeLocked(player.getUniqueId());
        playerIpCache.put(player.getUniqueId(), ip);
        ipPoolIndex.computeIfAbsent(ip, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(pondId, k -> ConcurrentHashMap.newKeySet())
                .add(player.getUniqueId());
    }

    public void onPlayerLeavePool(Player player, String pondId) {
        synchronized (ipIndexLock) {
            removeLocked(player.getUniqueId());
        }
    }

    public void onPlayerSwitchPool(Player player, String oldPondId, String newPondId) {
        onPlayerEnterPool(player, newPondId);
    }

    public void onPlayerQuit(UUID uuid) {
        synchronized (ipIndexLock) {
            removeLocked(uuid);
        }
    }

    private void removeLocked(UUID uuid) {
        String ip = playerIpCache.remove(uuid);
        if (ip == null) return;
        Map<String, Set<UUID>> poolMap = ipPoolIndex.get(ip);
        if (poolMap == null) return;
        Iterator<Map.Entry<String, Set<UUID>>> it = poolMap.entrySet().iterator();
        while (it.hasNext()) {
            Set<UUID> players = it.next().getValue();
            players.remove(uuid);
            if (players.isEmpty()) it.remove();
        }
        if (poolMap.isEmpty()) ipPoolIndex.remove(ip);
    }

    public void clearIpIndex() {
        synchronized (ipIndexLock) {
            ipPoolIndex.clear();
            playerIpCache.clear();
        }
    }

    static int countOtherPlayers(Set<UUID> players, UUID excludedPlayer) {
        if (players == null || players.isEmpty()) return 0;
        int total = 0;
        for (UUID uuid : players) {
            if (!uuid.equals(excludedPlayer)) total++;
        }
        return total;
    }

    private String getPlayerIp(Player player) {
        InetSocketAddress address = player.getAddress();
        if (address == null || address.getAddress() == null) return null;
        return address.getAddress().getHostAddress();
    }

    // ==================== 查询 ====================

    public String getIpLimitMessage() {
        return plugin.getLanguageManager().raw("pond.ip-limited");
    }

    public boolean isIpLimitEnabled() {
        return settings().ipLimitEnabled;
    }

    public InterceptMode getTeleportInterceptMode() {
        return settings().interceptMode;
    }

    public boolean isTeleportInterceptEnabled() {
        return settings().interceptMode != InterceptMode.OFF;
    }

    public String getTeleportInterceptMessage() {
        return plugin.getLanguageManager().raw("teleport.blocked");
    }

    public String getTeleportBypassPermission() {
        return settings().teleportBypassPermission;
    }
}
