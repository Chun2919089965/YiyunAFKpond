package com.yiyunafkpond.config;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

final class TestResources {
    private TestResources() {
    }

    static YamlConfiguration bundled(String name) {
        try (var in = TestResources.class.getResourceAsStream("/" + name)) {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return yaml;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static YamlConfiguration yaml(String text) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(text);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return yaml;
    }
}
