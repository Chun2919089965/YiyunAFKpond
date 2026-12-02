package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.reward.item.ItemRewardEntry;
import com.yiyunafkpond.reward.item.ItemRewardService;
import com.yiyunafkpond.reward.item.ItemRewardSettings;
import com.yiyunafkpond.util.DurationParser;
import com.yiyunafkpond.util.NumberRange;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /yafk item &lt;add|remove|list|test&gt; ... */
public final class ItemCommand extends BaseCommand {

    public ItemCommand(YiyunAFKpond plugin) {
        super(plugin, "item", "yiyunafkpond.admin.item", "reward", false);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 3) {
            lang().sendLines(sender, "command.item.usage");
            return true;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        Pond pond = requirePond(sender, args[2]);
        if (pond == null) return true;

        switch (action) {
            case "add" -> add(sender, args, pond);
            case "remove", "delete" -> remove(sender, args, pond);
            case "list" -> list(sender, pond);
            case "test" -> test(sender, args, pond);
            default -> lang().sendLines(sender, "command.item.usage");
        }
        return true;
    }

    private void add(CommandSender sender, String[] args, Pond pond) {
        if (!(sender instanceof Player player)) {
            send(sender, "common.player-only");
            return;
        }
        if (args.length < 5) {
            lang().sendLines(sender, "command.item.usage");
            return;
        }
        String entryId = args[3];
        if (!ItemRewardEntry.isValidId(entryId)) {
            send(sender, "command.item.invalid-id");
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.getType().isAir()) {
            send(sender, "command.item.empty-hand");
            return;
        }
        try {
            double weight = Double.parseDouble(args[4]);
            NumberRange amount;
            if (args.length >= 7) {
                amount = NumberRange.parse(args[5] + "-" + args[6]);
            } else if (args.length == 6) {
                amount = NumberRange.parse(args[5]);
            } else {
                amount = NumberRange.fixed(1);
            }
            ItemRewardEntry entry = new ItemRewardEntry(entryId, ItemRewardEntry.SourceType.CAPTURED, true, weight,
                    (int) amount.min(), (int) amount.max(), held);
            boolean replaced = pond.getItemRewardSettings().getEntry(entryId) != null;
            pond.getItemRewardSettings().putEntry(entry);
            plugin.getPondManager().savePonds(true);
            send(sender, replaced ? "command.item.replaced" : "command.item.added",
                    "entry", entryId, "item", LanguageManager.escape(ItemRewardService.getDisplayName(held)),
                    "weight", InfoCommand.trim(weight), "amount", amount.display(true), "pool_name", pond.getName());
            if (!pond.getItemRewardSettings().isEnabled()) {
                send(sender, "command.item.hint-enable", "id", pond.getId());
            }
        } catch (IllegalArgumentException e) {
            send(sender, "command.item.invalid", "reason", LanguageManager.escape(e.getMessage()));
        }
    }

    private void remove(CommandSender sender, String[] args, Pond pond) {
        if (args.length < 4) {
            lang().sendLines(sender, "command.item.usage");
            return;
        }
        ItemRewardEntry removed = pond.getItemRewardSettings().removeEntry(args[3]);
        if (removed == null) {
            send(sender, "command.item.not-found", "entry", LanguageManager.escape(args[3]));
            return;
        }
        plugin.getPondManager().savePonds(true);
        send(sender, "command.item.removed", "entry", removed.getId(), "pool_name", pond.getName());
    }

    private void list(CommandSender sender, Pond pond) {
        ItemRewardSettings settings = pond.getItemRewardSettings();
        lang().sendRaw(sender, "command.item.list-header", "pool_name", pond.getName(),
                "status", lang().raw(settings.isEnabled() ? "common.enabled" : "common.disabled"),
                "every", DurationParser.formatHuman(settings.getIntervalSeconds()),
                "rolls", settings.getRolls(),
                "chance", InfoCommand.trim(settings.getChance()),
                "limit", settings.getMaxSuccessfulRollsDaily() > 0
                        ? String.valueOf(settings.getMaxSuccessfulRollsDaily()) : lang().raw("common.unlimited"),
                "when_full", settings.getOverflowPolicy().name().toLowerCase(Locale.ROOT));
        if (settings.getEntries().isEmpty()) {
            lang().sendRaw(sender, "command.item.list-empty", "id", pond.getId());
            return;
        }
        double total = settings.getEntries().stream().filter(ItemRewardEntry::isEnabled)
                .mapToDouble(ItemRewardEntry::getWeight).sum();
        for (ItemRewardEntry entry : settings.getEntries()) {
            double percent = entry.isEnabled() && total > 0 ? entry.getWeight() / total * 100.0 : 0;
            lang().sendRaw(sender, entry.isEnabled() ? "command.item.list-entry" : "command.item.list-entry-disabled",
                    "entry", entry.getId(),
                    "id", pond.getId(),
                    "item", LanguageManager.escape(ItemRewardService.getDisplayName(entry.getTemplate())),
                    "amount", NumberRange.parse(entry.getMinAmount() + "-" + entry.getMaxAmount()).display(true),
                    "weight", InfoCommand.trim(entry.getWeight()),
                    "percent", String.format(Locale.ROOT, "%.1f", percent));
        }
    }

    private void test(CommandSender sender, String[] args, Pond pond) {
        Player target = args.length >= 4 ? Bukkit.getPlayerExact(args[3])
                : sender instanceof Player player ? player : null;
        if (target == null) {
            send(sender, "common.player-not-found", "player", args.length >= 4 ? LanguageManager.escape(args[3]) : "-");
            return;
        }
        plugin.getSchedulerManager().getAdapter().runForEntity(target, () -> {
            ItemRewardService.Result result = plugin.getRewardManager().getItemRewardService().grantTestReward(target, pond);
            if (result.granted()) {
                send(sender, "command.item.test-success", "player", target.getName(),
                        "item", LanguageManager.escape(result.itemName()), "amount", result.amount());
            } else {
                send(sender, "command.item.test-failed", "player", target.getName(),
                        "reason", lang().raw("command.item.test-reason." + result.reason()));
            }
        });
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) return filter(List.of("add", "remove", "list", "test"), args[1]);
        if (args.length == 3) return pondIds(args[2]);
        String action = args[1].toLowerCase(Locale.ROOT);
        if (args.length == 4) {
            if (action.equals("remove")) {
                var pond = findPond(args[2]);
                if (pond == null) return List.of();
                List<String> ids = new ArrayList<>();
                pond.getItemRewardSettings().getEntries().forEach(entry -> ids.add(entry.getId()));
                return filter(ids, args[3]);
            }
            if (action.equals("test")) return onlinePlayers(args[3]);
            if (action.equals("add")) return List.of("<奖励ID>");
        }
        if (action.equals("add")) {
            if (args.length == 5) return List.of("<权重>");
            if (args.length == 6) return List.of("<数量，如 1 或 1-3>");
        }
        return List.of();
    }
}
