package com.yiyunafkpond.config;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.pond.Pond;
import com.yiyunafkpond.util.ColorUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * messages.yml：所有提示文字、颜色变量和消息前缀。
 * <p>
 * 文字里可以用 {@code {name}} 形式的占位符，由调用方按"键, 值, 键, 值"传入。
 */
public class LanguageManager {
    private static final String FILE_NAME = "messages.yml";

    private final YiyunAFKpond plugin;
    private final File file;
    private volatile YamlConfiguration messages = new YamlConfiguration();
    private volatile Component prefix = Component.empty();

    public LanguageManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), FILE_NAME);
        reload(true);
    }

    public void reload() {
        reload(true);
    }

    public void reload(boolean allowWrite) {
        ConfigManager configManager = plugin.getConfigManager();
        if (!file.exists()) {
            configManager.copyDefault(FILE_NAME, file);
        }

        YamlConfiguration loaded = new YamlConfiguration();
        try {
            loaded.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("messages.yml 格式错误，本次沿用"
                    + (messages.getKeys(false).isEmpty() ? "默认文字" : "上一次成功加载的文字") + "，请修正后保存：");
            plugin.getLogger().severe(ConfigManager.describeYamlError(e));
            if (messages.getKeys(false).isEmpty()) {
                YamlConfiguration bundled = configManager.loadBundled(FILE_NAME);
                apply(bundled, bundled);
            }
            return;
        }

        YamlConfiguration defaults = configManager.loadBundled(FILE_NAME);
        Map<String, String> overrides = configManager.drainPendingMessageOverrides();
        if (ConfigMigrator.versionOf(loaded) < ConfigMigrator.CONFIG_VERSION) {
            YamlConfiguration migrated = configManager.loadBundled(FILE_NAME);
            ConfigMigrator.migrateMessages(loaded, migrated);
            overrides.forEach(migrated::set);
            if (allowWrite) {
                configManager.backupAndSave(file, migrated, "v1");
                plugin.getLogger().info("已将 messages.yml 升级到新版格式，旧文件备份为 messages.yml.v1.bak");
            }
            loaded = migrated;
        } else {
            boolean changed = false;
            for (Map.Entry<String, String> override : overrides.entrySet()) {
                loaded.set(override.getKey(), override.getValue());
                changed = true;
            }
            boolean autoComplete = configManager.getSettings() == null || configManager.getSettings().autoComplete;
            if (autoComplete && ConfigMigrator.complete(loaded, defaults, Set.of())) {
                changed = true;
            }
            if (ConfigMigrator.refreshUnchangedDefaults(loaded, defaults, ConfigMigrator.REVISED_MESSAGE_DEFAULTS)) {
                changed = true;
            }
            if (changed && allowWrite) {
                configManager.saveQuietly(file, loaded);
                plugin.getLogger().info("已更新 messages.yml：补全缺失的文字，未改动过的默认文字已换成新版");
            }
        }
        apply(loaded, defaults);
    }

    private void apply(YamlConfiguration loaded, YamlConfiguration defaults) {
        loaded.setDefaults(defaults);
        this.messages = loaded;

        TagResolver.Builder palette = TagResolver.builder();
        ConfigurationSection paletteSection = loaded.getConfigurationSection("palette");
        Set<String> names = new java.util.LinkedHashSet<>();
        if (defaults.getConfigurationSection("palette") != null) {
            names.addAll(defaults.getConfigurationSection("palette").getKeys(false));
        }
        if (paletteSection != null) names.addAll(paletteSection.getKeys(false));
        for (String name : names) {
            String hex = loaded.getString("palette." + name);
            TextColor color = hex == null ? null : TextColor.fromCSSHexString(hex.trim());
            if (color == null) {
                plugin.getLogger().warning("messages.yml → palette." + name + " = " + hex
                        + "：不是有效的颜色（格式如 #87CEEB），已忽略");
                continue;
            }
            palette.tag(name.toLowerCase(java.util.Locale.ROOT), Tag.styling(color));
        }
        ColorUtil.setPalette(palette.build());

        String rawPrefix = loaded.getString("prefix", "");
        this.prefix = rawPrefix == null || rawPrefix.isEmpty() ? Component.empty() : ColorUtil.parseToComponent(rawPrefix);

        Pond.setDefaultMessageProvider(this::raw);
    }

    public boolean isModifiedOnDisk() {
        YamlConfiguration onDisk = new YamlConfiguration();
        try {
            onDisk.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("messages.yml 格式错误，暂不应用修改：");
            plugin.getLogger().severe(ConfigManager.describeYamlError(e));
            return false;
        }
        return !onDisk.saveToString().equals(messages.saveToString());
    }

    // ==================== 读取 ====================

    /** 原始模板文字；不存在时返回键名，方便发现漏配的文字。 */
    public String raw(String key) {
        String value = messages.getString(key);
        return value == null ? key : value;
    }

    public List<String> rawList(String key) {
        if (messages.isList(key)) return messages.getStringList(key);
        String value = messages.getString(key);
        return value == null ? List.of(key) : List.of(value);
    }

    public boolean has(String key) {
        return messages.contains(key);
    }

    // ==================== 渲染 ====================

    public static String format(String template, Object... placeholders) {
        if (template == null) return "";
        String result = template;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            Object value = placeholders[i + 1];
            result = result.replace("{" + placeholders[i] + "}", value == null ? "" : String.valueOf(value));
        }
        return result;
    }

    /** 转义玩家名、物品名等不受信任文字中的 MiniMessage 标签。 */
    public static String escape(String text) {
        return text == null ? "" : MiniMessage.miniMessage().escapeTags(text);
    }

    public Component render(String template, Object... placeholders) {
        return ColorUtil.parseToComponent(format(template, placeholders));
    }

    public Component component(String key, Object... placeholders) {
        return render(raw(key), placeholders);
    }

    public List<Component> components(String key, Object... placeholders) {
        List<Component> lines = new ArrayList<>();
        for (String line : rawList(key)) {
            lines.add(render(line, placeholders));
        }
        return lines;
    }

    public Component getPrefix() {
        return prefix;
    }

    public Component withPrefix(Component message) {
        return prefix.append(message);
    }

    // ==================== 发送 ====================

    /** 带前缀发送一条提示。文字为空时不发送。 */
    public void send(CommandSender to, String key, Object... placeholders) {
        sendTemplate(to, raw(key), true, placeholders);
    }

    /** 不带前缀发送（面板、列表等多行内容）。 */
    public void sendRaw(CommandSender to, String key, Object... placeholders) {
        sendTemplate(to, raw(key), false, placeholders);
    }

    /** 发送多行文字（messages.yml 中的列表）。 */
    public void sendLines(CommandSender to, String key, Object... placeholders) {
        for (String line : rawList(key)) {
            sendTemplate(to, line, false, placeholders);
        }
    }

    public void sendTemplate(CommandSender to, String template, boolean withPrefix, Object... placeholders) {
        if (to == null || template == null || template.isEmpty()) return;
        Component body = render(template, placeholders);
        to.sendMessage(withPrefix ? withPrefix(body) : body);
    }

    // ==================== 旧接口兼容 ====================

    /** @deprecated 请使用 {@link #component(String, Object...)}；保留给 1.0.x 时期的调用方。 */
    @Deprecated
    public String getMessage(String path) {
        return ColorUtil.parseToString(raw(path));
    }

    /** @deprecated 请使用 {@link #component(String, Object...)}。 */
    @Deprecated
    public String getMessage(String path, Map<String, String> placeholders) {
        String template = raw(path);
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            template = template.replace("%" + entry.getKey() + "%", entry.getValue())
                    .replace("{" + entry.getKey() + "}", entry.getValue());
        }
        return ColorUtil.parseToString(template);
    }
}
