package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.pond.Pond;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 删除需要二次确认，防止手滑。 */
public class RemoveCommand extends BaseCommand {
    private static final long CONFIRM_WINDOW_MS = 30_000L;
    private static final UUID CONSOLE = new UUID(0, 0);
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    private record Pending(String pondId, long time) {
    }

    public RemoveCommand(YiyunAFKpond plugin) {
        super(plugin, "remove", "yiyunafkpond.admin.delete", "pond", false);
    }

    @Override
    public List<String> getAliases() {
        return List.of("delete");
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender);
            return true;
        }
        Pond pond = requirePond(sender, args[1]);
        if (pond == null) return true;

        UUID key = sender instanceof org.bukkit.entity.Player player ? player.getUniqueId() : CONSOLE;
        boolean confirmed = args.length >= 3 && args[2].equalsIgnoreCase("confirm");
        Pending previous = pending.get(key);
        boolean recent = previous != null && previous.pondId().equals(pond.getId())
                && System.currentTimeMillis() - previous.time() < CONFIRM_WINDOW_MS;
        if (!confirmed || !recent) {
            pending.put(key, new Pending(pond.getId(), System.currentTimeMillis()));
            send(sender, "command.remove.confirm", "pool_name", pond.getName(), "id", pond.getId(),
                    "online", plugin.getPondManager().getTrackedPlayerCount(pond.getId()));
            return true;
        }
        pending.remove(key);
        plugin.getPondManager().deletePond(pond.getId());
        plugin.rescanPlayersInPonds();
        plugin.getPondManager().savePonds(true);
        plugin.getAuditLogger().logPoolDelete(sender, pond.getId());
        send(sender, "command.remove.success", "pool_name", pond.getName(), "id", pond.getId());
        return true;
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        return args.length == 2 ? pondIds(args[1]) : List.of();
    }
}
