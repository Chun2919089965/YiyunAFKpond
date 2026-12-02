package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.reward.RewardManager;
import com.yiyunafkpond.reward.RewardSession.Kind;
import com.yiyunafkpond.util.DurationParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** 玩家查看自己的挂机情况。 */
public class MeCommand extends BaseCommand {

    public MeCommand(YiyunAFKpond plugin) {
        super(plugin, "me", "yiyunafkpond.use", "player", true);
    }

    @Override
    public List<String> getAliases() {
        return List.of("status", "我");
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        PlayerData data = plugin.getDataManager().getOrCreatePlayerData(player);
        lang().sendRaw(player, "command.me.header", "player", player.getName());

        Pond current = data.isAfk() ? plugin.getPondManager().getPond(data.getCurrentPondId()) : null;
        if (current != null) {
            lang().sendRaw(player, "command.me.current", "pool_name", current.getName(), "pool_id", current.getId());
            List<Component> next = new ArrayList<>();
            addNext(player, next, Kind.EXP, "command.me.next-exp");
            addNext(player, next, Kind.MONEY, "command.me.next-money");
            addNext(player, next, Kind.POINTS, "command.me.next-points");
            addNext(player, next, Kind.ITEMS, "command.me.next-items");
            if (!next.isEmpty()) {
                Component line = lang().component("command.me.next")
                        .replaceText(b -> b.matchLiteral("{list}").once()
                                .replacement(Component.join(JoinConfiguration.separator(lang().component("reward.separator")), next)));
                player.sendMessage(line);
            }
        } else {
            lang().sendRaw(player, "command.me.not-in-pond");
        }

        Set<String> ponds = new TreeSet<>();
        ponds.addAll(data.getPoolTodayExp().keySet());
        ponds.addAll(data.getPoolTodayMoney().keySet());
        ponds.addAll(data.getPoolTodayPoint().keySet());
        ponds.addAll(data.getPoolTodayAfkTime().keySet());
        if (ponds.isEmpty()) {
            lang().sendRaw(player, "command.me.today-empty");
        } else {
            lang().sendRaw(player, "command.me.today-header");
            for (String pondId : ponds) {
                Pond pond = plugin.getPondManager().getPond(pondId);
                String name = pond != null ? pond.getName() : pondId;
                lang().sendRaw(player, "command.me.today-line",
                        "pool_name", name,
                        "time", DurationParser.formatHuman(data.getDailyAfkTimeByPool(pondId) / 1000),
                        "exp", data.getDailyExpByPool(pondId),
                        "exp_max", pond != null ? plugin.getUiManager().limitText(pond.getExpMaxDaily(), false) : "-",
                        "money", RewardManager.formatMoney(data.getDailyMoneyByPool(pondId)),
                        "money_max", pond != null ? plugin.getUiManager().limitText(pond.getMoneyMaxDaily(), true) : "-",
                        "points", data.getDailyPointByPool(pondId),
                        "points_max", pond != null ? plugin.getUiManager().limitText(pond.getPointMaxDaily(), false) : "-");
            }
        }
        lang().sendRaw(player, "command.me.total",
                "time", DurationParser.formatHuman(data.getTotalAfkTime() / 1000),
                "exp", data.getTotalXpGained(),
                "money", RewardManager.formatMoney(data.getTotalMoneyGained()),
                "points", data.getTotalPointGained());
        return true;
    }

    private void addNext(Player player, List<Component> parts, Kind kind, String key) {
        long seconds = plugin.getRewardManager().getSecondsUntil(player.getUniqueId(), kind);
        if (seconds > 0) parts.add(lang().component(key, "time", DurationParser.formatHuman(seconds)));
    }
}
