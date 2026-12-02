package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import org.bukkit.command.CommandSender;

public class ReloadCommand extends BaseCommand {
    public ReloadCommand(YiyunAFKpond plugin) {
        super(plugin, "reload", "yiyunafkpond.admin.reload", "system", false);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        long start = System.currentTimeMillis();
        try {
            plugin.reloadPluginConfiguration();
            send(sender, "command.reload.success", "ms", System.currentTimeMillis() - start,
                    "ponds", plugin.getPondManager().getPonds().size());
            if (plugin.getPondManager().isFileBroken()) {
                send(sender, "command.reload.ponds-broken");
            }
            plugin.getAuditLogger().logConfigReload(sender);
        } catch (Exception e) {
            send(sender, "command.reload.failed");
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "重载失败", e);
        }
        return true;
    }
}
