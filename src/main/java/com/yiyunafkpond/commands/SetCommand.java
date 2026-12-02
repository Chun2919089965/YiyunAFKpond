package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.pond.PondConfigCodec;
import com.yiyunafkpond.pond.selection.PondSelection;
import com.yiyunafkpond.reward.item.ItemRewardSettings;
import com.yiyunafkpond.util.DurationParser;
import com.yiyunafkpond.util.NumberRange;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * /yafk set &lt;池ID&gt; &lt;设置项&gt; &lt;值&gt;
 * <p>
 * 设置项名称和 ponds.yml 中的写法一一对应（如 exp.amount、money.every），
 * 1.0.x 的驼峰写法（expRandomMin 等）仍然可用，只是不再出现在补全里。
 */
public class SetCommand extends BaseCommand {

    @FunctionalInterface
    private interface Setter {
        /** @return 修改前的值（用于提示） */
        String apply(CommandSender sender, Pond pond, String value);
    }

    private record Property(Setter setter, List<String> suggestions, boolean affectsPresence) {
    }

    private static final Set<String> PRESENCE_PROPERTIES = Set.of("enabled", "region", "permission");

    private final Map<String, Property> properties = new LinkedHashMap<>();
    private final Map<String, String> legacyAliases = new LinkedHashMap<>();
    private final Map<String, Setter> legacyOnly = new LinkedHashMap<>();

    public SetCommand(YiyunAFKpond plugin) {
        super(plugin, "set", "yiyunafkpond.admin.edit", "pond", false);
        registerProperties();
        registerLegacy();
    }

    // ==================== 设置项 ====================

    private void registerProperties() {
        add("name", (s, p, v) -> swap(p.getName(), () -> p.setName(v)), List.of("<名称>"));
        add("enabled", (s, p, v) -> swap(String.valueOf(p.isEnabled()), () -> p.setEnabled(bool(v))), bools());
        add("permission", (s, p, v) -> swap(text(p.getRequiredPermission()),
                () -> p.setRequiredPermission(isNone(v) ? null : v)), List.of("none", "yiyunafkpond.pool.<池ID>"));
        add("teleport-entry", this::setTeleportEntry, List.of("here", "none", "<x> <y> <z>"));
        add("region", this::setRegion, List.of("selection"));

        add("exp.enabled", (s, p, v) -> swap(String.valueOf(p.isExpEnabled()), () -> p.setExpEnabled(bool(v))), bools());
        add("exp.every", (s, p, v) -> swap(human(p.getExpInterval()), () -> p.setExpInterval(interval(v))), intervals());
        add("exp.amount", (s, p, v) -> swap(p.getExpRange().display(true), () -> p.setExpRange(range(v, true))), amounts());
        add("exp.multiplier", (s, p, v) -> swap(trim(p.getXpRate()), () -> p.setXpRate(nonNegative(v))), List.of("1", "1.5", "2"));
        add("exp.daily-limit", (s, p, v) -> swap(String.valueOf(p.getExpMaxDaily()), () -> p.setExpMaxDaily((long) nonNegative(v))), limits());
        add("exp.mending", (s, p, v) -> swap(String.valueOf(p.isExpApplyMending()), () -> p.setExpApplyMending(bool(v))), bools());

        add("money.enabled", (s, p, v) -> swap(String.valueOf(p.isMoneyEnabled()), () -> p.setMoneyEnabled(bool(v))), bools());
        add("money.every", (s, p, v) -> swap(human(p.getMoneyInterval()), () -> p.setMoneyInterval(interval(v))), intervals());
        add("money.amount", (s, p, v) -> swap(p.getMoneyRange().display(false), () -> p.setMoneyRange(range(v, false))), amounts());
        add("money.multiplier", (s, p, v) -> swap(trim(p.getMoneyRate()), () -> p.setMoneyRate(nonNegative(v))), List.of("1", "1.5", "2"));
        add("money.daily-limit", (s, p, v) -> swap(trim(p.getMoneyMaxDaily()), () -> p.setMoneyMaxDaily(nonNegative(v))), limits());

        add("points.enabled", (s, p, v) -> swap(String.valueOf(p.isPointEnabled()), () -> p.setPointEnabled(bool(v))), bools());
        add("points.every", (s, p, v) -> swap(human(p.getPointInterval()), () -> p.setPointInterval(interval(v))), intervals());
        add("points.amount", (s, p, v) -> swap(p.getPointRange().display(true), () -> p.setPointRange(range(v, true))), amounts());
        add("points.multiplier", (s, p, v) -> swap(trim(p.getPointRate()), () -> p.setPointRate(nonNegative(v))), List.of("1", "1.5", "2"));
        add("points.daily-limit", (s, p, v) -> swap(trim(p.getPointMaxDaily()), () -> p.setPointMaxDaily(Math.floor(nonNegative(v)))), limits());

        add("items.enabled", (s, p, v) -> swap(String.valueOf(items(p).isEnabled()), () -> items(p).setEnabled(bool(v))), bools());
        add("items.every", (s, p, v) -> swap(human(items(p).getIntervalSeconds()), () -> items(p).setIntervalSeconds(interval(v))), intervals());
        add("items.rolls", (s, p, v) -> swap(String.valueOf(items(p).getRolls()), () -> items(p).setRolls(integer(v))), List.of("1", "2", "3"));
        add("items.chance", (s, p, v) -> swap(trim(items(p).getChance()) + "%",
                () -> items(p).setChance(PondConfigCodec.percent(v))), List.of("100", "50", "25%"));
        add("items.daily-limit", (s, p, v) -> swap(String.valueOf(items(p).getMaxSuccessfulRollsDaily()),
                () -> items(p).setMaxSuccessfulRollsDaily(integer(v))), limits());
        add("items.when-full", (s, p, v) -> swap(items(p).getOverflowPolicy().name().toLowerCase(Locale.ROOT),
                () -> items(p).setOverflowPolicy(overflow(v))), List.of("skip", "drop"));

        add("commands.enabled", (s, p, v) -> swap(String.valueOf(p.isCommandsEnabled()), () -> p.setCommandsEnabled(bool(v))), bools());
        add("commands.every", (s, p, v) -> swap(human(p.getCommandInterval()), () -> p.setCommandInterval(interval(v))), intervals());
        add("commands.add", (s, p, v) -> {
            String command = v.startsWith("/") ? v.substring(1) : v;
            p.addCommand(command);
            return String.valueOf(p.getCommands().size() - 1);
        }, List.of("give {player} diamond 1"));
        add("commands.remove", (s, p, v) -> {
            int index = integer(v) - 1;
            List<String> commands = p.getCommands();
            if (index < 0 || index >= commands.size()) {
                throw new IllegalArgumentException(lang().raw("command.set.bad-index"));
            }
            String removed = commands.get(index);
            p.removeCommand(removed);
            return removed;
        }, List.of("1"));
        add("commands.clear", (s, p, v) -> {
            String old = String.valueOf(p.getCommands().size());
            p.setCommands(List.of());
            return old;
        }, List.of("confirm"));

        for (String key : Pond.MESSAGE_KEYS.keySet()) {
            add("message." + key, (s, p, v) -> {
                String old = p.getMessageOverride(key);
                p.setMessageOverride(key, isReset(v) ? null : v);
                return old == null ? lang().raw("command.set.default-text") : old;
            }, List.of("reset", "<文字>"));
        }
    }

