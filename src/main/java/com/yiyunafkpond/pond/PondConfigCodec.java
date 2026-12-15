package com.yiyunafkpond.pond;

import com.yiyunafkpond.config.YamlSync;
import com.yiyunafkpond.reward.item.ItemRewardEntry;
import com.yiyunafkpond.reward.item.ItemRewardSettings;
import com.yiyunafkpond.util.ColorUtil;
import com.yiyunafkpond.util.DurationParser;
import com.yiyunafkpond.util.NumberRange;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * ponds.yml 的读写。
 * <ul>
 *     <li>v2（1.1.0 起）：按功能分层，数量写 "5-20"，时长写 "30s"，只写和默认值不同的项</li>
 *     <li>v1（1.0.x）：平铺的驼峰键，加载后由 PondManager 以 v2 格式写回</li>
 * </ul>
 */
public final class PondConfigCodec {
    private static final LegacyComponentSerializer LEGACY_AMPERSAND =
            LegacyComponentSerializer.builder().character('&').hexColors().build();

    private PondConfigCodec() {
    }

    // =====================================================================
    // v2 读取
    // =====================================================================

    public static Pond readV2(String id, ConfigurationSection s, World world, String worldName,
                              Consumer<String> warn) {
        String base = "ponds." + id + ".";
        int[] min = readVector(s, "region.min", base, warn);
        int[] max = readVector(s, "region.max", base, warn);
        if (min == null || max == null) {
            warn.accept(base + "region：缺少 min / max 坐标，已跳过该池");
            return null;
        }

        Location minPoint = new Location(world, min[0], min[1], min[2]);
        Location maxPoint = new Location(world, max[0], max[1], max[2]);
        Pond pond = new Pond(id, s.getString("name", id), world, null, null);
        pond.setWorldName(worldName);
        pond.setRegion(minPoint, maxPoint);
        pond.setEnabled(s.getBoolean("enabled", true));
        pond.setRequiredPermission(permissionValue(s.getString("permission")));

        if (s.contains("teleport-entry")) {
            Location entry = readLocation(s, "teleport-entry", world, base, warn);
            pond.setTeleportEntryPoint(entry);
        }

        ConfigurationSection rewards = s.getConfigurationSection("rewards");
        readExp(pond, rewards == null ? null : rewards.getConfigurationSection("exp"), base + "rewards.exp.", warn);
        readMoney(pond, rewards == null ? null : rewards.getConfigurationSection("money"), base + "rewards.money.", warn);
        readPoints(pond, rewards == null ? null : rewards.getConfigurationSection("points"), base + "rewards.points.", warn);
        readItems(pond, rewards == null ? null : rewards.getConfigurationSection("items"), base + "rewards.items.", warn);
        readCommands(pond, rewards == null ? null : rewards.getConfigurationSection("commands"), base + "rewards.commands.", warn);

        ConfigurationSection messages = s.getConfigurationSection("messages");
        if (messages != null) {
            for (String key : messages.getKeys(false)) {
                if (!Pond.MESSAGE_KEYS.containsKey(key)) {
                    warn.accept(base + "messages." + key + "：未知的消息项，可用: "
                            + String.join(", ", Pond.MESSAGE_KEYS.keySet()));
                    continue;
                }
                pond.setMessageOverride(key, messages.getString(key));
            }
        }

        // 供第三方插件通过 Pond#getCustomRewards 读取的自定义数值，插件本身不使用
        ConfigurationSection custom = s.getConfigurationSection("custom-rewards");
        if (custom != null) {
            for (String key : custom.getKeys(false)) {
                pond.addCustomReward(key, custom.getDouble(key));
            }
        }
        return pond;
    }

    private static void readExp(Pond pond, ConfigurationSection s, String path, Consumer<String> warn) {
        if (s == null) {
            pond.setExpEnabled(false);
            return;
        }
        pond.setExpEnabled(s.getBoolean("enabled", true));
        pond.setExpInterval(interval(s, "every", 5, path, warn));
        NumberRange range = range(s, "amount", NumberRange.parse("5-20"), path, warn);
        pond.setExpRange(new NumberRange(Math.floor(range.min()), Math.floor(range.max())));
        pond.setXpRate(nonNegative(s, "multiplier", 1.0, path, warn));
        pond.setExpMaxDaily((long) nonNegative(s, "daily-limit", 0, path, warn));
        pond.setExpApplyMending(s.getBoolean("mending", true));
    }

