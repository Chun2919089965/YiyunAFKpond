package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import org.bukkit.command.CommandSender;

/** 运行状态一览。 */
public class PerformanceCommand extends BaseCommand {
    public PerformanceCommand(YiyunAFKpond plugin) {
        super(plugin, "perf", "yiyunafkpond.performance", "system", false);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        Runtime runtime = Runtime.getRuntime();
        long used = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024);
        long max = runtime.maxMemory() / (1024 * 1024);
        lang().sendLines(sender, "command.perf.lines",
                "memory_used", used,
                "memory_max", max,
                "storage", plugin.getDataManager().getStorageType(),
                "loaded", plugin.getDataManager().getLoadedCount(),
                "pending", plugin.getDataManager().getPendingSaveCount(),
                "ponds", plugin.getPondManager().getPonds().size(),
                "afk", plugin.getPondManager().getTotalTrackedPlayers(),
                "folia", plugin.getSchedulerManager().getAdapter().isFolia(),
                "debug", lang().raw(plugin.isDebugMode() ? "common.on" : "common.off"));
        return true;
    }
}
