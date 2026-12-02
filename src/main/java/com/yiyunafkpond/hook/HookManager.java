package com.yiyunafkpond.hook;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.placeholder.YiyunAFKpondExpansion;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.black_ixx.playerpoints.PlayerPoints;
import org.black_ixx.playerpoints.PlayerPointsAPI;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

public class HookManager {
    private final YiyunAFKpond plugin;
    private boolean placeholderAPIEnabled;
    private Economy economy;
    private PlayerPointsAPI playerPointsAPI;
    private YiyunAFKpondExpansion expansion;

    public HookManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        hook(false);
    }

    /** 兼容旧调用。 */
    public void init() {
        hook(true);
    }

    /** 所有插件启用完成后再挂钩一次，并输出结果。 */
    public void rehookPlugins() {
        hook(true);
    }

    private void hook(boolean report) {
        boolean vault = setupVault();
        boolean points = setupPlayerPoints();
        boolean papi = setupPlaceholderAPI();
        if (report) {
            plugin.getLogger().info("外部插件: Vault 经济 " + (vault ? "✔" : "✘（金币奖励不可用）")
                    + " | PlayerPoints " + (points ? "✔" : "✘（点券奖励不可用）")
                    + " | PlaceholderAPI " + (papi ? "✔" : "✘"));
        }
    }

    private boolean setupVault() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = plugin.getServer().getServicesManager().getRegistration(Economy.class);
        this.economy = rsp == null ? null : rsp.getProvider();
        return economy != null;
    }

    private boolean setupPlayerPoints() {
        org.bukkit.plugin.Plugin ppPlugin = Bukkit.getPluginManager().getPlugin("PlayerPoints");
        if (ppPlugin == null || !ppPlugin.isEnabled()) return false;
        try {
            this.playerPointsAPI = ((PlayerPoints) ppPlugin).getAPI();
        } catch (Exception | LinkageError e) {
            plugin.getLogger().warning("挂钩 PlayerPoints 失败: " + e.getMessage());
        }
        return playerPointsAPI != null;
    }

    private boolean setupPlaceholderAPI() {
        org.bukkit.plugin.Plugin papi = Bukkit.getPluginManager().getPlugin("PlaceholderAPI");
        if (papi == null || !papi.isEnabled()) {
            this.placeholderAPIEnabled = false;
            return false;
        }
        if (expansion != null && expansion.isRegistered()) {
            this.placeholderAPIEnabled = true;
            return true;
        }
        try {
            expansion = new YiyunAFKpondExpansion(plugin);
            this.placeholderAPIEnabled = expansion.register();
        } catch (Exception | LinkageError e) {
            plugin.getLogger().warning("注册 PlaceholderAPI 扩展失败: " + e.getMessage());
            this.placeholderAPIEnabled = false;
        }
        return placeholderAPIEnabled;
    }

    public boolean depositMoney(Player player, double amount) {
        if (economy == null || amount <= 0 || player == null) return false;

        try {
            EconomyResponse resp = economy.depositPlayer(player, amount);
            if (plugin.isDebugMode()) {
                plugin.getLogger().info(String.format("Vault 发放金币: %s, 金额: %.2f, 成功: %s",
                        player.getName(), amount, resp.transactionSuccess()));
            }
            return resp.transactionSuccess();
        } catch (Exception e) {
            plugin.getLogger().warning("Vault 发放金币失败: " + e.getMessage());
            return false;
        }
    }

    public boolean depositMoney(OfflinePlayer player, double amount) {
        if (economy == null || amount <= 0 || player == null) return false;

        try {
            EconomyResponse resp = economy.depositPlayer(player, amount);
            return resp.transactionSuccess();
        } catch (Exception e) {
            plugin.getLogger().warning("Vault 发放金币失败: " + e.getMessage());
            return false;
        }
    }

    public boolean depositMoney(java.util.UUID uuid, double amount) {
        return depositMoney(Bukkit.getOfflinePlayer(uuid), amount);
    }

    public boolean depositPoint(Player player, int amount) {
        if (playerPointsAPI == null || amount <= 0 || player == null) return false;

        try {
            boolean success = playerPointsAPI.give(player.getUniqueId(), amount);
            if (plugin.isDebugMode()) {
                plugin.getLogger().info(String.format("PlayerPoints 发放点券: %s, 数量: %d, 成功: %s",
                        player.getName(), amount, success));
            }
            return success;
        } catch (Exception e) {
            plugin.getLogger().warning("PlayerPoints 发放点券失败: " + e.getMessage());
            return false;
        }
    }

    public boolean isVaultPresent() { return economy != null; }
    public boolean isPlaceholderAPIEnabled() { return placeholderAPIEnabled; }
    public boolean isPlayerPointsPresent() { return playerPointsAPI != null; }
}