    private static void readMoney(Pond pond, ConfigurationSection s, String path, Consumer<String> warn) {
        if (s == null) {
            pond.setMoneyEnabled(false);
            return;
        }
        pond.setMoneyEnabled(s.getBoolean("enabled", true));
        pond.setMoneyInterval(interval(s, "every", 30, path, warn));
        pond.setMoneyRange(range(s, "amount", NumberRange.parse("5-15"), path, warn));
        pond.setMoneyRate(nonNegative(s, "multiplier", 1.0, path, warn));
        pond.setMoneyMaxDaily(nonNegative(s, "daily-limit", 0, path, warn));
    }

    private static void readPoints(Pond pond, ConfigurationSection s, String path, Consumer<String> warn) {
        if (s == null) {
            pond.setPointEnabled(false);
            return;
        }
        pond.setPointEnabled(s.getBoolean("enabled", true));
        pond.setPointInterval(interval(s, "every", 60, path, warn));
        pond.setPointRange(range(s, "amount", NumberRange.parse("1-5"), path, warn));
        pond.setPointRate(nonNegative(s, "multiplier", 1.0, path, warn));
        pond.setPointMaxDaily(nonNegative(s, "daily-limit", 0, path, warn));
    }

    private static void readItems(Pond pond, ConfigurationSection s, String path, Consumer<String> warn) {
        ItemRewardSettings settings = pond.getItemRewardSettings();
        if (s == null) {
            settings.setEnabled(false);
            return;
        }
        settings.setEnabled(s.getBoolean("enabled", true));
        guard(path + "every", warn, () -> settings.setIntervalSeconds(interval(s, "every", 60, path, warn)));
        guard(path + "rolls", warn, () -> settings.setRolls(s.getInt("rolls", 1)));
        guard(path + "chance", warn, () -> settings.setChance(percent(s.get("chance", 100.0))));
        guard(path + "daily-limit", warn, () -> settings.setMaxSuccessfulRollsDaily(s.getInt("daily-limit", 0)));
        String overflow = s.getString("when-full", "skip");
        ItemRewardSettings.OverflowPolicy policy = parseOverflow(overflow);
        if (policy == null) {
            warn.accept(path + "when-full = " + overflow + "：只能是 skip 或 drop，已使用 skip");
            policy = ItemRewardSettings.OverflowPolicy.SKIP;
        }
        settings.setOverflowPolicy(policy);

        ConfigurationSection list = s.getConfigurationSection("list");
        if (list == null) return;
        for (String entryId : list.getKeys(false)) {
            ConfigurationSection entry = list.getConfigurationSection(entryId);
            if (entry == null) continue;
            try {
                settings.putEntry(readItemEntry(entryId, entry, warn, path + "list." + entryId + "."));
            } catch (IllegalArgumentException e) {
                warn.accept(path + "list." + entryId + "：" + e.getMessage() + "，已跳过这条奖励");
            }
        }
    }

    private static ItemRewardEntry readItemEntry(String id, ConfigurationSection s, Consumer<String> warn,
                                                 String path) {
        ItemRewardEntry.SourceType type;
        ItemStack template;
        if (s.contains("item")) {
            type = ItemRewardEntry.SourceType.CAPTURED;
            template = s.getItemStack("item");
            if (template == null || template.getType().isAir()) {
                throw new IllegalArgumentException("item 不是有效的物品");
            }
        } else {
            type = ItemRewardEntry.SourceType.MINECRAFT;
            String materialName = s.getString("material");
            Material material = materialName == null ? null : Material.matchMaterial(materialName);
            if (material == null || material.isAir() || !material.isItem()) {
                throw new IllegalArgumentException("material 不是有效的物品: " + materialName);
            }
            template = new ItemStack(material);
            applySimpleMeta(template, s, warn, path);
        }
        NumberRange amount = NumberRange.parse(s.get("amount", 1));
        return new ItemRewardEntry(id, type, s.getBoolean("enabled", true),
                s.getDouble("weight", 1.0), (int) amount.min(), (int) amount.max(), template);
    }

