package com.yiyunafkpond;

import com.yiyunafkpond.api.YiyunAFKpondAPI;
import com.yiyunafkpond.audit.AuditLogger;
import com.yiyunafkpond.commands.CommandManager;
import com.yiyunafkpond.commands.YiyunAFKpondTabCompleter;
import com.yiyunafkpond.config.ConfigManager;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.data.DataManager;
import com.yiyunafkpond.hook.HookManager;
import com.yiyunafkpond.libs.LibraryLoader;
import com.yiyunafkpond.listeners.PlayerListener;
import com.yiyunafkpond.listeners.WorldListener;
import com.yiyunafkpond.pond.PondManager;
import com.yiyunafkpond.pond.selection.SelectionManager;
import com.yiyunafkpond.reward.RewardManager;
import com.yiyunafkpond.scheduler.SchedulerManager;
import com.yiyunafkpond.security.SecurityManager;
import com.yiyunafkpond.stats.BStatsManager;
import com.yiyunafkpond.ui.UIManager;
import com.yiyunafkpond.util.ColorUtil;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;

public class YiyunAFKpond extends JavaPlugin {
    private static YiyunAFKpond instance;

    private volatile boolean debugMode = false;
    private volatile boolean pondsLoaded = false;
    private volatile boolean fullyInitialized = false;

    private ConfigManager configManager;
    private LanguageManager languageManager;
    private SchedulerManager schedulerManager;
    private DataManager dataManager;
    private PondManager pondManager;
    private HookManager hookManager;
    private volatile SelectionManager selectionManager;
    private volatile SecurityManager securityManager;
    private volatile UIManager uiManager;
    private volatile RewardManager rewardManager;
    private CommandManager commandManager;
    private PlayerListener playerListener;
    private YiyunAFKpondAPI api;
    private AuditLogger auditLogger;
    private BStatsManager bStatsManager;

