package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 分组显示、可点击填入的帮助。 */
public class HelpCommand extends BaseCommand {
    private static final List<String> GROUP_ORDER = List.of("player", "pond", "reward", "data", "system");
    private final CommandManager manager;

    public HelpCommand(YiyunAFKpond plugin, CommandManager manager) {
        super(plugin, "help", "yiyunafkpond.user", "player", false);
        this.manager = manager;
    }

    @Override
    public List<String> getAliases() {
        return List.of("?", "帮助");
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        Map<String, List<SubCommand>> groups = new LinkedHashMap<>();
        for (String group : GROUP_ORDER) groups.put(group, new ArrayList<>());
        for (SubCommand sub : manager.getOrderedSubCommands()) {
            if (sub.isHidden() || !sender.hasPermission(sub.getPermission())) continue;
            groups.computeIfAbsent(sub.getGroup(), k -> new ArrayList<>()).add(sub);
        }

        lang().sendRaw(sender, "command.help.header", "version", plugin.getPluginMeta().getVersion());
        for (Map.Entry<String, List<SubCommand>> group : groups.entrySet()) {
            if (group.getValue().isEmpty()) continue;
            lang().sendRaw(sender, "command.help.group", "group", lang().raw("command.help.groups." + group.getKey()));
            for (SubCommand sub : group.getValue()) {
                lang().sendRaw(sender, "command.help.entry",
                        "usage", sub.getUsage(),
                        "suggest", "/yafk " + sub.getName() + " ",
                        "description", sub.getDescription());
            }
        }
        lang().sendRaw(sender, "command.help.footer");
        return true;
    }
}
