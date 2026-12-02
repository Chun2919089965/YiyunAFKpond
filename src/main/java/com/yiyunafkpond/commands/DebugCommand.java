package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import org.bukkit.command.CommandSender;

public class DebugCommand extends BaseCommand {
    public DebugCommand(YiyunAFKpond plugin) {
        super(plugin, "debug", "yiyunafkpond.admin.debug", "system", false);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        boolean enabled = !plugin.isDebugMode();
        plugin.setDebugMode(enabled);
        send(sender, enabled ? "command.debug.on" : "command.debug.off");
        return true;
    }
}
