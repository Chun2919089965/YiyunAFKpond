package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.reward.RewardManager;
import com.yiyunafkpond.util.DurationParser;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 玩家数据管理：查看、重置、修改。支持离线玩家。 */
public class PlayerSubCommand extends BaseCommand {
    public PlayerSubCommand(YiyunAFKpond plugin) {
        super(plugin, "player", "yiyunafkpond.admin.player", "data", false);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            lang().sendLines(sender, "command.player.usage");
            return true;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "info", "stats" -> withPlayer(sender, args, 2, (target, data) -> showInfo(sender, target, data));
            case "reset" -> withPlayer(sender, args, 2, (target, data) -> reset(sender, args, target, data));
            case "set" -> withPlayer(sender, args, 2, (target, data) -> set(sender, args, target, data));
            case "list" -> list(sender, args);
            default -> lang().sendLines(sender, "command.player.usage");
        }
        return true;
    }

    /** 查找玩家（含离线），读取数据后回调。 */
    void withPlayer(CommandSender sender, String[] args, int index, java.util.function.BiConsumer<OfflinePlayer, PlayerData> action) {
        if (args.length <= index) {
            lang().sendLines(sender, "command.player.usage");
            return;
        }
        String name = args[index];
        OfflinePlayer target = Bukkit.getPlayerExact(name);
        if (target == null) target = Bukkit.getOfflinePlayerIfCached(name);
        if (target == null) {
            send(sender, "common.player-not-found", "player", LanguageManager.escape(name));
            return;
        }
        OfflinePlayer resolved = target;
        plugin.getDataManager().loadAsync(target.getUniqueId()).whenComplete((data, error) -> {
            if (error != null) {
                send(sender, "common.storage-error");
                plugin.getLogger().warning("读取玩家数据失败: " + error.getMessage());
                return;
            }
            if (data == null) {
                send(sender, "command.player.no-data", "player", displayName(resolved, name));
                return;
            }
            action.accept(resolved, data);
        });
    }

    private static String displayName(OfflinePlayer player, String fallback) {
        return player.getName() != null ? player.getName() : fallback;
    }

    void showInfo(CommandSender sender, OfflinePlayer target, PlayerData data) {
        String pondId = data.getCurrentPondId();
        Pond pond = pondId != null ? plugin.getPondManager().getPond(pondId) : null;
        lang().sendLines(sender, "command.player.info",
                "player", displayName(target, data.getName()),
                "online", lang().raw(target.isOnline() ? "command.player.online" : "command.player.offline"),
                "pond", pond != null ? pond.getName() : lang().raw("common.none"),
                "total_time", DurationParser.formatHuman(data.getTotalAfkTime() / 1000),
                "total_exp", data.getTotalXpGained(),
                "total_money", RewardManager.formatMoney(data.getTotalMoneyGained()),
                "total_points", data.getTotalPointGained(),
                "today_exp", data.getTodayExp(),
                "today_money", RewardManager.formatMoney(data.getTodayMoney()),
                "today_points", data.getTodayPoint());
        Map<String, Long> times = data.getPondAfkTimes();
        if (!times.isEmpty()) {
            lang().sendRaw(sender, "command.player.pond-times-header");
            times.entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                    .forEach(entry -> {
                        Pond p = plugin.getPondManager().getPond(entry.getKey());
                        lang().sendRaw(sender, "command.player.pond-time",
                                "pool_name", p != null ? p.getName() : entry.getKey(),
                                "time", DurationParser.formatHuman(entry.getValue() / 1000),
                                "exp", data.getDailyExpByPool(entry.getKey()),
                                "money", RewardManager.formatMoney(data.getDailyMoneyByPool(entry.getKey())));
                    });
        }
    }

    private void reset(CommandSender sender, String[] args, OfflinePlayer target, PlayerData data) {
        String scope = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : "all";
        String name = displayName(target, data.getName());
        switch (scope) {
            case "all" -> {
                data.resetAll();
                send(sender, "command.player.reset-all", "player", name);
            }
            case "daily", "today" -> {
                data.resetDailyData();
                send(sender, "command.player.reset-daily", "player", name);
            }
            case "pond" -> {
                if (args.length < 5) {
                    lang().sendLines(sender, "command.player.usage");
                    return;
                }
                Pond pond = findPond(args[4]);
                String pondId = pond != null ? pond.getId() : args[4];
                data.removePondAfkTime(pondId);
                data.removePoolTodayExp(pondId);
                data.removePoolTodayMoney(pondId);
                data.removePoolTodayPoint(pondId);
                data.removePoolTodayItemRolls(pondId);
                data.recalculateTodayTotals();
                send(sender, "command.player.reset-pond", "player", name, "id", pondId);
            }
            default -> {
                lang().sendLines(sender, "command.player.usage");
                return;
            }
        }
        persist(target, data);
        plugin.getAuditLogger().logPlayerReset(sender, name + " (" + scope + ")");
    }

    private void set(CommandSender sender, String[] args, OfflinePlayer target, PlayerData data) {
        // /yafk player set <玩家> pond <池ID> <exp|money|points> <值>
        if (args.length < 7 || !args[3].equalsIgnoreCase("pond")) {
            lang().sendLines(sender, "command.player.usage");
            return;
        }
        Pond pond = findPond(args[4]);
        String pondId = pond != null ? pond.getId() : args[4];
        String type = args[5].toLowerCase(Locale.ROOT);
        double value;
        try {
            value = Double.parseDouble(args[6]);
            if (value < 0 || !Double.isFinite(value)) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            send(sender, "common.invalid-number", "value", LanguageManager.escape(args[6]));
            return;
        }
        switch (type) {
            case "exp" -> data.setPoolTodayExp(pondId, (long) value);
            case "money" -> data.setPoolTodayMoney(pondId, value);
            case "points", "point" -> data.setPoolTodayPoint(pondId, (int) value);
            default -> {
                lang().sendLines(sender, "command.player.usage");
                return;
            }
        }
        data.recalculateTodayTotals();
        persist(target, data);
        send(sender, "command.player.set-success", "player", displayName(target, data.getName()),
                "id", pondId, "type", type, "value", InfoCommand.trim(value));
    }

    private void persist(OfflinePlayer target, PlayerData data) {
        Player online = target.getPlayer();
        if (online != null && plugin.getDataManager().getPlayerDataIfLoaded(online.getUniqueId()) == data) {
            plugin.getDataManager().markDirty(data);
            plugin.getUiManager().markDirty(online);
        } else {
            plugin.getDataManager().saveAsync(data);
        }
    }

    private void list(CommandSender sender, String[] args) {
        boolean afkOnly = args.length >= 3 && args[2].equalsIgnoreCase("afk");
        lang().sendRaw(sender, "command.player.list-header");
        int count = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerData data = plugin.getDataManager().getPlayerDataIfLoaded(player.getUniqueId());
            boolean afk = data != null && data.isAfk();
            if (afkOnly && !afk) continue;
            Pond pond = afk ? plugin.getPondManager().getPond(data.getCurrentPondId()) : null;
            lang().sendRaw(sender, afk ? "command.player.list-afk" : "command.player.list-idle",
                    "player", player.getName(), "pool_name", pond != null ? pond.getName() : "");
            count++;
        }
        lang().sendRaw(sender, "command.player.list-footer", "count", count);
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) return filter(List.of("info", "reset", "set", "list"), args[1]);
        String action = args[1].toLowerCase(Locale.ROOT);
        if (args.length == 3) {
            return action.equals("list") ? filter(List.of("afk"), args[2]) : onlinePlayers(args[2]);
        }
        if (action.equals("reset")) {
            if (args.length == 4) return filter(List.of("all", "daily", "pond"), args[3]);
            if (args.length == 5 && args[3].equalsIgnoreCase("pond")) return pondIds(args[4]);
        }
        if (action.equals("set")) {
            if (args.length == 4) return filter(List.of("pond"), args[3]);
            if (args.length == 5) return pondIds(args[4]);
            if (args.length == 6) return filter(List.of("exp", "money", "points"), args[5]);
        }
        return List.of();
    }
}