    private static void readCommands(Pond pond, ConfigurationSection s, String path, Consumer<String> warn) {
        if (s == null) {
            pond.setCommands(List.of());
            return;
        }
        pond.setCommandsEnabled(s.getBoolean("enabled", true));
        pond.setCommands(s.getStringList("run"));
        pond.setCommandInterval(interval(s, "every", 120, path, warn));
    }

    // =====================================================================
    // v2 写出（只写需要的项）
    // =====================================================================

    public static Map<String, Object> write(Pond pond) {
        Map<String, Object> root = YamlSync.section();
        root.put("name", pond.getName());
        root.put("enabled", pond.isEnabled());

        Map<String, Object> region = YamlSync.section();
        region.put("world", pond.getWorldName());
        region.put("min", pond.getMinX() + ", " + pond.getMinY() + ", " + pond.getMinZ());
        region.put("max", pond.getMaxX() + ", " + pond.getMaxY() + ", " + pond.getMaxZ());
        root.put("region", region);

        if (pond.getRequiredPermission() != null) {
            root.put("permission", pond.getRequiredPermission());
        }
        Location entry = pond.getTeleportEntryPoint();
        if (entry != null) {
            root.put("teleport-entry", locationToText(entry));
        }

        Map<String, Object> rewards = YamlSync.section();
        Map<String, Object> exp = writeExp(pond);
        if (exp != null) rewards.put("exp", exp);
        Map<String, Object> money = writeMoney(pond);
        if (money != null) rewards.put("money", money);
        Map<String, Object> points = writePoints(pond);
        if (points != null) rewards.put("points", points);
        Map<String, Object> items = writeItems(pond.getItemRewardSettings());
        if (items != null) rewards.put("items", items);
        Map<String, Object> commands = writeCommands(pond);
        if (commands != null) rewards.put("commands", commands);
        if (!rewards.isEmpty()) root.put("rewards", rewards);

        Map<String, String> overrides = pond.getMessageOverrides();
        if (!overrides.isEmpty()) {
            Map<String, Object> messages = YamlSync.section();
            for (String key : Pond.MESSAGE_KEYS.keySet()) {
                String value = overrides.get(key);
                if (value != null) messages.put(key, value);
            }
            root.put("messages", messages);
        }

        Map<String, Double> customRewards = pond.getCustomRewards();
        if (customRewards != null && !customRewards.isEmpty()) {
            Map<String, Object> custom = YamlSync.section();
            new TreeMap<>(customRewards).forEach((key, value) -> custom.put(key, wholeNumber(value)));
            root.put("custom-rewards", custom);
        }
        return root;
    }

    private static Map<String, Object> writeExp(Pond pond) {
        NumberRange range = pond.getExpRange();
        boolean defaults = range.equals(NumberRange.parse("5-20")) && pond.getExpInterval() == 5
                && pond.getXpRate() == 1.0 && pond.getExpMaxDaily() == 0 && pond.isExpApplyMending();
        if (!pond.isExpEnabled() && defaults) return null;
        Map<String, Object> s = YamlSync.section();
        if (!pond.isExpEnabled()) s.put("enabled", false);
        s.put("every", DurationParser.formatConfig(pond.getExpInterval()));
        s.put("amount", range.toConfigValue(true));
        if (pond.getXpRate() != 1.0) s.put("multiplier", pond.getXpRate());
        s.put("daily-limit", pond.getExpMaxDaily());
        if (!pond.isExpApplyMending()) s.put("mending", false);
        return s;
    }

    private static Map<String, Object> writeMoney(Pond pond) {
        NumberRange range = pond.getMoneyRange();
        boolean defaults = range.equals(NumberRange.parse("5-15")) && pond.getMoneyInterval() == 30
                && pond.getMoneyRate() == 1.0 && pond.getMoneyMaxDaily() == 0;
        if (!pond.isMoneyEnabled() && defaults) return null;
        Map<String, Object> s = YamlSync.section();
        if (!pond.isMoneyEnabled()) s.put("enabled", false);
        s.put("every", DurationParser.formatConfig(pond.getMoneyInterval()));
        s.put("amount", range.toConfigValue(false));
        if (pond.getMoneyRate() != 1.0) s.put("multiplier", pond.getMoneyRate());
        s.put("daily-limit", wholeNumber(pond.getMoneyMaxDaily()));
        return s;
    }

