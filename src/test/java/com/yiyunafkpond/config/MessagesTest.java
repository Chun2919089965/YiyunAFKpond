package com.yiyunafkpond.config;

import com.yiyunafkpond.util.ColorUtil;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 逐条解析 messages.yml，确保没有写错的 MiniMessage 标签（写错的标签会原样显示给玩家）。 */
class MessagesTest {
    private static final Pattern LEFTOVER_TAG = Pattern.compile("</?[a-z_#!][a-z0-9_:#'./\\-]*>");

    @Test
    void everyMessageParsesCleanly() {
        YamlConfiguration messages = TestResources.bundled("messages.yml");
        TagResolver.Builder palette = TagResolver.builder();
        ConfigurationSection colors = messages.getConfigurationSection("palette");
        for (String name : colors.getKeys(false)) {
            palette.tag(name, Tag.styling(TextColor.fromCSSHexString(colors.getString(name))));
        }
        ColorUtil.setPalette(palette.build());

        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (String key : messages.getKeys(true)) {
            if (key.startsWith("palette")) continue;
            List<String> values = messages.isList(key) ? messages.getStringList(key)
                    : messages.isString(key) ? List.of(messages.getString(key)) : List.of();
            for (String value : values) {
                String plain = PlainTextComponentSerializer.plainText().serialize(ColorUtil.parseToComponent(value));
                checked++;
                if (LEFTOVER_TAG.matcher(plain).find()) problems.add(key + " → " + plain);
            }
        }
        assertTrue(checked > 150, "messages.yml 内容过少: " + checked);
        assertTrue(problems.isEmpty(), () -> String.join("\n", problems));
    }

    @Test
    void legacyColorCodesStillWork() {
        String plain = PlainTextComponentSerializer.plainText()
                .serialize(ColorUtil.parseToComponent("&#87CEEB欢迎来到 &a&l挂机池"));
        assertEquals("欢迎来到 挂机池", plain);
    }

    @Test
    void formatReplacesPlaceholders() {
        assertEquals("a 1 b x", LanguageManager.format("a {n} b {s}", "n", 1, "s", "x"));
        assertEquals("keep {other}", LanguageManager.format("keep {other}", "n", 1));
    }
}
