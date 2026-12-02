package com.yiyunafkpond.placeholder;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.reward.RewardManager;
import com.yiyunafkpond.reward.RewardSession.Kind;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * PlaceholderAPI 变量，标识符 yap。
 */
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
        return String.join(", ", plugin.getPluginMeta().getAuthors());
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onPlaceholderRequest(Player player, String identifier) {
        if (player == null || !plugin.isFullyInitialized()) return "";
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId());
        String pondId = data != null && data.isAfk() ? data.getCurrentPondId() : null;

        if (identifier.startsWith("pond_")) {
            return handlePondPlaceholder(identifier, data, pondId);
        }

        String none = plugin.getLanguageManager().raw("common.none");
        switch (identifier.toLowerCase(Locale.ROOT)) {
            case "afk":
                return plugin.getLanguageManager().raw(pondId != null ? "common.yes" : "common.no");
            case "current_pond": {
                Pond pond = plugin.getPondManager().getPond(pondId);
                return pond != null ? pond.getName() : none;
            }
            case "current_pond_id":
                return pondId != null ? pondId : none;
            case "next_reward":
                return seconds(plugin.getRewardManager().getSecondsUntilNextReward(player.getUniqueId()));
            case "next_exp":
                return seconds(plugin.getRewardManager().getSecondsUntil(player.getUniqueId(), Kind.EXP));
            case "next_money":
                return seconds(plugin.getRewardManager().getSecondsUntil(player.getUniqueId(), Kind.MONEY));
            case "next_point":
                return seconds(plugin.getRewardManager().getSecondsUntil(player.getUniqueId(), Kind.POINTS));
            case "pool_count":
                return String.valueOf(plugin.getPondManager().getPonds().size());
            case "afk_players":
                return String.valueOf(plugin.getPondManager().getTotalTrackedPlayers());
            default:
                break;
        }

        if (data == null) return "0";
        return switch (identifier.toLowerCase(Locale.ROOT)) {
            case "today_xp" -> String.valueOf(data.getTodayExp());
            case "today_money" -> RewardManager.formatMoney(data.getTodayMoney());
            case "today_point" -> String.valueOf(data.getTodayPoint());
            case "total_afk_time" -> String.valueOf(data.getTotalAfkTime() / 1000);
            case "total_xp" -> String.valueOf(data.getTotalXpGained());
            case "total_money" -> RewardManager.formatMoney(data.getTotalMoneyGained());
            case "total_point" -> String.valueOf(data.getTotalPointGained());
            default -> null;
        };
    }

    private static String seconds(long value) {
        return value > 0 ? String.valueOf(value) : "0";
    }

    private String handlePondPlaceholder(String identifier, PlayerData data, String currentPondId) {
        String[] parts = splitPondIdentifier(identifier);
        if (parts == null) return null;

        String targetPondId = parts[0].equals("current") ? currentPondId : parts[0];
        if (targetPondId == null) return "0";
        Pond pond = plugin.getPondManager().getPond(targetPondId);
        if (pond == null) return null;

        return switch (parts[1]) {
            case "name" -> pond.getName();
            case "enabled" -> String.valueOf(pond.isEnabled());
            case "online" -> String.valueOf(plugin.getPondManager().getTrackedPlayerCount(targetPondId));
            case "today-xp" -> data == null ? "0" : String.valueOf(data.getDailyExpByPool(targetPondId));
            case "today-money" -> data == null ? "0.00" : RewardManager.formatMoney(data.getDailyMoneyByPool(targetPondId));
            case "today-point" -> data == null ? "0" : String.valueOf(data.getDailyPointByPool(targetPondId));
            case "xp-max" -> String.valueOf(pond.getExpMaxDaily());
            case "money-max" -> RewardManager.formatMoney(pond.getMoneyMaxDaily());
            case "point-max" -> String.valueOf((long) pond.getPointMaxDaily());
            case "xp-rate" -> String.valueOf(pond.getXpRate());
            case "money-rate" -> String.format(Locale.ROOT, "%.2f", pond.getMoneyRate());
            case "point-rate" -> String.valueOf(pond.getPointRate());
            default -> null;
        };
    }

    /**
     * 把 pond_&lt;池ID&gt;_&lt;属性&gt; 拆分为 [池ID, 属性]。
     * 池 ID 允许包含下划线而属性名不含下划线，因此按最后一个下划线切分。
     */
    static String[] splitPondIdentifier(String identifier) {
        if (identifier == null || !identifier.startsWith("pond_")) return null;
        String rest = identifier.substring("pond_".length());
        int separator = rest.lastIndexOf('_');
        if (separator <= 0 || separator == rest.length() - 1) return null;
        return new String[]{rest.substring(0, separator), rest.substring(separator + 1)};
    }

    /** 兼容旧调用。 */
    public void registerExpansion() {
        this.register();
    }
}