    private static Map<String, Object> writePoints(Pond pond) {
        NumberRange range = pond.getPointRange();
        boolean defaults = range.equals(NumberRange.parse("1-5")) && pond.getPointInterval() == 60
                && pond.getPointRate() == 1.0 && pond.getPointMaxDaily() == 0;
        if (!pond.isPointEnabled() && defaults) return null;
        Map<String, Object> s = YamlSync.section();
        if (!pond.isPointEnabled()) s.put("enabled", false);
        s.put("every", DurationParser.formatConfig(pond.getPointInterval()));
        s.put("amount", range.toConfigValue(true));
        if (pond.getPointRate() != 1.0) s.put("multiplier", pond.getPointRate());
        s.put("daily-limit", (long) pond.getPointMaxDaily());
        return s;
    }

    private static Map<String, Object> writeItems(ItemRewardSettings settings) {
        if (!settings.isEnabled() && settings.getEntries().isEmpty()) return null;
        Map<String, Object> s = YamlSync.section();
        if (!settings.isEnabled()) s.put("enabled", false);
        s.put("every", DurationParser.formatConfig(settings.getIntervalSeconds()));
        s.put("rolls", settings.getRolls());
        s.put("chance", wholeNumber(settings.getChance()));
        s.put("daily-limit", settings.getMaxSuccessfulRollsDaily());
        s.put("when-full", settings.getOverflowPolicy().name().toLowerCase(Locale.ROOT));

        Map<String, Object> list = YamlSync.section();
        for (ItemRewardEntry entry : settings.getEntries()) {
            Map<String, Object> e = YamlSync.section();
            if (!entry.isEnabled()) e.put("enabled", false);
            e.put("weight", wholeNumber(entry.getWeight()));
            e.put("amount", NumberRange.parse(entry.getMinAmount() + "-" + entry.getMaxAmount()).toConfigValue(true));
            ItemStack template = entry.getTemplate();
            if (entry.getSourceType() == ItemRewardEntry.SourceType.CAPTURED) {
                e.put("item", template);
            } else {
                e.put("material", template.getType().name());
                writeSimpleMeta(template, e);
            }
            list.put(entry.getId(), e);
        }
        s.put("list", list);
        return s;
    }

    private static Map<String, Object> writeCommands(Pond pond) {
        if (pond.getCommands().isEmpty()) return null;
        Map<String, Object> s = YamlSync.section();
        if (!pond.isCommandsEnabled()) s.put("enabled", false);
        s.put("every", DurationParser.formatConfig(pond.getCommandInterval()));
        s.put("run", new ArrayList<>(pond.getCommands()));
        return s;
    }

    // =====================================================================
    // v1（1.0.x）读取
    // =====================================================================

    /** 1.0.x 自动生成的默认文字（带池名），迁移时识别后改用 messages.yml 的新默认文字。 */
    private static boolean isLegacyDefaultMessage(String key, String value, String name) {
        if (value == null) return true;
        return switch (key) {
            case "enter" -> value.equals("&#87CEEB(✧ω✧) 欢迎来到 &#B0E0E6" + name + " &#87CEEB挂机池~(～￣▽￣)～")
                    || value.equals("&#87CEEB欢迎来到 &#B0E0E6{pool_name}&#87CEEB！");
            case "leave" -> value.equals("&#87CEEB(｡･ω･｡)ﾉ 感谢使用 &#B0E0E6" + name + " &#87CEEB挂机池，期待下次光临~")
                    || value.equals("&#87CEEB感谢使用，下次再见！");
            case "exp-reward" -> value.equals("&#87CEEB(✧ω✧) 你的挂机池正在奖励你 &#B0E0E6{xp_amount} &#87CEEB点经验~(～￣▽￣)～");
            case "money-reward" -> value.equals("&#87CEEB(๑•̀ㅂ•́)و✧ 你的挂机池正在奖励你 &#B0E0E6{money_amount} &#87CEEB金币~(～￣▽￣)～");
            case "points-reward" -> value.equals("&#87CEEB(๑•̀ㅂ•́)و✧ 你的挂机池正在奖励你 &#B0E0E6{point_amount} &#87CEEB点券~(～￣▽￣)～");
            case "exp-limit" -> value.equals("&#87CEEB(｡･ω･｡) 你今天在 &#B0E0E6" + name + " &#87CEEB挂机池的经验已达挂机池上限~");
            case "money-limit" -> value.equals("&#87CEEB(｡･ω･｡) 你今天在 &#B0E0E6" + name + " &#87CEEB挂机池的金币已达挂机池上限~");
            case "points-limit" -> value.equals("&#87CEEB(｡･ω･｡) 你今天在 &#B0E0E6" + name + " &#87CEEB挂机池的点券已达挂机池上限~");
            default -> false;
        };
    }

