package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

public class SelectionCommand extends BaseCommand {
    public SelectionCommand(YiyunAFKpond plugin) {
        super(plugin, "selection", "yiyunafkpond.admin.select", "pond", true);
    }

    @Override
    public List<String> getAliases() {
        return List.of("sel");
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        if (args.length < 2 || args[1].equalsIgnoreCase("wand")) {
            plugin.getSelectionManager().giveSelectionTool(player);
        } else if (args[1].equalsIgnoreCase("clear")) {
            plugin.getSelectionManager().clearSelection(player);
        } else {
            usage(sender);
        }
        return true;
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        return args.length == 2 ? filter(List.of("wand", "clear"), args[1]) : List.of();
    }
}
