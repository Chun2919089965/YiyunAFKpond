package com.yiyunafkpond.reward;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import org.bukkit.entity.Player;

import java.util.List;

/** 供其他插件通过 {@link RewardManager#giveReward} 直接发放经验（不受间隔和上限限制）。 */
public class XpReward implements RewardType {
    private final YiyunAFKpond plugin;

    public XpReward(YiyunAFKpond plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getName() { return "xp"; }

    @Override
    public void giveReward(Player player, long amount, Pond pond) {
        if (amount <= 0) return;
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId());
        if (data == null) return;
        player.giveExp((int) Math.min(amount, Integer.MAX_VALUE), pond.isExpApplyMending());
        data.addXpGained(amount);
        data.addTodayExp(pond.getId(), amount);
        data.setLastRewardTime(System.currentTimeMillis());
        plugin.getDataManager().markDirty(data);
        plugin.getUiManager().markDirty(player);
        plugin.getUiManager().notifyRewards(player,
                List.of(plugin.getRewardManager().renderPart(pond, "exp-reward", String.valueOf(amount))));
    }

    @Override
    public void giveReward(Player player, double amount, Pond pond) {
        giveReward(player, (long) amount, pond);
    }
}
