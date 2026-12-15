package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.reward.RewardSession.Kind;
import com.yiyunafkpond.reward.item.ItemRewardSettings;
import com.yiyunafkpond.util.DurationParser;
import com.yiyunafkpond.util.NumberRange;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;

import java.util.List;

/** 挂机池信息面板。 */
public class InfoCommand extends BaseCommand {
    public InfoCommand(YiyunAFKpond plugin) {
        super(plugin, "info", "yiyunafkpond.admin.info", "pond", false);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender);
            return true;
        }
        Pond pond = requirePond(sender, args[1]);
        if (pond == null) return true;

        String status = pond.getWorld() == null ? lang().raw("command.list.status-unloaded")
                : lang().raw(pond.isEnabled() ? "common.enabled" : "common.disabled");
        Location entry = pond.getTeleportEntryPoint();
        lang().sendLines(sender, "command.info.lines",
                "id", pond.getId(),
                "pool_name", pond.getName(),
                "status", status,
                "online", plugin.getPondManager().getTrackedPlayerCount(pond.getId()),
                "world", pond.getWorldName(),
                "min", pond.getMinX() + ", " + pond.getMinY() + ", " + pond.getMinZ(),
                "max", pond.getMaxX() + ", " + pond.getMaxY() + ", " + pond.getMaxZ(),
                "size", pond.getSize(),
                "permission", pond.getRequiredPermission() != null ? pond.getRequiredPermission() : lang().raw("command.info.no-permission"),
                "entry", entry != null ? String.format("%.1f, %.1f, %.1f", entry.getX(), entry.getY(), entry.getZ()) : lang().raw("common.none"),
                "exp", rewardLine(Kind.EXP, pond.isExpEnabled(), pond.getExpInterval(), pond.getExpRange(), true,
                        pond.getXpRate(), pond.getExpMaxDaily(), false),
                "money", rewardLine(Kind.MONEY, pond.isMoneyEnabled(), pond.getMoneyInterval(), pond.getMoneyRange(), false,
                        pond.getMoneyRate(), pond.getMoneyMaxDaily(), true),
                "points", rewardLine(Kind.POINTS, pond.isPointEnabled(), pond.getPointInterval(), pond.getPointRange(), true,
                        pond.getPointRate(), pond.getPointMaxDaily(), false),
                "items", itemsLine(pond.getItemRewardSettings()),
                "commands", commandsLine(pond),
                "toggle", lang().raw(pond.isEnabled() ? "command.info.disable" : "command.info.enable"));
        return true;
    }

    private String rewardLine(Kind kind, boolean enabled, long interval, NumberRange range, boolean integer,
                              double multiplier, double limit, boolean decimalLimit) {
        if (!enabled) return lang().raw("command.info.off");
        if (plugin.getRewardManager().isServerDisabled(kind)) return lang().raw("command.info.server-disabled");
        String multiplierText = multiplier == 1.0 ? "" : LanguageManager.format(lang().raw("command.info.multiplier"), "value", trim(multiplier));
        return LanguageManager.format(lang().raw("command.info.reward"),
                "every", DurationParser.formatHuman(interval),
                "amount", range.display(integer),
                "multiplier", multiplierText,
                "limit", plugin.getUiManager().limitText(limit, decimalLimit));
    }

    private String itemsLine(ItemRewardSettings items) {
        if (!items.isEnabled()) return lang().raw("command.info.off");
        return LanguageManager.format(lang().raw("command.info.items"),
                "every", DurationParser.formatHuman(items.getIntervalSeconds()),
                "rolls", items.getRolls(),
                "chance", trim(items.getChance()),
                "count", items.getEntries().size(),
                "limit", items.getMaxSuccessfulRollsDaily() > 0 ? String.valueOf(items.getMaxSuccessfulRollsDaily()) : lang().raw("common.unlimited"));
    }

    private String commandsLine(Pond pond) {
        if (pond.getCommands().isEmpty() || !pond.isCommandsEnabled()) return lang().raw("command.info.off");
        return LanguageManager.format(lang().raw("command.info.commands"),
                "every", DurationParser.formatHuman(pond.getCommandInterval()),
                "count", pond.getCommands().size());
    }

    static String trim(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        return args.length == 2 ? pondIds(args[1]) : List.of();
    }
}