    @Override
    public void onEnable() {
        instance = this;
        if (!getDataFolder().exists()) getDataFolder().mkdirs();

        configManager = new ConfigManager(this);
        debugMode = configManager.getSettings().debug;

        String storageType = configManager.getConfig().getString("storage.type", "yaml");
        if (storageType.equalsIgnoreCase("mysql") || storageType.equalsIgnoreCase("sqlite")) {
            boolean pool = configManager.getConfig().getBoolean("storage.mysql.pool.enabled", true);
            if (!new LibraryLoader(this).loadStorageLibraries(storageType, pool)) {
                getLogger().warning("数据库驱动加载失败，本次改用 YAML 存储");
            }
        }

        schedulerManager = new SchedulerManager(this);
        languageManager = new LanguageManager(this);
        dataManager = new DataManager(this);
        pondManager = new PondManager(this);
        hookManager = new HookManager(this);
        selectionManager = new SelectionManager(this);
        securityManager = new SecurityManager(this);
        uiManager = new UIManager(this);
        auditLogger = new AuditLogger(this);
        rewardManager = new RewardManager(this);
        // API 在启用时就创建好：依赖本插件的插件在自己的 onEnable 里即可拿到（挂机池数据在服务器启动完成后加载）
        api = new YiyunAFKpondAPI(this);

        commandManager = new CommandManager(this);
        PluginCommand command = getCommand("yiyunafkpond");
        if (command != null) command.setTabCompleter(new YiyunAFKpondTabCompleter(this));

        playerListener = new PlayerListener(this);
        getServer().getPluginManager().registerEvents(playerListener, this);
        getServer().getPluginManager().registerEvents(new WorldListener(this), this);
        getServer().getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onServerLoad(ServerLoadEvent event) {
                if (!pondsLoaded) loadPondData();
            }
        }, this);

        schedulerManager.getAdapter().runSyncLater(this::initCoreModules, 5L);
        schedulerManager.getAdapter().runSyncLater(() -> hookManager.rehookPlugins(), 20L);
    }

    private void initCoreModules() {
        bStatsManager = new BStatsManager(this);
        bStatsManager.init();

        // 插件被热加载（服务器已启动完成）时不会再收到 ServerLoadEvent
        if (!pondsLoaded) loadPondData();
        startRuntime();
        fullyInitialized = true;
        getLogger().info("YiyunAFKpond v" + getPluginMeta().getVersion() + " 已启用");
    }

    private void loadPondData() {
        pondManager.loadPonds();
        pondsLoaded = true;
        dataManager.loadAllPlayerData();
        if (rewardManager != null) startRuntime();
    }

    private volatile boolean runtimeStarted;

    private synchronized void startRuntime() {
        if (runtimeStarted || !pondsLoaded || rewardManager == null) return;
        runtimeStarted = true;
        rewardManager.startAllRewardTasks();
        schedulerManager.startAllSchedulers();
        playerListener.startPresenceReconciliation();
        uiManager.start();
        rescanPlayersInPonds();
    }

    @Override
    public void onDisable() {
        fullyInitialized = false;
        if (configManager != null) configManager.stopConfigWatcher();
        if (playerListener != null) playerListener.stopPresenceReconciliation();
        if (rewardManager != null) rewardManager.stopAllRewardTasks();
        if (uiManager != null) uiManager.stop();
        if (pondManager != null && pondsLoaded) pondManager.shutdown();
        if (schedulerManager != null) schedulerManager.shutdownAllSchedulers();
        if (dataManager != null) dataManager.shutdown();
        LibraryLoader.closeClassLoader();
        if (bStatsManager != null) bStatsManager.shutdown();
        instance = null;
    }

    /** 清空池内名单后，按每个在线玩家的实际位置重新登记。 */
    public void rescanPlayersInPonds() {
        if (pondManager == null || playerListener == null) return;
        pondManager.clearPlayerTracking();
        securityManager.clearIpIndex();
        for (Player player : getServer().getOnlinePlayers()) {
            schedulerManager.getAdapter().runForEntity(player,
                    () -> playerListener.reconcilePlayerPondState(player, false));
        }
    }

    /** /yafk reload：重新读取三个配置文件。 */
    public void reloadPluginConfiguration() {
        configManager.loadConfig(true);
        languageManager.reload(true);
        pondManager.loadPonds();
        onConfigReloaded();
    }

    /** config.yml 变化后应用新配置。 */
    public void onConfigReloaded() {
        debugMode = configManager.getSettings().debug;
        schedulerManager.restartAllSchedulers();
        if (uiManager != null) uiManager.reload();
        if (playerListener != null) playerListener.startPresenceReconciliation();
        if (bStatsManager != null) bStatsManager.reload();
        rescanPlayersInPonds();
    }

    // ==================== 访问器 ====================

    public static YiyunAFKpond getInstance() { return instance; }

    public CommandManager getCommandManager() { return commandManager; }
    public ConfigManager getConfigManager() { return configManager; }
    public DataManager getDataManager() { return dataManager; }
    public HookManager getHookManager() { return hookManager; }
    public PondManager getPondManager() { return pondManager; }
    public RewardManager getRewardManager() { return rewardManager; }
    public SchedulerManager getSchedulerManager() { return schedulerManager; }
    public SelectionManager getSelectionManager() { return selectionManager; }
    public SecurityManager getSecurityManager() { return securityManager; }
    public UIManager getUiManager() { return uiManager; }
    public AuditLogger getAuditLogger() { return auditLogger; }
    public LanguageManager getLanguageManager() { return languageManager; }
    public YiyunAFKpondAPI getApi() { return api; }
    public PlayerListener getPlayerListener() { return playerListener; }

    /** @deprecated 使用 {@link YiyunAFKpondAPI#get()}。 */
    @Deprecated
    public static YiyunAFKpondAPI getAPI() {
        return YiyunAFKpondAPI.get();
    }

    public boolean isDebugMode() { return debugMode; }
    public void setDebugMode(boolean debugMode) { this.debugMode = debugMode; }

    public void debug(String message) {
        if (debugMode) getLogger().info("[DEBUG] " + message);
    }

    public void debug(String playerName, String message) {
        if (debugMode) getLogger().info("[DEBUG] " + playerName + ": " + message);
    }

    public boolean isPondsLoaded() { return pondsLoaded; }
    public boolean isFullyInitialized() { return fullyInitialized; }

    /** @deprecated 1.1.0 起提示文字统一放在 messages.yml，请使用 {@link LanguageManager}。 */
    @Deprecated
    public void sendPlayerMessage(Player player, String message) {
        if (player == null || message == null || message.isEmpty()) return;
        player.sendMessage(ColorUtil.parseToComponent(message));
    }

    /** @deprecated 见 {@link #sendPlayerMessage(Player, String)}。 */
    @Deprecated
    public void sendPlayerMessage(CommandSender sender, String message) {
        if (sender == null || message == null || message.isEmpty()) return;
        sender.sendMessage(ColorUtil.parseToComponent(message));
    }
}
