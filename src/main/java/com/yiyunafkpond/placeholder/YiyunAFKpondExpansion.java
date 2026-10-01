package com.yiyunafkpond.placeholder;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.entity.Player;

import java.util.Map;

public class YiyunAFKpondExpansion extends PlaceholderExpansion {
    private final YiyunAFKpond plugin;

    public YiyunAFKpondExpansion(YiyunAFKpond plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "yap";
    }

    @Override
    public String getAuthor() {
        return plugin.getDescription().getAuthors().get(0);
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onPlaceholderRequest(Player player, String identifier) {
        if (player == null) {
            return "";
        }

        PlayerData playerData = plugin.getDataManager().getOrCreatePlayerData(player);
        String pondId = playerData.getCurrentPondId();

        if (identifier.startsWith("pond_")) {
            return handlePondPlaceholder(identifier, playerData, pondId);
        }

        switch (identifier.toLowerCase()) {
            case "afk":
                return playerData.isAfk() ? "是" : "否";

            case "current_pond":
                if (pondId != null) {
                    Pond pond = plugin.getPondManager().getPond(pondId);
                    return pond != null ? pond.getName() : "无";
                }
                return "无";

            case "current_pond_id":
                return pondId != null ? pondId : "无";

            case "today_xp":
                return String.valueOf(playerData.getTodayExp());

            case "today_money":
                return String.format("%.2f", playerData.getTodayMoney());

            case "today_point":
                return String.valueOf(playerData.getTodayPoint());

            case "total_afk_time":
                return String.valueOf(playerData.getTotalAfkTime() / 1000);

            case "total_xp":
                return String.valueOf(playerData.getTotalXpGained());

            case "total_money":
                return String.format("%.2f", playerData.getTotalMoneyGained());

            case "total_point":
                return String.valueOf(playerData.getTotalPointGained());

            case "pool_count":
                return String.valueOf(plugin.getPondManager().getPonds().size());

            default:
                return null;
        }
    }

    private String handlePondPlaceholder(String identifier, PlayerData playerData, String currentPondId) {
        String[] parts = splitPondIdentifier(identifier);
        if (parts == null) return null;

        String targetPondId = parts[0].equals("current") ? currentPondId : parts[0];
        if (targetPondId == null) return "0";

        Pond pond = plugin.getPondManager().getPond(targetPondId);
        if (pond == null) return null;

        String property = parts[1];

        switch (property) {
            case "name":
                return pond.getName();
            case "enabled":
                return String.valueOf(pond.isEnabled());
            case "online":
                return String.valueOf(plugin.getPondManager().getTrackedPlayerCount(targetPondId));
            case "today-xp":
                return String.valueOf(playerData.getDailyExpByPool(targetPondId));
            case "today-money":
                return String.format("%.2f", playerData.getDailyMoneyByPool(targetPondId));
            case "today-point":
                return String.valueOf(playerData.getDailyPointByPool(targetPondId));
            case "xp-max":
                return String.valueOf(pond.getExpMaxDaily());
            case "money-max":
                return String.format("%.2f", pond.getMoneyMaxDaily());
            case "point-max":
                return String.valueOf((int) pond.getPointMaxDaily());
            case "xp-rate":
                return String.valueOf(pond.getXpRate());
            case "money-rate":
                return String.format("%.2f", pond.getMoneyRate());
            case "point-rate":
                return String.valueOf(pond.getPointRate());
            default:
                return null;
        }
    }

    /**
     * 将 pond_&lt;池ID&gt;_&lt;属性&gt; 拆分为 [池ID, 属性]。
     * 池 ID 允许包含下划线而属性名（name、today-xp 等）不含下划线，因此按最后一个下划线切分。
     */
    static String[] splitPondIdentifier(String identifier) {
        if (identifier == null || !identifier.startsWith("pond_")) return null;
        String rest = identifier.substring("pond_".length());
        int separator = rest.lastIndexOf('_');
        if (separator <= 0 || separator == rest.length() - 1) return null;
        return new String[]{rest.substring(0, separator), rest.substring(separator + 1)};
    }

    public void registerExpansion() {
        this.register();
    }
}
