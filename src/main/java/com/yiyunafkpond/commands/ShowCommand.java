package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.pond.Pond;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/** 用粒子显示挂机池边界。 */
public class ShowCommand extends BaseCommand {
    public ShowCommand(YiyunAFKpond plugin) {
        super(plugin, "show", "yiyunafkpond.admin.info", "pond", true);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        Pond pond;
        if (args.length < 2) {
            pond = plugin.getPondManager().resolvePondFor(player, player.getLocation());
            if (pond == null) {
                usage(sender);
                return true;
            }
        } else {
            pond = requirePond(sender, args[1]);
            if (pond == null) return true;
        }
        if (pond.getWorld() == null || !pond.getWorld().equals(player.getWorld())) {
            send(sender, "command.show.other-world", "pool_name", pond.getName(), "world", pond.getWorldName());
            return true;
        }
        plugin.getSelectionManager().showPondBounds(player, pond);
        send(sender, "command.show.success", "pool_name", pond.getName());
        return true;
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        return args.length == 2 ? pondIds(args[1]) : List.of();
    }
}
