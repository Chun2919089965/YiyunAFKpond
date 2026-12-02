package com.yiyunafkpond.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YamlSyncTest {

    @Test
    void keepsCommentsOnUnchangedKeysAndRemovesStaleOnes() {
        YamlConfiguration yaml = TestResources.yaml("""
                pond:
                  # 服主写的注释
                  name: "旧名字"
                  enabled: true
                  stale: 1
                """);
        Map<String, Object> desired = YamlSync.section();
        desired.put("name", "旧名字");
        desired.put("enabled", false);
        Map<String, Object> region = YamlSync.section();
        region.put("min", List.of(0, 1, 2));
        desired.put("region", region);

        YamlSync.sync(yaml.getConfigurationSection("pond"), desired);

        assertTrue(yaml.getComments("pond.name").stream().anyMatch(c -> c.contains("服主写的注释")));
        assertFalse(yaml.getBoolean("pond.enabled"));
        assertFalse(yaml.contains("pond.stale"));
        assertEquals(List.of(0, 1, 2), yaml.getIntegerList("pond.region.min"));
        assertTrue(yaml.saveToString().contains("# 服主写的注释"));
    }
}
