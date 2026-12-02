package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.pond.Pond;
import org.bukkit.command.CommandSender;

import java.util.List;

public class ListCommand extends BaseCommand {
    public ListCommand(YiyunAFKpond plugin) {
        super(plugin, "list", "yiyunafkpond.admin.list", "pond", false);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        List<Pond> ponds = plugin.getPondManager().getPonds();
        lang().sendRaw(sender, "command.list.header", "count", ponds.size());
        if (ponds.isEmpty()) {
            lang().sendRaw(sender, "command.list.empty");
            return true;
        }
        for (Pond pond : ponds) {
            String status;
            if (pond.getWorld() == null) {
                status = lang().raw("command.list.status-unloaded");
            } else {
                status = lang().raw(pond.isEnabled() ? "command.list.status-on" : "command.list.status-off");
            }
            lang().sendRaw(sender, "command.list.entry",
                    "status", status,
                    "id", pond.getId(),
                    "pool_name", pond.getName(),
                    "world", pond.getWorldName(),
                    "online", plugin.getPondManager().getTrackedPlayerCount(pond.getId()));
        }
        return true;
    }
}
