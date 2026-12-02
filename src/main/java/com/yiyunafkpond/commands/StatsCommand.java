package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.reward.RewardManager;
import com.yiyunafkpond.util.DurationParser;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** 全服统计（从存储汇总，包含离线玩家）与单池统计。 */
public class StatsCommand extends BaseCommand {
    public StatsCommand(YiyunAFKpond plugin) {
        super(plugin, "stats", "yiyunafkpond.admin.stats", "data", false);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length == 1) {
            showGlobal(sender);
        } else if (args[1].equalsIgnoreCase("pool") || args[1].equalsIgnoreCase("pond")) {
            if (args.length < 3) {
                usage(sender);
                return true;
            }
            Pond pond = requirePond(sender, args[2]);
            if (pond != null) showPond(sender, pond);
        } else {
            // 兼容 1.0.x 的 /yafk stats <玩家>
            String[] forwarded = {"player", "info", args[1]};
            ((PlayerSubCommand) plugin.getCommandManager().getSubCommand("player")).execute(sender, forwarded);
        }
        return true;
    }

    private void showGlobal(CommandSender sender) {
        send(sender, "common.loading");
        plugin.getDataManager().aggregateAsync().whenComplete((stats, error) -> {
            if (error != null) {
                send(sender, "common.storage-error");
                plugin.getLogger().warning("统计数据汇总失败: " + error.getMessage());
                return;
            }
            lang().sendLines(sender, "command.stats.global",
                    "players", stats.players(),
                    "ponds", plugin.getPondManager().getPonds().size(),
                    "afk_now", plugin.getPondManager().getTotalTrackedPlayers(),
                    "time", DurationParser.formatHuman(stats.afkMillis() / 1000),
                    "exp", stats.exp(),
                    "money", RewardManager.formatMoney(stats.money()),
                    "points", stats.points());
            for (Pond pond : plugin.getPondManager().getPonds()) {
                lang().sendRaw(sender, "command.stats.pond-line", "pool_name", pond.getName(), "id", pond.getId(),
                        "online", plugin.getPondManager().getTrackedPlayerCount(pond.getId()));
            }
        });
    }

    private void showPond(CommandSender sender, Pond pond) {
        List<Player> players = plugin.getPondManager().getPlayersInPond(pond);
        List<String> names = new ArrayList<>();
        for (Player player : players) names.add(player.getName());
        lang().sendLines(sender, "command.stats.pond",
                "pool_name", pond.getName(), "id", pond.getId(),
                "online", players.size(),
                "players", names.isEmpty() ? lang().raw("common.none") : String.join(", ", names));
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) {
            List<String> options = new ArrayList<>(List.of("pool"));
            options.addAll(onlinePlayers(args[1]));
            return filter(options, args[1]);
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("pool")) return pondIds(args[2]);
        return List.of();
    }
}
