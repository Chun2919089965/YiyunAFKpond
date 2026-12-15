package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.pond.Pond;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

public class TpCommand extends BaseCommand {
    public TpCommand(YiyunAFKpond plugin) {
        super(plugin, "tp", "yiyunafkpond.admin.tp", "pond", true);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        if (args.length < 2) {
            usage(sender);
            return true;
        }
        Pond pond = requirePond(sender, args[1]);
        if (pond == null) return true;
        if (!pond.isEnabled()) {
            send(sender, "command.tp.disabled", "pool_name", pond.getName());
            return true;
        }
        // 和走进池子用同一套进入权限判断：没有进入权限的话，传送到池中心也会被取消
        if (!plugin.getSecurityManager().canPlayerEnterPool(player, pond)) {
            String permission = pond.getRequiredPermission() != null
                    ? pond.getRequiredPermission() : "yiyunafkpond.pool." + pond.getId();
            send(sender, "command.tp.no-access", "pool_name", pond.getName(), "id", pond.getId(),
                    "permission", permission);
            return true;
        }
        Location target = pond.getCenterLocation();
        if (target == null) {
            send(sender, "command.tp.world-unloaded", "pool_name", pond.getName());
            return true;
        }
        target.setYaw(player.getLocation().getYaw());
        target.setPitch(player.getLocation().getPitch());

        var listener = plugin.getPlayerListener();
        if (listener != null) listener.markInternalTeleport(player, target);
        Location finalTarget = target;
        player.teleportAsync(target).whenComplete((success, error) -> {
            if (listener != null) listener.clearInternalTeleport(player, finalTarget);
            if (error == null && Boolean.TRUE.equals(success)) {
                send(player, "command.tp.success", "pool_name", pond.getName());
            } else {
                send(player, "command.tp.failed", "pool_name", pond.getName());
            }
        });
        return true;
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        return args.length == 2 ? pondIds(args[1]) : List.of();
    }
}