    public static Pond readV1(String id, ConfigurationSection s, World world, String worldName,
                              Consumer<String> warn) {
        String name = s.getString("name", id);
        Location minPoint = new Location(world, s.getDouble("minPoint.x"), s.getDouble("minPoint.y"), s.getDouble("minPoint.z"));
        Location maxPoint = new Location(world, s.getDouble("maxPoint.x"), s.getDouble("maxPoint.y"), s.getDouble("maxPoint.z"));
        Pond pond = new Pond(id, name, world, null, null);
        pond.setWorldName(worldName);
        pond.setRegion(minPoint, maxPoint);

        pond.setEnabled(s.getBoolean("enabled", true));
        pond.setXpRate(s.getDouble("xpRate", 1.0));
        pond.setMoneyRate(s.getDouble("moneyRate", 1.0));
        pond.setPointRate(s.getDouble("pointRate", 1.0));

        pond.setExpEnabled(s.getBoolean("expEnabled", true));
        pond.setMoneyEnabled(s.getBoolean("moneyEnabled", true));
        pond.setPointEnabled(s.getBoolean("pointEnabled", false));

        pond.setExpInterval(positiveOr(s.getLong("expInterval", 5), 5));
        if ("continuous".equalsIgnoreCase(s.getString("expDistributionMode"))) {
            pond.setExpInterval(1);
        }
        pond.setExpRewardMode(s.getString("expRewardMode", "random"));
        pond.setExpRandomMin(s.getLong("expRandomMin", 5));
        pond.setExpRandomMax(s.getLong("expRandomMax", 20));
        pond.setExpFixedAmount(s.getLong("expFixedAmount", 10));
        pond.setExpMaxDaily(s.getLong("expMaxDaily", 0));
        pond.setExpApplyMending(s.getBoolean("expApplyMending", true));

        pond.setMoneyRewardMode(s.getString("moneyRewardMode", "random"));
        pond.setMoneyRandomMin(s.getDouble("moneyRandomMin", 5.0));
        pond.setMoneyRandomMax(s.getDouble("moneyRandomMax", 15.0));
        pond.setMoneyFixedAmount(s.getDouble("moneyFixedAmount", 10.0));
        pond.setMoneyInterval(positiveOr(s.getLong("moneyInterval", 30), 30));
        pond.setMoneyMaxDaily(s.getDouble("moneyMaxDaily", 0.0));

        pond.setPointRewardMode(s.getString("pointRewardMode", "random"));
        pond.setPointRandomMin(s.getDouble("pointRandomMin", 1.0));
        pond.setPointRandomMax(s.getDouble("pointRandomMax", 5.0));
        pond.setPointFixedAmount(s.getDouble("pointFixedAmount", 3.0));
        pond.setPointInterval(positiveOr(s.getLong("pointInterval", 60), 60));
        pond.setPointMaxDaily(s.getDouble("pointMaxDaily", 0.0));

        readItemsV1(pond, s.getConfigurationSection("itemReward"), "ponds." + id + ".itemReward.", warn);

        if (s.contains("commands")) pond.setCommands(s.getStringList("commands"));
        pond.setCommandInterval(positiveOr(s.getLong("commandInterval", 120), 120));
        pond.setRequiredPermission(permissionValue(s.getString("requiredPermission")));

        ConfigurationSection entry = s.getConfigurationSection("teleport-entry-point");
        if (entry != null) {
            pond.setTeleportEntryPoint(new Location(world, entry.getDouble("x"), entry.getDouble("y"), entry.getDouble("z")));
        }

        String[][] legacyMessages = {
                {"enter", "enterMessage"}, {"leave", "leaveMessage"},
                {"exp-reward", "expRewardMessage"}, {"money-reward", "moneyRewardMessage"},
                {"points-reward", "pointRewardMessage"}, {"exp-limit", "expLimitMessage"},
                {"money-limit", "moneyLimitMessage"}, {"points-limit", "pointLimitMessage"}
        };
        for (String[] pair : legacyMessages) {
            String value = s.getString(pair[1]);
            if (!isLegacyDefaultMessage(pair[0], value, name)) {
                pond.setMessageOverride(pair[0], convertLegacyPlaceholders(value));
            }
        }

        ConfigurationSection customRewards = s.getConfigurationSection("customRewards");
        if (customRewards != null) {
            for (String key : customRewards.getKeys(false)) {
                pond.addCustomReward(key, customRewards.getDouble(key));
            }
        }
        return pond;
    }

