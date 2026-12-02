package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import org.bukkit.command.CommandSender;

import java.util.List;

/** 兼容 1.0.x 的 /yafk reset &lt;玩家&gt;，等同于 /yafk player reset &lt;玩家&gt; all。 */
public class ResetCommand extends BaseCommand {
    public ResetCommand(YiyunAFKpond plugin) {
        super(plugin, "reset", "yiyunafkpond.admin.reset", "data", false);
    }

    @Override
    public boolean isHidden() {
        return true;
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender);
            return true;
        }
        String[] forwarded = args.length >= 3
                ? new String[]{"player", "reset", args[1], args[2]}
                : new String[]{"player", "reset", args[1], "all"};
        return plugin.getCommandManager().getSubCommand("player").execute(sender, forwarded);
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) return onlinePlayers(args[1]);
        if (args.length == 3) return filter(List.of("all", "daily"), args[2]);
        return List.of();
    }
}
