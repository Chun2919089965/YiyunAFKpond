package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.pond.Pond;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/** 子命令公共逻辑：文字、池查找、补全。 */
public abstract class BaseCommand implements SubCommand {
    protected final YiyunAFKpond plugin;
    private final String name;
    private final String permission;
    private final String group;
    private final boolean playerOnly;

    protected BaseCommand(YiyunAFKpond plugin, String name, String permission, String group, boolean playerOnly) {
        this.plugin = plugin;
        this.name = name;
        this.permission = permission;
        this.group = group;
        this.playerOnly = playerOnly;
    }

    @Override public String getName() { return name; }
    @Override public String getPermission() { return permission; }
    @Override public String getGroup() { return group; }
    @Override public boolean isPlayerOnly() { return playerOnly; }
    @Override public String getDescription() { return lang().raw("command.desc." + name); }
    @Override public String getUsage() { return lang().raw("command.usage." + name); }

    protected LanguageManager lang() {
        return plugin.getLanguageManager();
    }

    protected void send(CommandSender sender, String key, Object... placeholders) {
        lang().send(sender, key, placeholders);
    }

    protected void usage(CommandSender sender) {
        send(sender, "common.usage", "usage", "/yafk " + getUsage());
    }

    /** 找不到时自动提示。 */
    protected Pond requirePond(CommandSender sender, String rawId) {
        Pond pond = findPond(rawId);
        if (pond == null) {
            send(sender, "common.pond-not-found", "id", LanguageManager.escape(rawId));
        }
        return pond;
    }

    /** 先按原样查找（兼容手写配置里的大写 ID），找不到再试小写。 */
    protected Pond findPond(String rawId) {
        if (rawId == null) return null;
        Pond pond = plugin.getPondManager().getPond(rawId);
        return pond != null ? pond : plugin.getPondManager().getPond(rawId.toLowerCase(Locale.ROOT));
    }

    protected List<String> pondIds(String prefix) {
        return filter(plugin.getPondManager().getPondIds(), prefix);
    }

    protected List<String> onlinePlayers(String prefix) {
        List<String> names = new ArrayList<>();
        for (Player player : plugin.getServer().getOnlinePlayers()) names.add(player.getName());
        return filter(names, prefix);
    }

    protected static List<String> filter(Collection<String> values, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (value.toLowerCase(Locale.ROOT).startsWith(lower)) result.add(value);
        }
        return result;
    }

    /** 把 args[from..] 拼成一句话。 */
    protected static String join(String[] args, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < args.length; i++) {
            if (i > from) sb.append(' ');
            sb.append(args[i]);
        }
        return sb.toString();
    }
}