    private void registerLegacy() {
        String[][] aliases = {
                {"expenabled", "exp.enabled"}, {"expinterval", "exp.every"}, {"expmaxdaily", "exp.daily-limit"},
                {"expapplymending", "exp.mending"}, {"xprate", "exp.multiplier"},
                {"moneyenabled", "money.enabled"}, {"moneyinterval", "money.every"}, {"moneymaxdaily", "money.daily-limit"},
                {"moneyrate", "money.multiplier"},
                {"pointenabled", "points.enabled"}, {"pointinterval", "points.every"}, {"pointmaxdaily", "points.daily-limit"},
                {"pointrate", "points.multiplier"},
                {"itemenabled", "items.enabled"}, {"iteminterval", "items.every"}, {"itemrolls", "items.rolls"},
                {"itemchance", "items.chance"}, {"itemmaxdaily", "items.daily-limit"}, {"itemoverflow", "items.when-full"},
                {"commandinterval", "commands.every"}, {"requiredpermission", "permission"},
                {"tpentrypoint", "teleport-entry"},
                {"entermessage", "message.enter"}, {"leavemessage", "message.leave"},
                {"exprewardmessage", "message.exp-reward"}, {"moneyrewardmessage", "message.money-reward"},
                {"pointrewardmessage", "message.points-reward"}, {"explimitmessage", "message.exp-limit"},
                {"moneylimitmessage", "message.money-limit"}, {"pointlimitmessage", "message.points-limit"},
        };
        for (String[] alias : aliases) legacyAliases.put(alias[0], alias[1]);

        legacyOnly.put("exprewardmode", (s, p, v) -> swap(p.getExpRewardMode(), () -> p.setExpRewardMode(mode(v))));
        legacyOnly.put("exprandommin", (s, p, v) -> swap(String.valueOf(p.getExpRandomMin()), () -> p.setExpRandomMin((long) nonNegative(v))));
        legacyOnly.put("exprandommax", (s, p, v) -> swap(String.valueOf(p.getExpRandomMax()), () -> p.setExpRandomMax((long) nonNegative(v))));
        legacyOnly.put("expfixedamount", (s, p, v) -> swap(String.valueOf(p.getExpFixedAmount()), () -> p.setExpFixedAmount((long) nonNegative(v))));
        legacyOnly.put("expdistributionmode", (s, p, v) -> swap(human(p.getExpInterval()), () -> {
            if ("continuous".equalsIgnoreCase(v)) p.setExpInterval(1);
        }));
        legacyOnly.put("moneyrewardmode", (s, p, v) -> swap(p.getMoneyRewardMode(), () -> p.setMoneyRewardMode(mode(v))));
        legacyOnly.put("moneyrandommin", (s, p, v) -> swap(trim(p.getMoneyRandomMin()), () -> p.setMoneyRandomMin(nonNegative(v))));
        legacyOnly.put("moneyrandommax", (s, p, v) -> swap(trim(p.getMoneyRandomMax()), () -> p.setMoneyRandomMax(nonNegative(v))));
        legacyOnly.put("moneyfixedamount", (s, p, v) -> swap(trim(p.getMoneyFixedAmount()), () -> p.setMoneyFixedAmount(nonNegative(v))));
        legacyOnly.put("pointrewardmode", (s, p, v) -> swap(p.getPointRewardMode(), () -> p.setPointRewardMode(mode(v))));
        legacyOnly.put("pointrandommin", (s, p, v) -> swap(trim(p.getPointRandomMin()), () -> p.setPointRandomMin(nonNegative(v))));
        legacyOnly.put("pointrandommax", (s, p, v) -> swap(trim(p.getPointRandomMax()), () -> p.setPointRandomMax(nonNegative(v))));
        legacyOnly.put("pointfixedamount", (s, p, v) -> swap(trim(p.getPointFixedAmount()), () -> p.setPointFixedAmount(nonNegative(v))));
    }

