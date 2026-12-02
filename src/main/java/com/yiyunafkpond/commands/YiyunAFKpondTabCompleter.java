package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.List;

public class YiyunAFKpondTabCompleter implements TabCompleter {
    private final YiyunAFKpond plugin;

    public YiyunAFKpondTabCompleter(YiyunAFKpond plugin) {
        this.plugin = plugin;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (plugin.getCommandManager() == null) return List.of();
        return plugin.getCommandManager().complete(sender, args);
    }
}
