package com.yiyunafkpond.security;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.pond.Pond;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class SecurityManager {
    /** 传送拦截模式。 */
    public enum InterceptMode {
        /** 拦截所有从池外传送到池内的传送（原 enabled: true 行为）。 */
        ALL,
        /** 只拦截没有该池进入权限的传送；权限判定由 PlayerListener 在传送事件中完成。 */
        RESTRICTED,
        /** 不取消传送，改为落到该池的传送入口点（未配置入口点的池回退为取消）。 */
        REDIRECT,
        /** 不拦截。 */
        OFF
    }

    /** 放行这些原因触发的传送（末影珍珠、紫颂果等物理型传送），默认值见 config.yml。 */
    static final List<String> DEFAULT_IGNORED_CAUSES =
            List.of("ENDER_PEARL", "CHORUS_FRUIT", "SPECTATE", "EXIT_BED");

    private final YiyunAFKpond plugin;

    private InterceptMode teleportInterceptMode;
    private Set<PlayerTeleportEvent.TeleportCause> ignoredTeleportCauses;
    private String teleportBypassPermission;
    private boolean enterPermissionCheckEnabled;

    private boolean ipLimitEnabled;
    private String ipLimitMode;
    private int maxPerIp;
    private String ipLimitBypassPermission;
    private String ipLimitMessage;

    private final Map<String, Map<String, Set<UUID>>> ipPoolIndex = new ConcurrentHashMap<>();
    private final Map<UUID, String> playerIpCache = new ConcurrentHashMap<>();
    private final Object ipIndexLock = new Object();

    public SecurityManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        loadConfig();
    }

    public void loadConfig() {
        String modeRaw = plugin.getConfig().getString("security.teleport-intercept.mode", null);
        teleportInterceptMode = resolveInterceptMode(modeRaw,
                plugin.getConfig().getBoolean("security.teleport-intercept.enabled", true));
        if (modeRaw != null && !modeRaw.isBlank()
                && !modeRaw.trim().equalsIgnoreCase(teleportInterceptMode.name())) {
            plugin.getLogger().warning("无效的 security.teleport-intercept.mode: " + modeRaw
                    + "，已回退为 " + teleportInterceptMode.name());
        }
        teleportBypassPermission = plugin.getConfig().getString("security.teleport-intercept.bypass-permission", "yiyunafkpond.bypass.teleport");
        enterPermissionCheckEnabled = plugin.getConfig().getBoolean("security.enter-permission-check.enabled", false);

        List<String> causeNames = plugin.getConfig().getStringList("security.teleport-intercept.ignored-causes");
        if (causeNames.isEmpty()) causeNames = DEFAULT_IGNORED_CAUSES;
        ignoredTeleportCauses = parseIgnoredCauses(causeNames);
        for (String name : causeNames) {
            if (name == null || name.isBlank()) continue;
            try {
                PlayerTeleportEvent.TeleportCause.valueOf(name.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("忽略无效的传送原因配置: " + name);
            }
        }

        ipLimitEnabled = plugin.getConfig().getBoolean("security.ip-limit.enabled", false);
        ipLimitMode = plugin.getConfig().getString("security.ip-limit.mode", "global");
        maxPerIp = Math.max(1, plugin.getConfig().getInt("security.ip-limit.max-per-ip", 1));
        ipLimitBypassPermission = plugin.getConfig().getString("security.ip-limit.bypass-permission", "yiyunafkpond.bypass.ip");
        ipLimitMessage = plugin.getConfig().getString("security.ip-limit.message", "&#6CA6CD检测到同IP已有其他角色在挂机池中，已阻止进入！");
    }

    /** 兼容旧配置：未配置 mode 时按 enabled 布尔值映射（true→ALL，false→OFF）。 */
    static InterceptMode resolveInterceptMode(String mode, boolean legacyEnabled) {
        if (mode != null && !mode.isBlank()) {
            try {
                return InterceptMode.valueOf(mode.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // 非法值由调用方警告，这里回退到 legacy 行为
            }
        }
        return legacyEnabled ? InterceptMode.ALL : InterceptMode.OFF;
    }

    static Set<PlayerTeleportEvent.TeleportCause> parseIgnoredCauses(List<String> names) {
        Set<PlayerTeleportEvent.TeleportCause> causes = EnumSet.noneOf(PlayerTeleportEvent.TeleportCause.class);
        if (names == null) return causes;
        for (String name : names) {
            if (name == null || name.isBlank()) continue;
            try {
                causes.add(PlayerTeleportEvent.TeleportCause.valueOf(name.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                // 非法项由调用方警告
            }
        }
        return causes;
    }

    public void handlePlayerTeleport(PlayerTeleportEvent event) {
        if (teleportInterceptMode == InterceptMode.OFF) return;
        if (ignoredTeleportCauses.contains(event.getCause())) return;

        Player player = event.getPlayer();
        Pond targetPool = plugin.getPondManager().getPondByLocation(event.getTo());
        if (targetPool == null) return;

        Pond sourcePool = plugin.getPondManager().getPondByLocation(event.getFrom());
        boolean staysInSamePool = sourcePool != null && targetPool.getId().equals(sourcePool.getId());
        if (staysInSamePool) return;

        if (player.hasPermission(teleportBypassPermission)) {
            plugin.sendPlayerMessage(player, "&#87CEEB您已绕过传送限制，传送到挂机池区域");
            return;
        }

        switch (teleportInterceptMode) {
            // 无权限玩家的传送会被 PlayerListener 的进入权限/IP 检查取消并提示；
            // 有权限的玩家传送落地后正常开始挂机（真实位置校验兜底），这里无需额外处理。
            case RESTRICTED -> { }
            case REDIRECT -> {
                Location entry = resolveTeleportEntry(targetPool);
                if (entry != null) {
                    event.setTo(entry);
                    plugin.sendPlayerMessage(player,
                            plugin.getLanguageManager().getMessage("player.teleport-redirect"));
                } else {
                    event.setCancelled(true);
                    plugin.sendPlayerMessage(player, getTeleportInterceptMessage());
                }
            }
            default -> {
                event.setCancelled(true);
                plugin.sendPlayerMessage(player, getTeleportInterceptMessage());
            }
        }
    }

    /** redirect 模式的落点：优先池配置的 teleport-entry-point，世界失效时重新绑定池世界。 */
    private Location resolveTeleportEntry(Pond pond) {
        Location entry = pond.getTeleportEntryPoint();
        if (entry == null) return null;
        if (pond.getWorld() != null && !pond.getWorld().equals(entry.getWorld())) {
            entry.setWorld(pond.getWorld());
        }
        return entry.getWorld() == null ? null : entry;
    }

    public boolean canPlayerEnterPool(Player player, Pond pond) {
        if (pond == null) {
            return true;
        }

        String requiredPermission = pond.getRequiredPermission();
        if (requiredPermission != null && !requiredPermission.isEmpty()) {
            return player.hasPermission(requiredPermission);
        }

        if (!enterPermissionCheckEnabled) {
            return true;
        }

        return player.hasPermission("yiyunafkpond.pool.*") ||
               player.hasPermission("yiyunafkpond.pool." + pond.getId());
    }

    public boolean canPlayerEnterPoolByIp(Player player, Pond pond) {
        synchronized (ipIndexLock) {
            return canPlayerEnterPoolByIpLocked(player, pond);
        }
    }

    private boolean canPlayerEnterPoolByIpLocked(Player player, Pond pond) {
        if (!ipLimitEnabled || pond == null) {
            return true;
        }

        if (player.hasPermission(ipLimitBypassPermission)) {
            return true;
        }

        String ip = getPlayerIp(player);
        if (ip == null) {
            return true;
        }

        if ("per-pool".equalsIgnoreCase(ipLimitMode)) {
            int count = getOtherPlayerCountForPool(ip, pond.getId(), player.getUniqueId());
            return count < maxPerIp;
        } else {
            int count = getOtherPlayerCountGlobal(ip, player.getUniqueId());
            return count < maxPerIp;
        }
    }

    /**
     * 原子执行 IP 准入检查与索引登记，避免 Folia 多区域并发进入时突破人数上限。
     */
    public boolean tryRegisterPlayerInPool(Player player, Pond pond) {
        if (pond == null) return false;
        synchronized (ipIndexLock) {
            if (!canPlayerEnterPoolByIpLocked(player, pond)) return false;
            registerPlayerInPoolLocked(player, pond.getId());
            return true;
        }
    }

    public void onPlayerEnterPool(Player player, String pondId) {
        synchronized (ipIndexLock) {
            registerPlayerInPoolLocked(player, pondId);
        }
    }

    private void registerPlayerInPoolLocked(Player player, String pondId) {
        String ip = getPlayerIp(player);
        if (ip == null) return;

        // 重复同步和跨池切换都只允许保留一份 IP 索引。
        removePlayerFromIpIndexLocked(player.getUniqueId());
        playerIpCache.put(player.getUniqueId(), ip);
        ipPoolIndex.computeIfAbsent(ip, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(pondId, k -> ConcurrentHashMap.newKeySet())
                .add(player.getUniqueId());
    }

    public void onPlayerLeavePool(Player player, String pondId) {
        synchronized (ipIndexLock) {
            removePlayerFromIpIndexLocked(player.getUniqueId());
        }
    }

    private void removePlayerFromIpIndexLocked(UUID uuid) {
        String ip = playerIpCache.remove(uuid);
        if (ip == null) return;

        Map<String, Set<UUID>> poolMap = ipPoolIndex.get(ip);
        if (poolMap == null) return;

        Iterator<Map.Entry<String, Set<UUID>>> it = poolMap.entrySet().iterator();
        while (it.hasNext()) {
            Set<UUID> players = it.next().getValue();
            players.remove(uuid);
            if (players.isEmpty()) {
                it.remove();
            }
        }
        if (poolMap.isEmpty()) {
            ipPoolIndex.remove(ip);
        }
    }

    public void onPlayerQuit(UUID uuid) {
        synchronized (ipIndexLock) {
            removePlayerFromIpIndexLocked(uuid);
        }
    }

    public void onPlayerSwitchPool(Player player, String oldPondId, String newPondId) {
        onPlayerEnterPool(player, newPondId);
    }

    public void clearIpIndex() {
        synchronized (ipIndexLock) {
            ipPoolIndex.clear();
            playerIpCache.clear();
        }
    }

    private int getOtherPlayerCountForPool(String ip, String pondId, UUID excludedPlayer) {
        Map<String, Set<UUID>> poolMap = ipPoolIndex.get(ip);
        if (poolMap == null) return 0;
        Set<UUID> players = poolMap.get(pondId);
        return countOtherPlayers(players, excludedPlayer);
    }

    private int getOtherPlayerCountGlobal(String ip, UUID excludedPlayer) {
        Map<String, Set<UUID>> poolMap = ipPoolIndex.get(ip);
        if (poolMap == null) return 0;
        Set<UUID> uniquePlayers = new HashSet<>();
        for (Set<UUID> players : poolMap.values()) {
            uniquePlayers.addAll(players);
        }
        uniquePlayers.remove(excludedPlayer);
        return uniquePlayers.size();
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

    public String getIpLimitMessage() {
        return ipLimitMessage;
    }

    public boolean isIpLimitEnabled() {
        return ipLimitEnabled;
    }

    public void reload() {
        loadConfig();
    }

    public InterceptMode getTeleportInterceptMode() {
        return teleportInterceptMode;
    }

    public boolean isTeleportInterceptEnabled() {
        return teleportInterceptMode != InterceptMode.OFF;
    }

    public String getTeleportInterceptMessage() {
        return plugin.getLanguageManager().getMessage("player.teleport-intercept");
    }

    public String getTeleportBypassPermission() {
        return teleportBypassPermission;
    }
}
