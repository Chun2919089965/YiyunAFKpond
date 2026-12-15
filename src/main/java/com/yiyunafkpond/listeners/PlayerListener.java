package com.yiyunafkpond.listeners;

import com.tcoded.folialib.wrapper.task.WrappedTask;
import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.Settings;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.reward.RewardSession;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.spigotmc.event.entity.EntityDismountEvent;
import org.spigotmc.event.entity.EntityMountEvent;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 玩家进出挂机池的状态机。
 * <p>
 * 移动、传送、骑乘/坐下、死亡、换世界和每秒一次的位置校正，全部汇总到
 * {@link #syncPlayerPondState} 这一个入口，保证"玩家数据 / 池内名单 / 同 IP 索引 / 奖励计时"
 * 四份状态始终一致。
 */
public class PlayerListener implements Listener {
    private final YiyunAFKpond plugin;
    private WrappedTask presenceReconciliationTask;
    private final Map<UUID, Long> delayedSyncGenerations = new ConcurrentHashMap<>();
    private final Map<UUID, Location> internalTeleportTargets = new ConcurrentHashMap<>();
    private final Map<UUID, Location> pendingMountReturns = new ConcurrentHashMap<>();
    private final Map<UUID, PendingLeave> pendingLeaves = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    private enum SyncResult {
        SYNCHRONIZED, DENIED_PERMISSION, DENIED_IP;

        private boolean isDenied() {
            return this != SYNCHRONIZED;
        }
    }

    /** 离开后的宽限期：期间回到同一个池不提示，奖励计时继续。 */
    private record PendingLeave(String pondId, RewardSession session, long id, boolean announce) {
    }

    /** 同一个池、同一种拒绝原因的提示，冷却时间内只发一次（防止贴着边界往里走时刷屏）。 */
    private static final long DENY_NOTICE_COOLDOWN_MS = 3000L;

    private record DenyNotice(String pondId, SyncResult result, long time) {
    }

    private final Map<UUID, DenyNotice> lastDenyNotices = new ConcurrentHashMap<>();

    public PlayerListener(YiyunAFKpond plugin) {
        this.plugin = plugin;
    }

    /** 1.1.0 起标题设置统一由 Settings 读取，保留方法兼容旧调用。 */
    public void reloadTitleSettings() {
    }

    // ==================== 登录 / 退出 ====================

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAsyncPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        plugin.getDataManager().preload(event.getUniqueId());
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getDataManager().getOrCreatePlayerData(player);
        schedulePresenceSync(player, 2L, true, null);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(uuid);

        plugin.getUiManager().onPlayerQuit(player);
        if (plugin.getRewardManager() != null) plugin.getRewardManager().cleanupPlayerData(uuid);
        plugin.getSecurityManager().onPlayerQuit(uuid);
        plugin.getPondManager().removePlayerFromAllPools(uuid);
        plugin.getSelectionManager().cancelParticleRender(player);
        delayedSyncGenerations.remove(uuid);
        internalTeleportTargets.remove(uuid);
        pendingMountReturns.remove(uuid);
        pendingLeaves.remove(uuid);
        lastDenyNotices.remove(uuid);

        if (data != null) {
            data.setCurrentPondId(null);
            data.setAfk(false);
        }
        plugin.getDataManager().removePlayerData(uuid);
    }

    // ==================== 位置变化 ====================

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (pendingMountReturns.containsKey(player.getUniqueId())) return;
        if (!hasBlockPositionChanged(event.getFrom(), event.getTo())) return;
        syncPlayerPondState(player, event.getFrom(), event.getTo(), true, event, true);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        boolean internal = consumeInternalTeleport(player, event.getTo());
        if (!internal) {
            plugin.getSecurityManager().handlePlayerTeleport(event);
        }
        if (event.isCancelled()) return;

        // redirect 模式可能改写了目的地，重新读取
        Location to = event.getTo();
        if (!hasBlockPositionChanged(event.getFrom(), to)) return;

        SyncResult result = syncPlayerPondState(player, event.getFrom(), to, true, event, true);
        if (result.isDenied() || event.isCancelled()) return;
        // 传送完成后复核一次，兼容 Folia 以及其他插件随后取消传送的情况
        schedulePresenceSync(player, 2L, false, null);
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId());
        if (data != null && data.getCurrentPondId() != null) {
            handleLeave(player, data.getCurrentPondId(), data, false);
        }
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        schedulePresenceSync(event.getPlayer(), 2L, true, null);
    }

    @EventHandler
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        schedulePresenceSync(event.getPlayer(), 1L, true, null);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onEntityMount(EntityMountEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        Location returnLocation = player.getLocation().clone();
        pendingMountReturns.put(player.getUniqueId(), returnLocation);
        schedulePresenceSync(player, 2L, true, returnLocation);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onEntityDismount(EntityDismountEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        pendingMountReturns.remove(player.getUniqueId());
        schedulePresenceSync(player, 2L, true, null);
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        if (!plugin.getSelectionManager().isSelectionTool(player.getInventory().getItemInMainHand())) return;

        Action action = event.getAction();
        if (action != Action.LEFT_CLICK_BLOCK && action != Action.RIGHT_CLICK_BLOCK) return;
        event.setCancelled(true);
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        if (event.getClickedBlock() == null) return;
        if (!player.hasPermission("yiyunafkpond.admin.select")) return;

        Location location = event.getClickedBlock().getLocation();
        if (action == Action.LEFT_CLICK_BLOCK) {
            plugin.getSelectionManager().setFirstPoint(player, location);
        } else {
            plugin.getSelectionManager().setSecondPoint(player, location);
        }
    }

    private boolean hasBlockPositionChanged(Location from, Location to) {
        if (to == null) return false;
        if (!Objects.equals(from.getWorld(), to.getWorld())) return true;
        return from.getBlockX() != to.getBlockX()
                || from.getBlockY() != to.getBlockY()
                || from.getBlockZ() != to.getBlockZ();
    }

    // ==================== 状态同步 ====================

    /** 按玩家当前位置修正挂机池状态（位置校正、重载后重扫都走这里）。 */
    public void reconcilePlayerPondState(Player player, boolean sendMessage) {
        if (player == null || !player.isOnline() || !plugin.isPondsLoaded()) return;
        if (pendingMountReturns.containsKey(player.getUniqueId())) return;
        syncPlayerPondState(player, null, player.getLocation(), sendMessage, null, false);
    }

    /**
     * @param from 移动/传送的起点；没有起点（位置校正、重扫）时为 null
     * @param event 可取消的移动/传送事件：只有"从池外进入无权进入的池"才会被取消，
     *              已经站在池里的玩家（比如权限刚到期）可以正常走出去
     */
    private SyncResult syncPlayerPondState(Player player, Location from, Location target, boolean sendMessage,
                                           Cancellable event, boolean keepStateOnDenial) {
        if (!plugin.isPondsLoaded()) return SyncResult.SYNCHRONIZED;
        PlayerData data = plugin.getDataManager().getOrCreatePlayerData(player);
        String storedPondId = data.getCurrentPondId();
        boolean complete = data.isAfk() && storedPondId != null;
        Pond storedPond = complete ? plugin.getPondManager().getPond(storedPondId) : null;

        // 修复重载或异常中断留下的半状态
        if ((!complete && (data.isAfk() || storedPondId != null)) || (complete && storedPond == null)) {
            clearInvalidPresence(player, data, storedPondId);
            storedPondId = null;
        }

        Pond targetPond = plugin.getPondManager().resolvePondFor(player, target);

        if (targetPond == null) {
            if (storedPondId != null) {
                handleLeave(player, storedPondId, data, sendMessage);
            } else {
                plugin.getSecurityManager().onPlayerQuit(player.getUniqueId());
                plugin.getPondManager().removePlayerFromAllPools(player.getUniqueId());
            }
            return SyncResult.SYNCHRONIZED;
        }

        if (targetPond.getId().equals(storedPondId)) {
            SyncResult access = checkEntryAccess(player, targetPond);
            if (access.isDenied()) {
                // 正在池内挂机时失去资格（权限到期、同 IP 限制等）：停止挂机并提示一次，但不拦玩家走动
                handleLeave(player, storedPondId, data, false);
                denyEntry(player, targetPond, access, true, null);
                return access;
            }
            // 状态相同但索引可能在重载时被清空，静默修复
            if (!plugin.getPondManager().isPlayerTracked(targetPond.getId(), player.getUniqueId())) {
                plugin.getPondManager().addPlayerToPool(targetPond.getId(), player.getUniqueId());
                plugin.getUiManager().registerPlayerForUpdate(player);
            }
            if (plugin.getRewardManager() != null && plugin.getRewardManager().getSession(player.getUniqueId()) == null) {
                plugin.getRewardManager().beginSession(player.getUniqueId(), targetPond.getId(), null);
            }
            return SyncResult.SYNCHRONIZED;
        }

        SyncResult access = checkEntryAccess(player, targetPond);
        if (access.isDenied()) {
            if (!keepStateOnDenial && storedPondId != null) {
                handleLeave(player, storedPondId, data, false);
            }
            // 只拦"从池外进来"的移动/传送；本来就在这个池里（没有资格挂机）的玩家照常走动，也不重复提示
            boolean entering = from == null || !plugin.getPondManager().isInside(player, from, targetPond);
            denyEntry(player, targetPond, access, sendMessage && entering, entering ? event : null);
            return access;
        }

        if (storedPondId == null) {
            handleEnter(player, targetPond, data, sendMessage);
        } else {
            handleSwitch(player, plugin.getPondManager().getPond(storedPondId), targetPond, data, sendMessage);
        }
        return SyncResult.SYNCHRONIZED;
    }

    private SyncResult checkEntryAccess(Player player, Pond pond) {
        if (!plugin.getSecurityManager().canPlayerEnterPool(player, pond)) return SyncResult.DENIED_PERMISSION;
        if (!plugin.getSecurityManager().tryRegisterPlayerInPool(player, pond)) return SyncResult.DENIED_IP;
        return SyncResult.SYNCHRONIZED;
    }

    private void denyEntry(Player player, Pond pond, SyncResult result, boolean notify, Cancellable event) {
        if (event != null) event.setCancelled(true);
        if (!notify) return;

        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();
        DenyNotice last = lastDenyNotices.get(uuid);
        if (last != null && last.pondId().equals(pond.getId()) && last.result() == result
                && now - last.time() < DENY_NOTICE_COOLDOWN_MS) {
            return;
        }
        lastDenyNotices.put(uuid, new DenyNotice(pond.getId(), result, now));
        String key = result == SyncResult.DENIED_IP ? "pond.ip-limited" : "pond.no-permission";
        plugin.getLanguageManager().send(player, key, "pool_name", pond.getName(), "pool_id", pond.getId());
    }

    private void clearInvalidPresence(Player player, PlayerData data, String pondId) {
        data.setCurrentPondId(null);
        data.setAfk(false);
        plugin.getSecurityManager().onPlayerQuit(player.getUniqueId());
        plugin.getPondManager().removePlayerFromAllPools(player.getUniqueId());
        plugin.getUiManager().unregisterPlayerForUpdate(player);
        if (plugin.getRewardManager() != null) plugin.getRewardManager().endSession(player.getUniqueId());
        if (pondId != null) plugin.debug(player.getName(), "已清理无效的挂机池状态: " + pondId);
    }

    private void handleEnter(Player player, Pond pond, PlayerData data, boolean sendMessage) {
        UUID uuid = player.getUniqueId();
        PendingLeave pending = pendingLeaves.remove(uuid);
        boolean resumed = pending != null && pending.pondId().equals(pond.getId());

        data.setCurrentPondId(pond.getId());
        data.setAfk(true);
        plugin.getSecurityManager().onPlayerEnterPool(player, pond.getId());
        plugin.getPondManager().addPlayerToPool(pond.getId(), uuid);
        if (plugin.getRewardManager() != null) {
            plugin.getRewardManager().beginSession(uuid, pond.getId(), resumed ? pending.session() : null);
        }
        plugin.getUiManager().registerPlayerForUpdate(player);
        plugin.getDataManager().markDirty(data);

        if (resumed) {
            plugin.debug(player.getName(), "宽限时间内回到 " + pond.getId() + "，继续之前的计时");
        } else if (sendMessage) {
            plugin.getUiManager().showEnter(player, pond);
        }
    }

    private void handleLeave(Player player, String pondId, PlayerData data, boolean sendMessage) {
        UUID uuid = player.getUniqueId();
        data.setCurrentPondId(null);
        data.setAfk(false);
        plugin.getSecurityManager().onPlayerLeavePool(player, pondId);
        plugin.getPondManager().removePlayerFromPool(pondId, uuid);
        plugin.getUiManager().unregisterPlayerForUpdate(player);
        plugin.getDataManager().markDirty(data);
        RewardSession session = plugin.getRewardManager() != null ? plugin.getRewardManager().endSession(uuid) : null;

        Pond pond = plugin.getPondManager().getPond(pondId);
        long graceSeconds = plugin.getConfigManager().getSettings().leaveGraceSeconds;
        if (graceSeconds <= 0 || pond == null) {
            if (sendMessage && pond != null) plugin.getUiManager().showLeave(player, pond);
            return;
        }

        // 宽限期内先不提示；回到同一个池则什么都不发生，否则到期后再提示离开
        PendingLeave pending = new PendingLeave(pondId, session, sequence.incrementAndGet(), sendMessage);
        pendingLeaves.put(uuid, pending);
        plugin.getSchedulerManager().getAdapter().runAtEntityLater(player, () -> {
            if (!pendingLeaves.remove(uuid, pending)) return;
            if (pending.announce() && player.isOnline()) {
                Pond current = plugin.getPondManager().getPond(pondId);
                if (current != null) plugin.getUiManager().showLeave(player, current);
            }
        }, graceSeconds * 20L);
    }

    private void handleSwitch(Player player, Pond oldPond, Pond newPond, PlayerData data, boolean sendMessage) {
        UUID uuid = player.getUniqueId();
        pendingLeaves.remove(uuid);
        data.setCurrentPondId(newPond.getId());
        data.setAfk(true);
        plugin.getSecurityManager().onPlayerSwitchPool(player, oldPond != null ? oldPond.getId() : null, newPond.getId());
        if (oldPond != null) plugin.getPondManager().removePlayerFromPool(oldPond.getId(), uuid);
        plugin.getPondManager().addPlayerToPool(newPond.getId(), uuid);
        if (plugin.getRewardManager() != null) plugin.getRewardManager().beginSession(uuid, newPond.getId(), null);
        plugin.getUiManager().registerPlayerForUpdate(player);
        plugin.getDataManager().markDirty(data);
        if (sendMessage) plugin.getUiManager().showEnter(player, newPond);
    }

    // ==================== 周期校正 ====================

    public void startPresenceReconciliation() {
        stopPresenceReconciliation();
        Settings settings = plugin.getConfigManager().getSettings();
        presenceReconciliationTask = plugin.getSchedulerManager().getAdapter().runSyncRepeating(() -> {
            if (!plugin.isPondsLoaded()) return;
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                plugin.getSchedulerManager().getAdapter().runForEntity(player,
                        () -> reconcilePlayerPondState(player, false));
            }
        }, settings.checkIntervalTicks, settings.checkIntervalTicks);
    }

    public void stopPresenceReconciliation() {
        if (presenceReconciliationTask != null) {
            presenceReconciliationTask.cancel();
            presenceReconciliationTask = null;
        }
        delayedSyncGenerations.clear();
        internalTeleportTargets.clear();
        pendingMountReturns.clear();
    }

    private void schedulePresenceSync(Player player, long delayTicks, boolean sendMessage, Location deniedReturn) {
        UUID uuid = player.getUniqueId();
        long generation = sequence.incrementAndGet();
        delayedSyncGenerations.put(uuid, generation);
        plugin.getSchedulerManager().getAdapter().runAtEntityLater(player, () -> {
            if (deniedReturn != null) pendingMountReturns.remove(uuid, deniedReturn);
            if (!Objects.equals(delayedSyncGenerations.get(uuid), generation)) return;
            delayedSyncGenerations.remove(uuid, generation);
            if (!player.isOnline() || !plugin.isPondsLoaded()) return;

            SyncResult result = syncPlayerPondState(player, deniedReturn, player.getLocation(), sendMessage, null,
                    deniedReturn != null);
            if (result.isDenied() && deniedReturn != null) {
                rollbackDeniedMount(player, deniedReturn);
            }
        }, delayTicks);
    }

    /** 无权限的玩家坐进了受限池的座位：让他站起来并送回原处。 */
    private void rollbackDeniedMount(Player player, Location returnLocation) {
        if (player.isInsideVehicle()) player.leaveVehicle();
        if (returnLocation.getWorld() == null) return;
        UUID uuid = player.getUniqueId();
        Location target = returnLocation.clone();
        internalTeleportTargets.put(uuid, target);
        plugin.getSchedulerManager().getAdapter().teleportAsync(player, target).whenComplete((success, error) -> {
            internalTeleportTargets.remove(uuid, target);
            if (error != null || !Boolean.TRUE.equals(success)) {
                plugin.getSchedulerManager().getAdapter().runForEntity(player, () -> reconcilePlayerPondState(player, false));
            }
        });
    }

    private boolean consumeInternalTeleport(Player player, Location to) {
        if (to == null) return false;
        UUID uuid = player.getUniqueId();
        Location expected = internalTeleportTargets.get(uuid);
        if (expected == null || !Objects.equals(expected.getWorld(), to.getWorld())) return false;
        if (expected.distanceSquared(to) > 1.0E-6) return false;
        return internalTeleportTargets.remove(uuid, expected);
    }

    /** 登记一次插件自身发起的传送（如 /yafk tp），使其免于传送拦截。 */
    public void markInternalTeleport(Player player, Location target) {
        if (target == null) return;
        internalTeleportTargets.put(player.getUniqueId(), target.clone());
    }

    public void clearInternalTeleport(Player player, Location target) {
        if (target == null) return;
        internalTeleportTargets.remove(player.getUniqueId(), target);
    }
}
