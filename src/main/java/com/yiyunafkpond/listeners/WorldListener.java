package com.yiyunafkpond.listeners;

import com.yiyunafkpond.YiyunAFKpond;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

import java.util.List;

public class WorldListener implements Listener {
    private final YiyunAFKpond plugin;

    public WorldListener(YiyunAFKpond plugin) {
        this.plugin = plugin;
    }

    /** 启动后才加载的世界（多世界插件等）：把属于它的挂机池绑定上去。 */
    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        if (!plugin.isPondsLoaded()) return;
        List<String> activated = plugin.getPondManager().loadPondsForWorld(event.getWorld().getName());
        if (!activated.isEmpty()) {
            plugin.rescanPlayersInPonds();
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onWorldUnload(WorldUnloadEvent event) {
        if (!plugin.isPondsLoaded()) return;
        plugin.getPondManager().unloadPondsForWorld(event.getWorld().getName());
    }
}
