package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.pond.Pond;
import org.bukkit.command.CommandSender;

import java.util.List;

public class ToggleCommand extends BaseCommand {
    public ToggleCommand(YiyunAFKpond plugin) {
        super(plugin, "toggle", "yiyunafkpond.admin.toggle", "pond", false);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender);
            return true;
        }
        Pond pond = requirePond(sender, args[1]);
        if (pond == null) return true;
        pond.setEnabled(!pond.isEnabled());
        plugin.getPondManager().savePonds(true);
        plugin.rescanPlayersInPonds();
        plugin.getAuditLogger().logPoolToggle(sender, pond.getId(), pond.isEnabled());
        send(sender, pond.isEnabled() ? "command.toggle.enabled" : "command.toggle.disabled",
                "pool_name", pond.getName(), "id", pond.getId());
        return true;
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        return args.length == 2 ? pondIds(args[1]) : List.of();
    }
}