    /** 1.0.x 中间隔为 0 表示没配置过，按默认值处理。 */
    private static long positiveOr(long value, long fallback) {
        return value > 0 ? value : fallback;
    }

    private static String convertLegacyPlaceholders(String value) {
        return value.replace("{xp_amount}", "{amount}")
                .replace("{money_amount}", "{amount}")
                .replace("{point_amount}", "{amount}");
    }

    private static void readItemsV1(Pond pond, ConfigurationSection s, String path, Consumer<String> warn) {
        if (s == null) return;
        ItemRewardSettings settings = pond.getItemRewardSettings();
        settings.setEnabled(s.getBoolean("enabled", false));
        guard(path + "interval", warn, () -> settings.setIntervalSeconds(s.getLong("interval", 60L)));
        guard(path + "selection.rolls", warn, () -> settings.setRolls(s.getInt("selection.rolls", 1)));
        guard(path + "selection.chance", warn, () -> settings.setChance(s.getDouble("selection.chance", 100.0)));
        guard(path + "maxSuccessfulRollsDaily", warn,
                () -> settings.setMaxSuccessfulRollsDaily(s.getInt("maxSuccessfulRollsDaily", 0)));
        ItemRewardSettings.OverflowPolicy policy = parseOverflow(s.getString("overflow", "skip"));
        settings.setOverflowPolicy(policy == null ? ItemRewardSettings.OverflowPolicy.SKIP : policy);

        ConfigurationSection entries = s.getConfigurationSection("entries");
        if (entries == null) return;
        for (String entryId : entries.getKeys(false)) {
            ConfigurationSection e = entries.getConfigurationSection(entryId);
            if (e == null) continue;
            try {
                ConfigurationSection source = e.getConfigurationSection("source");
                if (source == null) throw new IllegalArgumentException("缺少 source 配置");
                String type = source.getString("type", "minecraft");
                ItemStack template;
                ItemRewardEntry.SourceType sourceType;
                if ("captured".equalsIgnoreCase(type)) {
                    sourceType = ItemRewardEntry.SourceType.CAPTURED;
                    template = source.getItemStack("item");
                    if (template == null || template.getType().isAir()) {
                        throw new IllegalArgumentException("captured 来源缺少有效的 source.item");
                    }
                } else {
                    sourceType = ItemRewardEntry.SourceType.MINECRAFT;
                    String materialName = source.getString("material");
                    Material material = materialName == null ? null : Material.matchMaterial(materialName);
                    if (material == null || material.isAir()) {
                        throw new IllegalArgumentException("无效的 material: " + materialName);
                    }
                    template = new ItemStack(material);
                    applySimpleMeta(template, e.getConfigurationSection("meta"), warn, path + "entries." + entryId + ".meta.");
                }
                settings.putEntry(new ItemRewardEntry(entryId, sourceType, e.getBoolean("enabled", true),
                        e.getDouble("weight", 1.0), e.getInt("amount.min", 1), e.getInt("amount.max", 1), template));
            } catch (IllegalArgumentException ex) {
                warn.accept(path + "entries." + entryId + "：" + ex.getMessage() + "，已跳过");
            }
        }
    }

    // =====================================================================
    // 物品外观
    // =====================================================================

