package com.yiyunafkpond.util;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文本解析工具。所有提示文字统一走 MiniMessage，同时兼容传统写法：
 * <ul>
 *     <li>{@code &a}、{@code &l} 等传统颜色码</li>
 *     <li>{@code &#87CEEB} 十六进制颜色</li>
 *     <li>{@code <gradient:#87CEEB:#B0E0E6>} 等 MiniMessage 标签</li>
 *     <li>{@code <primary>} 等 messages.yml 中定义的颜色变量</li>
 * </ul>
 */
public final class ColorUtil {
    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY_AMPERSAND = LegacyComponentSerializer.legacyAmpersand();
    private static final LegacyComponentSerializer LEGACY_SECTION = LegacyComponentSerializer.legacySection();

    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final Pattern LEGACY_PATTERN = Pattern.compile("[&§]([0-9a-fA-Fk-oK-OrR])");
    private static final String COLOR_CHARS = "0123456789abcdefklmnor";

    private static volatile TagResolver palette = TagResolver.empty();

    private ColorUtil() {
    }

    /** 由 LanguageManager 在加载 messages.yml 后设置颜色变量。 */
    public static void setPalette(TagResolver resolver) {
        palette = resolver == null ? TagResolver.empty() : resolver;
    }

    public static Component parseToComponent(String message) {
        if (message == null || message.isEmpty()) return Component.empty();
        try {
            return MINI_MESSAGE.deserialize(toMiniMessage(message), palette);
        } catch (Exception e) {
            try {
                return LEGACY_AMPERSAND.deserialize(translateColorCodes(message));
            } catch (Exception ignored) {
                return Component.text(message);
            }
        }
    }

    /** 转为带 § 颜色码的字符串（仅用于需要 String 的旧接口）。 */
    public static String parseToString(String message) {
        if (message == null || message.isEmpty()) return message;
        return LEGACY_SECTION.serialize(parseToComponent(message));
    }

    /** 纯文本（去掉所有格式）。 */
    public static String stripToPlain(String message) {
        if (message == null || message.isEmpty()) return "";
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(parseToComponent(message));
    }

    /**
     * 传统颜色码 → MiniMessage 标签。
     * 传统颜色码会清除之前的粗体等格式，这里用 {@code <reset>} 保持同样的效果。
     */
    static String toMiniMessage(String message) {
        String result = message;
        if (result.indexOf('&') >= 0) {
            Matcher hex = HEX_PATTERN.matcher(result);
            StringBuilder sb = new StringBuilder();
            while (hex.find()) {
                hex.appendReplacement(sb, Matcher.quoteReplacement("<reset><color:#" + hex.group(1) + ">"));
            }
            hex.appendTail(sb);
            result = sb.toString();
        }
        if (result.indexOf('&') >= 0 || result.indexOf('§') >= 0) {
            Matcher legacy = LEGACY_PATTERN.matcher(result);
            StringBuilder sb = new StringBuilder();
            while (legacy.find()) {
                legacy.appendReplacement(sb, Matcher.quoteReplacement(legacyTag(legacy.group(1).charAt(0))));
            }
            legacy.appendTail(sb);
            result = sb.toString();
        }
        return result;
    }

    private static String legacyTag(char code) {
        return switch (Character.toLowerCase(code)) {
            case '0' -> "<reset><black>";
            case '1' -> "<reset><dark_blue>";
            case '2' -> "<reset><dark_green>";
            case '3' -> "<reset><dark_aqua>";
            case '4' -> "<reset><dark_red>";
            case '5' -> "<reset><dark_purple>";
            case '6' -> "<reset><gold>";
            case '7' -> "<reset><gray>";
            case '8' -> "<reset><dark_gray>";
            case '9' -> "<reset><blue>";
            case 'a' -> "<reset><green>";
            case 'b' -> "<reset><aqua>";
            case 'c' -> "<reset><red>";
            case 'd' -> "<reset><light_purple>";
            case 'e' -> "<reset><yellow>";
            case 'f' -> "<reset><white>";
            case 'k' -> "<obfuscated>";
            case 'l' -> "<bold>";
            case 'm' -> "<strikethrough>";
            case 'n' -> "<underlined>";
            case 'o' -> "<italic>";
            default -> "<reset>";
        };
    }

    /** 旧接口：把 & 颜色码转换为 § 颜色码。 */
    public static String translateColorCodes(String message) {
        if (message == null || message.isEmpty()) return message;
        return translateAmpersandToSection(translateHexColors(message));
    }

    private static String translateAmpersandToSection(String message) {
        char[] chars = message.toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == '&' && COLOR_CHARS.indexOf(Character.toLowerCase(chars[i + 1])) > -1) {
                chars[i] = '§';
                chars[i + 1] = Character.toLowerCase(chars[i + 1]);
            }
        }
        return new String(chars);
    }

    public static String translateHexColors(String message) {
        if (message == null || message.isEmpty()) return message;
        Matcher matcher = HEX_PATTERN.matcher(message);
        StringBuilder sb = new StringBuilder(message.length() + 32);
        while (matcher.find()) {
            StringBuilder replacement = new StringBuilder("§x");
            for (char c : matcher.group(1).toCharArray()) {
                replacement.append('§').append(c);
            }
            matcher.appendReplacement(sb, replacement.toString());
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    public static void sendMessage(CommandSender sender, String message) {
        if (sender == null || message == null || message.isEmpty()) return;
        sender.sendMessage(parseToComponent(message));
    }

    public static void sendActionBar(Player player, String message) {
        if (player == null || message == null || message.isEmpty()) return;
        player.sendActionBar(parseToComponent(message));
    }

    public static Component buildBossBarTitle(String message) {
        return parseToComponent(message);
    }

    public static BossBar.Color getBossBarColorByProgress(double progress) {
        if (progress >= 0.8) return BossBar.Color.RED;
        if (progress >= 0.5) return BossBar.Color.YELLOW;
        if (progress >= 0.25) return BossBar.Color.GREEN;
        return BossBar.Color.BLUE;
    }

    public static String replacePlaceholders(String message, String... pairs) {
        if (message == null || message.isEmpty()) return message;
        String result = message;
        for (int i = 0; i < pairs.length - 1; i += 2) {
            result = result.replace(pairs[i], pairs[i + 1] != null ? pairs[i + 1] : "");
        }
        return result;
    }

    public static String replacePlaceholders(String message, Map<String, String> placeholders) {
        if (message == null || message.isEmpty()) return message;
        String result = message;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            result = result.replace(entry.getKey(), entry.getValue() != null ? entry.getValue() : "");
        }
        return result;
    }
}