    private void add(String name, Setter setter, List<String> suggestions) {
        properties.put(name, new Property(setter, suggestions, PRESENCE_PROPERTIES.contains(name)));
    }

    // ==================== 执行 ====================

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 3) {
            usage(sender);
            lang().sendRaw(sender, "command.set.properties", "list", String.join(", ", properties.keySet()));
            return true;
        }
        Pond pond = requirePond(sender, args[1]);
        if (pond == null) return true;

        String name = args[2].toLowerCase(Locale.ROOT);
        String value = args.length >= 4 ? join(args, 3) : "";
        boolean valueOptional = name.equals("region") || name.equals("commands.clear");
        if (value.isEmpty() && !valueOptional) {
            send(sender, "command.set.missing-value", "property", name);
            return true;
        }

        Setter setter;
        String display = name;
        boolean affectsPresence;
        Property property = properties.get(name);
        if (property != null) {
            setter = property.setter();
            affectsPresence = property.affectsPresence();
        } else if (legacyAliases.containsKey(name)) {
            display = legacyAliases.get(name);
            Property target = properties.get(display);
            setter = target.setter();
            affectsPresence = target.affectsPresence();
        } else if (legacyOnly.containsKey(name)) {
            setter = legacyOnly.get(name);
            affectsPresence = false;
        } else {
            send(sender, "command.set.unknown", "property", LanguageManager.escape(name));
            lang().sendRaw(sender, "command.set.properties", "list", String.join(", ", properties.keySet()));
            return true;
        }

        String oldValue;
        try {
            oldValue = setter.apply(sender, pond, value);
        } catch (IllegalArgumentException e) {
            send(sender, "command.set.invalid", "property", display, "reason", LanguageManager.escape(e.getMessage()));
            return true;
        }

        plugin.getPondManager().savePonds(true);
        if (affectsPresence) {
            plugin.getPondManager().refreshIndex();
            plugin.rescanPlayersInPonds();
        }
        plugin.getAuditLogger().logPoolModify(sender, pond.getId(), display, oldValue, value);
        send(sender, "command.set.success", "pool_name", pond.getName(), "property", display,
                "old", LanguageManager.escape(oldValue), "new", LanguageManager.escape(value.isEmpty() ? "✔" : value));
        return true;
    }

    // ==================== 特殊设置项 ====================

    private String setTeleportEntry(CommandSender sender, Pond pond, String value) {
        Location old = pond.getTeleportEntryPoint();
        String oldText = old == null ? lang().raw("common.none")
                : String.format("%.1f %.1f %.1f", old.getX(), old.getY(), old.getZ());
        if (isNone(value)) {
            pond.setTeleportEntryPoint(null);
            return oldText;
        }
        if (value.equalsIgnoreCase("here")) {
            if (!(sender instanceof Player player)) throw new IllegalArgumentException(lang().raw("common.player-only-plain"));
            if (pond.getWorld() == null || !pond.getWorld().equals(player.getWorld())) {
                throw new IllegalArgumentException(lang().raw("command.set.entry-other-world"));
            }
            pond.setTeleportEntryPoint(player.getLocation().clone());
            return oldText;
        }
        String[] parts = value.trim().split("\\s+");
        if (parts.length != 3) throw new IllegalArgumentException(lang().raw("command.set.entry-format"));
        try {
            pond.setTeleportEntryPoint(new Location(pond.getWorld(),
                    Double.parseDouble(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2])));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(lang().raw("command.set.entry-format"));
        }
        return oldText;
    }

    private String setRegion(CommandSender sender, Pond pond, String value) {
        if (!(sender instanceof Player player)) throw new IllegalArgumentException(lang().raw("common.player-only-plain"));
        PondSelection selection = plugin.getSelectionManager().getSelection(player);
        if (selection == null || !selection.isComplete()) {
            throw new IllegalArgumentException(lang().raw("command.set.region-no-selection"));
        }
        String old = pond.getWorldName() + " (" + pond.getMinX() + ", " + pond.getMinY() + ", " + pond.getMinZ()
                + ") → (" + pond.getMaxX() + ", " + pond.getMaxY() + ", " + pond.getMaxZ() + ")";
        pond.setWorld(selection.getFirstPoint().getWorld());
        pond.setRegion(selection.getFirstPoint(), selection.getSecondPoint());
        plugin.getSelectionManager().discardSelection(player);
        return old;
    }

    // ==================== 值解析 ====================

    private static String swap(String old, Runnable change) {
        change.run();
        return old == null ? "" : old;
    }

    private static ItemRewardSettings items(Pond pond) {
        return pond.getItemRewardSettings();
    }

    private boolean bool(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "true", "on", "yes", "开", "开启", "是" -> true;
            case "false", "off", "no", "关", "关闭", "否" -> false;
            default -> throw new IllegalArgumentException(lang().raw("command.set.bad-bool"));
        };
    }

    private long interval(String value) {
        long seconds = DurationParser.parseSeconds(value);
        if (seconds < 1) throw new IllegalArgumentException(lang().raw("command.set.bad-interval"));
        return seconds;
    }

    private NumberRange range(String value, boolean integer) {
        NumberRange range = NumberRange.parse(value);
        return integer ? new NumberRange(Math.floor(range.min()), Math.floor(range.max())) : range;
    }

    private double nonNegative(String value) {
        try {
            double parsed = Double.parseDouble(value);
            if (parsed < 0 || !Double.isFinite(parsed)) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(lang().raw("command.set.bad-number"));
        }
    }

    private int integer(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(lang().raw("command.set.bad-number"));
        }
    }

    private ItemRewardSettings.OverflowPolicy overflow(String value) {
        try {
            return ItemRewardSettings.OverflowPolicy.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(lang().raw("command.set.bad-overflow"));
        }
    }

    private String mode(String value) {
        if (!value.equalsIgnoreCase("random") && !value.equalsIgnoreCase("fixed")) {
            throw new IllegalArgumentException("random / fixed");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private static boolean isNone(String value) {
        return value.equalsIgnoreCase("none") || value.equalsIgnoreCase("null") || value.equals("无");
    }

    private static boolean isReset(String value) {
        return value.equalsIgnoreCase("reset") || value.equalsIgnoreCase("default") || value.equals("默认");
    }

    private String text(String value) {
        return value == null ? lang().raw("common.none") : value;
    }

    private static String human(long seconds) {
        return DurationParser.formatHuman(seconds);
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    private static List<String> bools() {
        return List.of("true", "false");
    }

    private static List<String> intervals() {
        return List.of("5s", "30s", "1m", "5m");
    }

    private static List<String> amounts() {
        return List.of("10", "5-20");
    }

    private static List<String> limits() {
        return List.of("0", "1000", "5000");
    }

    // ==================== 补全 ====================

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) return pondIds(args[1]);
        if (args.length == 3) return filter(new ArrayList<>(properties.keySet()), args[2]);
        if (args.length == 4) {
            Property property = properties.get(args[2].toLowerCase(Locale.ROOT));
            if (property == null) return List.of();
            List<String> suggestions = new ArrayList<>();
            for (String suggestion : property.suggestions()) {
                suggestions.add(suggestion.replace("<池ID>", args[1].toLowerCase(Locale.ROOT)));
            }
            return filter(suggestions, args[3]);
        }
        return List.of();
    }
}
