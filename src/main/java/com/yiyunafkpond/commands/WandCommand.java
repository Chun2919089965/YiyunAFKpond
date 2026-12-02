package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** /yafk wand：领取选区工具。 */
public class WandCommand extends BaseCommand {
    public WandCommand(YiyunAFKpond plugin) {
        super(plugin, "wand", "yiyunafkpond.admin.select", "pond", true);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        plugin.getSelectionManager().giveSelectionTool((Player) sender);
        return true;
    }
}