    private static void applySimpleMeta(ItemStack item, ConfigurationSection s, Consumer<String> warn, String path) {
        if (s == null) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;

        String name = s.isString("name") ? s.getString("name") : s.getString("displayName");
        if (name != null) {
            meta.displayName(ColorUtil.parseToComponent(name)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        }
        List<String> lore = s.getStringList("lore");
        if (!lore.isEmpty()) {
            meta.lore(lore.stream().map(line -> ColorUtil.parseToComponent(line)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false)).toList());
        }
        if (s.getBoolean("unbreakable", false)) meta.setUnbreakable(true);
        String cmdKey = s.contains("custom-model-data") ? "custom-model-data" : "customModelData";
        if (s.contains(cmdKey)) meta.setCustomModelData(s.getInt(cmdKey));

        ConfigurationSection enchantments = s.getConfigurationSection("enchantments");
        if (enchantments != null) {
            for (String enchantmentName : enchantments.getKeys(false)) {
                String keyText = enchantmentName.contains(":")
                        ? enchantmentName.toLowerCase(Locale.ROOT)
                        : "minecraft:" + enchantmentName.toLowerCase(Locale.ROOT);
                NamespacedKey key = NamespacedKey.fromString(keyText);
                Enchantment enchantment = key == null ? null : Enchantment.getByKey(key);
                if (enchantment == null) {
                    warn.accept(path + "enchantments." + enchantmentName + "：未知的附魔，已忽略");
                    continue;
                }
                meta.addEnchant(enchantment, enchantments.getInt(enchantmentName), true);
            }
        }
        List<String> flags = s.isList("flags") ? s.getStringList("flags") : s.getStringList("itemFlags");
        for (String flagName : flags) {
            try {
                meta.addItemFlags(ItemFlag.valueOf(flagName.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                warn.accept(path + "flags." + flagName + "：未知的物品标记，已忽略");
            }
        }
        item.setItemMeta(meta);
    }

    private static void writeSimpleMeta(ItemStack item, Map<String, Object> e) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !item.hasItemMeta()) return;
        Component displayName = meta.displayName();
        if (displayName != null) e.put("name", LEGACY_AMPERSAND.serialize(displayName));
        List<Component> lore = meta.lore();
        if (lore != null && !lore.isEmpty()) {
            e.put("lore", lore.stream().map(LEGACY_AMPERSAND::serialize).toList());
        }
        if (meta.isUnbreakable()) e.put("unbreakable", true);
        if (meta.hasCustomModelData()) e.put("custom-model-data", meta.getCustomModelData());
        if (!meta.getEnchants().isEmpty()) {
            Map<String, Object> enchants = YamlSync.section();
            for (Map.Entry<Enchantment, Integer> enchantment : meta.getEnchants().entrySet()) {
                NamespacedKey key = enchantment.getKey().getKey();
                String name = "minecraft".equals(key.getNamespace()) ? key.getKey() : key.toString();
                enchants.put(name, enchantment.getValue());
            }
            e.put("enchantments", enchants);
        }
        if (!meta.getItemFlags().isEmpty()) {
            e.put("flags", meta.getItemFlags().stream().map(ItemFlag::name).toList());
        }
    }

    // =====================================================================
    // 工具
    // =====================================================================

