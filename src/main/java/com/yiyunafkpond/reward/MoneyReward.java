package com.yiyunafkpond.reward;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import org.bukkit.entity.Player;

import java.util.List;

/** 供其他插件通过 {@link RewardManager#giveReward} 直接发放金币（不受间隔和上限限制）。 */
public class MoneyReward implements RewardType {
    private final YiyunAFKpond plugin;

    public MoneyReward(YiyunAFKpond plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getName() { return "money"; }

    @Override
    public void giveReward(Player player, long amount, Pond pond) {
        giveReward(player, (double) amount, pond);
    }

    @Override
    public void giveReward(Player player, double amount, Pond pond) {
        if (amount <= 0) return;
        PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId());
        if (data == null) return;
        if (!plugin.getHookManager().depositMoney(player, amount)) return;
        data.addMoneyGained(amount);
        data.addTodayMoney(pond.getId(), amount);
        data.setLastRewardTime(System.currentTimeMillis());
        plugin.getDataManager().markDirty(data);
        plugin.getUiManager().markDirty(player);
        plugin.getUiManager().notifyRewards(player,
                List.of(plugin.getRewardManager().renderPart(pond, "money-reward", RewardManager.formatMoney(amount))));
    }
}
