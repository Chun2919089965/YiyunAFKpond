package com.yiyunafkpond.commands;

import org.bukkit.command.CommandSender;

import java.util.List;

public interface SubCommand {
    String getName();

    String getDescription();

    String getUsage();

    String getPermission();

    boolean execute(CommandSender sender, String[] args);

    boolean isPlayerOnly();

    /** 帮助分组：player / pond / reward / data / system */
    default String getGroup() {
        return "pond";
    }

    default List<String> getAliases() {
        return List.of();
    }

    /** 不在帮助中显示（兼容旧写法的别名命令）。 */
    default boolean isHidden() {
        return false;
    }

    /** args[0] 为子命令名本身。 */
    default List<String> tabComplete(CommandSender sender, String[] args) {
        return List.of();
    }
}
