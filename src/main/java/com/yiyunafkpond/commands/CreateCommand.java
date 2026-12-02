package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.pond.PondManager;
import com.yiyunafkpond.pond.selection.PondSelection;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

public class CreateCommand extends BaseCommand {
    public CreateCommand(YiyunAFKpond plugin) {
        super(plugin, "create", "yiyunafkpond.admin.create", "pond", true);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        if (args.length < 2) {
            usage(sender);
            return true;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (!PondManager.isValidPondId(id)) {
            send(sender, "command.create.invalid-id", "id", LanguageManager.escape(args[1]));
            return true;
        }
        if (plugin.getPondManager().pondExists(id)) {
            send(sender, "command.create.exists", "id", id);
            return true;
        }
        PondSelection selection = plugin.getSelectionManager().getSelection(player);
        if (selection == null || !selection.isComplete()) {
            send(sender, "selection.required");
            return true;
        }
        String name = args.length >= 3 ? join(args, 2) : id;

        Pond pond = plugin.getPondManager().createPond(id, name, selection.getFirstPoint().getWorld(),
                selection.getFirstPoint(), selection.getSecondPoint());
        if (pond == null) {
            send(sender, "command.create.failed");
            return true;
        }
        plugin.getSelectionManager().discardSelection(player);
        plugin.getPondManager().savePonds(true);
        plugin.rescanPlayersInPonds();
        plugin.getAuditLogger().logPoolCreate(sender, id, name);
        send(sender, "command.create.success", "id", id, "pool_name", pond.getName(), "size", pond.getSize());
        return true;
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) return List.of("<池ID>");
        if (args.length == 3) return List.of("<名称>");
        return List.of();
    }
}