    static String permissionValue(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("none") || trimmed.equalsIgnoreCase("null")) return null;
        return trimmed;
    }

    static ItemRewardSettings.OverflowPolicy parseOverflow(String raw) {
        if (raw == null) return ItemRewardSettings.OverflowPolicy.SKIP;
        try {
            return ItemRewardSettings.OverflowPolicy.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** "25%"、"25"、25 都表示 25%。 */
    public static double percent(Object raw) {
        if (raw instanceof Number number) return number.doubleValue();
        String text = String.valueOf(raw).trim().replace("%", "");
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("不是有效的百分比: " + raw);
        }
    }

    private static long interval(ConfigurationSection s, String key, long fallback, String path, Consumer<String> warn) {
        Object raw = s.get(key);
        if (raw == null) return fallback;
        try {
            long seconds = DurationParser.parseSeconds(raw);
            if (seconds < 1) throw new IllegalArgumentException("间隔至少 1 秒");
            return seconds;
        } catch (IllegalArgumentException e) {
            warn.accept(path + key + " = " + raw + "：" + e.getMessage() + "，已使用 "
                    + DurationParser.formatConfig(fallback));
            return fallback;
        }
    }

    private static NumberRange range(ConfigurationSection s, String key, NumberRange fallback, String path,
                                     Consumer<String> warn) {
        Object raw = s.get(key);
        if (raw == null) return fallback;
        try {
            return NumberRange.parse(raw);
        } catch (IllegalArgumentException e) {
            warn.accept(path + key + " = " + raw + "：" + e.getMessage() + "，已使用 " + fallback.display(false));
            return fallback;
        }
    }

    private static double nonNegative(ConfigurationSection s, String key, double fallback, String path,
                                      Consumer<String> warn) {
        if (!s.contains(key)) return fallback;
        Object raw = s.get(key);
        if (!(raw instanceof Number number) || number.doubleValue() < 0 || !Double.isFinite(number.doubleValue())) {
            warn.accept(path + key + " = " + raw + "：应为不小于 0 的数字，已使用 " + wholeNumber(fallback));
            return fallback;
        }
        return number.doubleValue();
    }

    /** 坐标既可以写成 [x, y, z] 列表，也可以写成 "x, y, z" 字符串。 */
    static List<?> vectorValues(ConfigurationSection s, String key) {
        if (s.isList(key)) return s.getList(key);
        String text = s.getString(key);
        if (text == null) return null;
        List<Object> values = new ArrayList<>();
        for (String part : text.trim().split("[,\\s]+")) {
            if (part.isEmpty()) continue;
            try {
                values.add(Double.parseDouble(part));
            } catch (NumberFormatException e) {
                values.add(part);
            }
        }
        return values;
    }

    private static int[] readVector(ConfigurationSection s, String key, String base, Consumer<String> warn) {
        List<?> list = vectorValues(s, key);
        if (list == null || list.size() < 3) return null;
        int[] result = new int[3];
        for (int i = 0; i < 3; i++) {
            Object value = list.get(i);
            if (!(value instanceof Number number)) {
                warn.accept(base + key + "：坐标必须是数字，例如 [100, 64, 200]");
                return null;
            }
            result[i] = (int) Math.floor(number.doubleValue());
        }
        return result;
    }

    private static Location readLocation(ConfigurationSection s, String key, World world, String base,
                                         Consumer<String> warn) {
        List<?> list = vectorValues(s, key);
        if (list == null || list.size() < 3) {
            warn.accept(base + key + "：格式应为 \"x, y, z\" 或 \"x, y, z, 水平朝向, 俯仰角\"，已忽略");
            return null;
        }
        double[] values = new double[Math.min(5, list.size())];
        for (int i = 0; i < values.length; i++) {
            if (!(list.get(i) instanceof Number number)) {
                warn.accept(base + key + "：坐标必须是数字，已忽略");
                return null;
            }
            values[i] = number.doubleValue();
        }
        Location location = new Location(world, values[0], values[1], values[2]);
        if (values.length >= 5) {
            location.setYaw((float) values[3]);
            location.setPitch((float) values[4]);
        }
        return location;
    }

    private static String locationToText(Location location) {
        StringBuilder sb = new StringBuilder();
        sb.append(round(location.getX())).append(", ").append(round(location.getY())).append(", ").append(round(location.getZ()));
        if (location.getYaw() != 0f || location.getPitch() != 0f) {
            sb.append(", ").append(round(location.getYaw())).append(", ").append(round(location.getPitch()));
        }
        return sb.toString();
    }

    private static Object round(double value) {
        double rounded = Math.round(value * 10.0) / 10.0;
        return rounded == Math.rint(rounded) ? (Object) (long) rounded : (Object) rounded;
    }

    /** 整数值写成整数（5000 而不是 5000.0）。 */
    static Object wholeNumber(double value) {
        return value == Math.rint(value) && Math.abs(value) < 1e15 ? (Object) (long) value : (Object) value;
    }

    private static void guard(String path, Consumer<String> warn, Runnable setter) {
        try {
            setter.run();
        } catch (IllegalArgumentException e) {
            warn.accept(path + "：" + e.getMessage() + "，已使用默认值");
        }
    }
}
