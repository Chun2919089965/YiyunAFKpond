package com.yiyunafkpond.commands;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class CommandManager implements CommandExecutor {
    private final YiyunAFKpond plugin;
    /** 按注册顺序保存，帮助列表顺序固定。 */
    private final Map<String, SubCommand> subCommands = new LinkedHashMap<>();
    private final Map<String, SubCommand> aliases = new LinkedHashMap<>();

    public CommandManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        registerSubCommands();
        PluginCommand command = plugin.getCommand("yiyunafkpond");
        if (command != null) command.setExecutor(this);
    }

    private void registerSubCommands() {
        registerSubCommand(new HelpCommand(plugin, this));
        registerSubCommand(new MeCommand(plugin));
        registerSubCommand(new WandCommand(plugin));
        registerSubCommand(new SelectionCommand(plugin));
        registerSubCommand(new CreateCommand(plugin));
        registerSubCommand(new ListCommand(plugin));
        registerSubCommand(new InfoCommand(plugin));
        registerSubCommand(new SetCommand(plugin));
        registerSubCommand(new ToggleCommand(plugin));
        registerSubCommand(new TpCommand(plugin));
        registerSubCommand(new ShowCommand(plugin));
        registerSubCommand(new RemoveCommand(plugin));
        registerSubCommand(new ItemCommand(plugin));
        registerSubCommand(new StatsCommand(plugin));
        registerSubCommand(new PlayerSubCommand(plugin));
        registerSubCommand(new ResetCommand(plugin));
        registerSubCommand(new ReloadCommand(plugin));
        registerSubCommand(new DebugCommand(plugin));
        registerSubCommand(new PerformanceCommand(plugin));
    }

    public void registerSubCommand(SubCommand subCommand) {
        subCommands.put(subCommand.getName().toLowerCase(Locale.ROOT), subCommand);
        for (String alias : subCommand.getAliases()) {
            aliases.put(alias.toLowerCase(Locale.ROOT), subCommand);
        }
    }

    public Map<String, SubCommand> getSubCommands() {
        return subCommands;
    }

    public Collection<SubCommand> getOrderedSubCommands() {
        return subCommands.values();
    }

    public SubCommand getSubCommand(String name) {
        if (name == null) return null;
        String key = name.toLowerCase(Locale.ROOT);
        SubCommand command = subCommands.get(key);
        return command != null ? command : aliases.get(key);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length == 0) {
            // 不带参数：管理员和控制台看帮助，玩家看自己的挂机情况；之后和普通子命令走同样的检查
            SubCommand home = sender.hasPermission("yiyunafkpond.admin") || !(sender instanceof Player)
                    ? subCommands.get("help") : subCommands.get("me");
            args = new String[]{home.getName()};
        }

        SubCommand subCommand = getSubCommand(args[0]);
        if (subCommand == null) {
            lang.send(sender, "common.unknown-command", "command", LanguageManager.escape(args[0]));
            return true;
        }
        if (!plugin.isFullyInitialized() && !"help".equals(subCommand.getName())) {
            lang.send(sender, "common.not-ready");
            return true;
        }
        if (!sender.hasPermission(subCommand.getPermission())) {
            lang.send(sender, "common.no-permission");
            return true;
        }
        if (subCommand.isPlayerOnly() && !(sender instanceof Player)) {
            lang.send(sender, "common.player-only");
            return true;
        }
        try {
            return subCommand.execute(sender, args);
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "执行命令 /yafk " + String.join(" ", args) + " 时出错", e);
            lang.send(sender, "common.internal-error");
            return true;
        }
    }

    /** Tab 补全：第一个参数补全有权限的子命令，后续交给子命令自己。 */
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> result = new ArrayList<>();
            for (SubCommand sub : subCommands.values()) {
                if (sub.isHidden() || !sender.hasPermission(sub.getPermission())) continue;
                if (sub.getName().startsWith(prefix)) result.add(sub.getName());
            }
            return result;
        }
        SubCommand sub = getSubCommand(args[0]);
        if (sub == null || !sender.hasPermission(sub.getPermission())) return List.of();
        return sub.tabComplete(sender, args);
    }
}
