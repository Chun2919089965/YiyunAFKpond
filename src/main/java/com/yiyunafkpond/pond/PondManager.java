package com.yiyunafkpond.pond;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.reward.item.ItemRewardEntry;
import com.yiyunafkpond.reward.item.ItemRewardSettings;
import com.yiyunafkpond.util.ColorUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Locale;
import java.util.regex.Pattern;



public class PondManager {
    private static final LegacyComponentSerializer LEGACY_AMPERSAND =
            LegacyComponentSerializer.builder().character('&').hexColors().build();
    /** 池 ID 统一小写字母/数字/下划线/连字符，最长 64：保证占位符解析与数据库列安全。 */
    private static final Pattern POND_ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,64}");
    private final YiyunAFKpond plugin;
    private final Map<String, Pond> ponds;
    private final Map<String, List<Pond>> pondsByWorld;
    private final Map<String, Set<UUID>> playersByPool = new ConcurrentHashMap<>();
    private final File pondsFile;
    private volatile FileConfiguration pondsConfig;
    
    public PondManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        this.ponds = new ConcurrentHashMap<>();
        this.pondsByWorld = new ConcurrentHashMap<>();
        this.pondsFile = new File(plugin.getDataFolder(), "ponds.yml");
        
        // 创建 ponds.yml 文件（如果不存在）
        if (!pondsFile.exists()) {
            try (InputStream in = plugin.getResource("ponds.yml")) {
                if (in != null) {
                    Files.copy(in, pondsFile.toPath());
                    plugin.getLogger().info("已从资源文件夹复制 ponds.yml 文件");
                } else {
                    pondsFile.createNewFile();
                }
            } catch (IOException e) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "无法创建 ponds.yml 文件", e);
            }
        }
        
        this.pondsConfig = YamlConfiguration.loadConfiguration(pondsFile);
    }
    
    // 加载所有池
    public void loadPonds() {
        ponds.clear();
        pondsByWorld.clear();
        playersByPool.clear();

        // 重新加载配置文件
        this.pondsConfig = YamlConfiguration.loadConfiguration(pondsFile);

        if (pondsConfig.contains("ponds")) {
            ConfigurationSection pondsSection = pondsConfig.getConfigurationSection("ponds");

            for (String pondId : pondsSection.getKeys(false)) {
                ConfigurationSection pondSection = pondsSection.getConfigurationSection(pondId);
                Pond pond = loadPondFromConfig(pondId, pondSection);
                if (pond != null) {
                    ponds.put(pondId, pond);
                    addPondToWorldMap(pond);
                }
            }
        }

        plugin.getLogger().info(String.format("已加载 %d 个挂机池!", ponds.size()));

        // 检测重叠的池并警告
        checkPondOverlaps();
    }

    /** 检测同一世界内的池是否有区域重叠，输出警告 */
    private void checkPondOverlaps() {
        for (Map.Entry<String, List<Pond>> entry : pondsByWorld.entrySet()) {
            List<Pond> worldPonds = entry.getValue();
            if (worldPonds.size() <= 1) continue;

            for (int i = 0; i < worldPonds.size(); i++) {
                Pond a = worldPonds.get(i);
                for (int j = i + 1; j < worldPonds.size(); j++) {
                    Pond b = worldPonds.get(j);
                    if (pondsOverlap(a, b)) {
                        plugin.getLogger().warning(String.format(
                            "挂机池 '%s'(%s) 与 '%s'(%s) 在世界 '%s' 中区域重叠！玩家将匹配到先遍历到的池，请调整坐标。",
                            a.getName(), a.getId(), b.getName(), b.getId(), entry.getKey()));
                    }
                }
            }
        }
    }

    /** 检查两个池的立方体区域是否有交集 */
    private static boolean pondsOverlap(Pond a, Pond b) {
        return a.getMinX() <= b.getMaxX() && a.getMaxX() >= b.getMinX()
            && a.getMinY() <= b.getMaxY() && a.getMaxY() >= b.getMinY()
            && a.getMinZ() <= b.getMaxZ() && a.getMaxZ() >= b.getMinZ();
    }
    
    // 将池添加到按世界分组的map中
    private void addPondToWorldMap(Pond pond) {
        if (pond.getWorld() == null) return;
        String worldName = pond.getWorld().getName();
        pondsByWorld.computeIfAbsent(worldName, k -> Collections.synchronizedList(new ArrayList<>())).add(pond);
    }
    
    private void removePondFromWorldMap(Pond pond) {
        if (pond.getWorld() == null) return;
        String worldName = pond.getWorld().getName();
        List<Pond> worldPonds = pondsByWorld.get(worldName);
        if (worldPonds != null) {
            worldPonds.remove(pond);
            // 如果该世界没有池了，移除该世界的条目
            if (worldPonds.isEmpty()) {
                pondsByWorld.remove(worldName);
            }
        }
    }
    
    // 重载所有池配置
    public void reloadPonds() {
        loadPonds();
    }

    /**
     * 加载指定世界中尚未加载的池（用于 WorldLoadEvent 时补充启动时因世界未就绪而跳过的池）。
     * 不会清除已有的池和追踪数据。
     * @return 新加载的池 ID 列表（用于调用方为它们启动奖励任务）
     */
    public List<String> loadPondsForWorld(String worldName) {
        this.pondsConfig = YamlConfiguration.loadConfiguration(pondsFile);

        if (!pondsConfig.contains("ponds")) return List.of();

        ConfigurationSection pondsSection = pondsConfig.getConfigurationSection("ponds");
        List<String> newPondIds = new ArrayList<>();

        for (String pondId : pondsSection.getKeys(false)) {
            if (ponds.containsKey(pondId)) continue; // 已加载

            ConfigurationSection pondSection = pondsSection.getConfigurationSection(pondId);
            String pondWorldName = pondSection.getString("world");
            if (!worldName.equals(pondWorldName)) continue; // 不属于这个世界

            Pond pond = loadPondFromConfig(pondId, pondSection);
            if (pond != null) {
                ponds.put(pondId, pond);
                addPondToWorldMap(pond);
                newPondIds.add(pondId);
            }
        }

        if (!newPondIds.isEmpty()) {
            plugin.getLogger().info("世界 " + worldName + " 加载时补充加载了 " + newPondIds.size() + " 个挂机池: " + newPondIds);
            checkPondOverlaps();
        }
        return newPondIds;
    }
    
    // 从配置加载池
    private Pond loadPondFromConfig(String pondId, ConfigurationSection pondSection) {
        try {
            String name = pondSection.getString("name", pondId);
            String worldName = pondSection.getString("world");
            
            // 检查世界名称是否为null
            if (worldName == null || worldName.isEmpty()) {
                plugin.getLogger().warning(String.format("池 %s 的世界名称为空，跳过该池", pondId));
                return null;
            }
            
            // 尝试获取世界（现在世界应该已经全部加载完成）
            World world = plugin.getServer().getWorld(worldName);
            
            // 如果世界仍然不存在，跳过该池
            if (world == null) {
                plugin.getLogger().warning(String.format("无法找到世界: %s，跳过池 %s", worldName, pondId));
                return null;
            }
            
            // 加载最小点和最大点
            double minX = pondSection.getDouble("minPoint.x");
            double minY = pondSection.getDouble("minPoint.y");
            double minZ = pondSection.getDouble("minPoint.z");
            Location minPoint = new Location(world, minX, minY, minZ);
            
            double maxX = pondSection.getDouble("maxPoint.x");
            double maxY = pondSection.getDouble("maxPoint.y");
            double maxZ = pondSection.getDouble("maxPoint.z");
            Location maxPoint = new Location(world, maxX, maxY, maxZ);
            
            // 创建池
            Pond pond = new Pond(pondId, name, world, minPoint, maxPoint);
            
            // 加载其他属性
            pond.setEnabled(pondSection.getBoolean("enabled", true));
            pond.setXpRate(pondSection.getDouble("xpRate", 1.0));
            pond.setMoneyRate(pondSection.getDouble("moneyRate", 1.0));
            
            // 加载奖励开关
            pond.setExpEnabled(pondSection.getBoolean("expEnabled", true));
            pond.setMoneyEnabled(pondSection.getBoolean("moneyEnabled", true));
            pond.setPointEnabled(pondSection.getBoolean("pointEnabled", false));
            
            // 加载经验相关属性
            pond.setExpDistributionMode(pondSection.getString("expDistributionMode", "interval"));
            pond.setExpInterval(pondSection.getLong("expInterval", 5));
            pond.setExpRewardMode(pondSection.getString("expRewardMode", "random"));
            pond.setExpRandomMin(pondSection.getLong("expRandomMin", 5));
            pond.setExpRandomMax(pondSection.getLong("expRandomMax", 20));
            pond.setExpFixedAmount(pondSection.getLong("expFixedAmount", 10));
            pond.setExpMaxDaily(pondSection.getLong("expMaxDaily", 0));
            pond.setExpApplyMending(pondSection.getBoolean("expApplyMending", true));
            
            // 加载金币相关属性
            pond.setMoneyRewardMode(pondSection.getString("moneyRewardMode", "random"));
            // 直接使用配置文件中的元数值
            double moneyRandomMin = pondSection.getDouble("moneyRandomMin", 5.0);
            double moneyRandomMax = pondSection.getDouble("moneyRandomMax", 15.0);
            double moneyFixedAmount = pondSection.getDouble("moneyFixedAmount", 10.0);
            double moneyMaxDaily = pondSection.getDouble("moneyMaxDaily", 0.0);
            pond.setMoneyRandomMin(moneyRandomMin);
            pond.setMoneyRandomMax(moneyRandomMax);
            pond.setMoneyFixedAmount(moneyFixedAmount);
            pond.setMoneyInterval(pondSection.getLong("moneyInterval", 30));
            pond.setMoneyMaxDaily(moneyMaxDaily);
            
            // 加载点券相关属性
            pond.setPointRewardMode(pondSection.getString("pointRewardMode", "random"));
            pond.setPointRandomMin(pondSection.getDouble("pointRandomMin", 1.0));
            pond.setPointRandomMax(pondSection.getDouble("pointRandomMax", 5.0));
            pond.setPointFixedAmount(pondSection.getDouble("pointFixedAmount", 3.0));
            pond.setPointInterval(pondSection.getLong("pointInterval", 60));
            pond.setPointMaxDaily(pondSection.getDouble("pointMaxDaily", 0.0));
            pond.setPointRate(pondSection.getDouble("pointRate", 1.0));
            pond.setPointRewardMessage(pondSection.getString("pointRewardMessage", pond.getPointRewardMessage()));
            pond.setPointLimitMessage(pondSection.getString("pointLimitMessage", pond.getPointLimitMessage()));

            loadItemRewardSettings(pond, pondSection.getConfigurationSection("itemReward"));
            
            // 加载命令相关属性
            if (pondSection.contains("commands")) {
                List<String> commands = pondSection.getStringList("commands");
                pond.setCommands(commands);
            }
            pond.setCommandInterval(pondSection.getLong("commandInterval", 120));
            
            // 加载权限相关属性
            pond.setRequiredPermission(pondSection.getString("requiredPermission", null));

            // 加载传送入口点（redirect 拦截模式的落点，未配置则保持 null）
            ConfigurationSection entrySection = pondSection.getConfigurationSection("teleport-entry-point");
            if (entrySection != null) {
                pond.setTeleportEntryPoint(new Location(world,
                        entrySection.getDouble("x"), entrySection.getDouble("y"), entrySection.getDouble("z")));
            }

            // 加载消息相关属性
            pond.setEnterMessage(pondSection.getString("enterMessage", pond.getEnterMessage()));
            pond.setLeaveMessage(pondSection.getString("leaveMessage", pond.getLeaveMessage()));
            pond.setExpRewardMessage(pondSection.getString("expRewardMessage", pond.getExpRewardMessage()));
            pond.setMoneyRewardMessage(pondSection.getString("moneyRewardMessage", pond.getMoneyRewardMessage()));
            pond.setExpLimitMessage(pondSection.getString("expLimitMessage", pond.getExpLimitMessage()));
            pond.setMoneyLimitMessage(pondSection.getString("moneyLimitMessage", pond.getMoneyLimitMessage()));
            
            // 加载自定义奖励
            if (pondSection.contains("customRewards")) {
                ConfigurationSection customRewardsSection = pondSection.getConfigurationSection("customRewards");
                for (String rewardType : customRewardsSection.getKeys(false)) {
                    double amount = customRewardsSection.getDouble(rewardType);
                    pond.addCustomReward(rewardType, amount);
                }
            }
            
            return pond;
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "无法加载池 " + pondId, e);
            return null;
        }
    }
    
    // 保存所有池（同步）
    public void savePonds() {
        savePonds(false);
    }
    
    // 保存所有池（异步）
    public void savePonds(boolean async) {
        if (async) {
            plugin.getSchedulerManager().runAsync(this::performSave);
        } else {
            performSave();
        }
    }
    
    // 执行实际的保存操作
    private void performSave() {
        // 创建临时配置文件，确保保存失败时不会影响原文件
        FileConfiguration tempConfig = new YamlConfiguration();
        ConfigurationSection pondsSection = tempConfig.createSection("ponds");
        
        try {
            // 保存所有池塘到临时配置
            for (Pond pond : ponds.values()) {
                savePondToConfig(pond, pondsSection);
            }
            
            // 先更新内存快照再落盘：热重载监听据此识别并忽略插件自身的保存
            this.pondsConfig = tempConfig;

            // 写入临时文件后原子替换，避免写入途中崩溃损坏 ponds.yml
            savePondsFileAtomically(tempConfig);
            
            // 只在调试模式下输出保存信息，减少控制台开销
            if (plugin.isDebugMode()) {
                plugin.getLogger().info(String.format("已保存 %d 个挂机池!", ponds.size()));
            }
        } catch (IOException e) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "无法保存 ponds.yml 文件", e);
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "保存挂机池时发生异常", e);
        }
    }

    private void savePondsFileAtomically(FileConfiguration config) throws IOException {
        Path target = pondsFile.toPath();
        Path temporary = target.resolveSibling(pondsFile.getName() + ".tmp");
        config.save(temporary.toFile());
        try {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * 热重载用：判断磁盘上的 ponds.yml 是否与内存快照不一致。
     * 插件自身保存后文件内容与快照一致，据此跳过自写触发的监听事件。
     */
    public boolean isPondsFileModifiedOnDisk() {
        FileConfiguration onDisk = YamlConfiguration.loadConfiguration(pondsFile);
        return !onDisk.saveToString().equals(pondsConfig.saveToString());
    }

    /** 热重载 ponds.yml：停奖励任务 → 重载池 → 重建玩家追踪 → 重启奖励任务。 */
    public void reloadPondsFromDisk() {
        if (plugin.getRewardManager() != null) {
            plugin.getRewardManager().stopAllRewardTasks();
        }
        loadPonds();
        plugin.rescanPlayersInPonds();
        if (plugin.getRewardManager() != null) {
            plugin.getRewardManager().startAllRewardTasks();
        }
    }
    
    // 保存池到配置
    private void savePondToConfig(Pond pond, ConfigurationSection pondsSection) {
        ConfigurationSection pondSection = pondsSection.createSection(pond.getId());
        
        pondSection.set("name", pond.getName());
        pondSection.set("world", pond.getWorld() != null ? pond.getWorld().getName() : pond.getWorldName());
        
        // 保存最小点和最大点
        pondSection.set("minPoint.x", pond.getMinPoint().getX());
        pondSection.set("minPoint.y", pond.getMinPoint().getY());
        pondSection.set("minPoint.z", pond.getMinPoint().getZ());
        
        pondSection.set("maxPoint.x", pond.getMaxPoint().getX());
        pondSection.set("maxPoint.y", pond.getMaxPoint().getY());
        pondSection.set("maxPoint.z", pond.getMaxPoint().getZ());
        
        // 保存其他属性
        pondSection.set("enabled", pond.isEnabled());
        pondSection.set("xpRate", pond.getXpRate());
        pondSection.set("moneyRate", pond.getMoneyRate());
        
        // 保存奖励开关
        pondSection.set("expEnabled", pond.isExpEnabled());
        pondSection.set("moneyEnabled", pond.isMoneyEnabled());
        pondSection.set("pointEnabled", pond.isPointEnabled());
        
        // 保存经验相关属性
        pondSection.set("expDistributionMode", pond.getExpDistributionMode());
        pondSection.set("expInterval", pond.getExpInterval());
        pondSection.set("expRewardMode", pond.getExpRewardMode());
        pondSection.set("expRandomMin", pond.getExpRandomMin());
        pondSection.set("expRandomMax", pond.getExpRandomMax());
        pondSection.set("expFixedAmount", pond.getExpFixedAmount());
        pondSection.set("expMaxDaily", pond.getExpMaxDaily());
        pondSection.set("expApplyMending", pond.isExpApplyMending());
        
        // 保存金币相关属性
        pondSection.set("moneyRewardMode", pond.getMoneyRewardMode());
        // 直接保存元数值
        pondSection.set("moneyRandomMin", pond.getMoneyRandomMin());
        pondSection.set("moneyRandomMax", pond.getMoneyRandomMax());
        pondSection.set("moneyFixedAmount", pond.getMoneyFixedAmount());
        pondSection.set("moneyInterval", pond.getMoneyInterval());
        pondSection.set("moneyMaxDaily", pond.getMoneyMaxDaily());
        pondSection.set("moneyRate", pond.getMoneyRate());
        pondSection.set("moneyLimitMessage", pond.getMoneyLimitMessage());
        
        // 保存点券相关属性
        pondSection.set("pointRewardMode", pond.getPointRewardMode());
        pondSection.set("pointRandomMin", pond.getPointRandomMin());
        pondSection.set("pointRandomMax", pond.getPointRandomMax());
        pondSection.set("pointFixedAmount", pond.getPointFixedAmount());
        pondSection.set("pointInterval", pond.getPointInterval());
        pondSection.set("pointMaxDaily", pond.getPointMaxDaily());
        pondSection.set("pointRate", pond.getPointRate());
        pondSection.set("pointRewardMessage", pond.getPointRewardMessage());
        pondSection.set("pointLimitMessage", pond.getPointLimitMessage());

        saveItemRewardSettings(pond, pondSection);
        
        // 保存命令相关属性
        pondSection.set("commands", pond.getCommands());
        pondSection.set("commandInterval", pond.getCommandInterval());
        
        // 保存权限相关属性
        pondSection.set("requiredPermission", pond.getRequiredPermission());

        // 保存传送入口点
        Location entryPoint = pond.getTeleportEntryPoint();
        if (entryPoint != null) {
            ConfigurationSection entrySection = pondSection.createSection("teleport-entry-point");
            entrySection.set("x", entryPoint.getX());
            entrySection.set("y", entryPoint.getY());
            entrySection.set("z", entryPoint.getZ());
        }
        
        // 保存消息相关属性
        pondSection.set("enterMessage", pond.getEnterMessage());
        pondSection.set("leaveMessage", pond.getLeaveMessage());
        pondSection.set("expRewardMessage", pond.getExpRewardMessage());
        pondSection.set("moneyRewardMessage", pond.getMoneyRewardMessage());
        pondSection.set("expLimitMessage", pond.getExpLimitMessage());
        pondSection.set("moneyLimitMessage", pond.getMoneyLimitMessage());
        
        // 保存自定义奖励
        if (!pond.getCustomRewards().isEmpty()) {
            ConfigurationSection customRewardsSection = pondSection.createSection("customRewards");
            for (Map.Entry<String, Double> entry : pond.getCustomRewards().entrySet()) {
                customRewardsSection.set(entry.getKey(), entry.getValue());
            }
        }
    }

    private void loadItemRewardSettings(Pond pond, ConfigurationSection section) {
        if (section == null) return;

        ItemRewardSettings settings = pond.getItemRewardSettings();
        int schemaVersion = section.getInt("schemaVersion", ItemRewardSettings.SCHEMA_VERSION);
        if (schemaVersion != ItemRewardSettings.SCHEMA_VERSION) {
            plugin.getLogger().warning("挂机池 " + pond.getId() + " 的 itemReward.schemaVersion="
                    + schemaVersion + "，当前仅支持版本 " + ItemRewardSettings.SCHEMA_VERSION
                    + "；将按当前版本尽力读取已知字段");
        }
        String selectionMode = section.getString("selection.mode", "weighted");
        if (!"weighted".equalsIgnoreCase(selectionMode)) {
            plugin.getLogger().warning("挂机池 " + pond.getId() + " 的 itemReward.selection.mode="
                    + selectionMode + " 不受支持，已使用 weighted");
        }
        settings.setEnabled(section.getBoolean("enabled", false));
        setItemSetting(pond, "interval", () -> settings.setIntervalSeconds(section.getLong("interval", 60L)));
        setItemSetting(pond, "selection.rolls", () -> settings.setRolls(section.getInt("selection.rolls", 1)));
        setItemSetting(pond, "selection.chance", () -> settings.setChance(section.getDouble("selection.chance", 100.0)));
        setItemSetting(pond, "maxSuccessfulRollsDaily", () -> settings.setMaxSuccessfulRollsDaily(
                section.getInt("maxSuccessfulRollsDaily", 0)));
        String overflow = section.getString("overflow", "skip");
        try {
            settings.setOverflowPolicy(ItemRewardSettings.OverflowPolicy.valueOf(
                    overflow.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("挂机池 " + pond.getId() + " 的 itemReward.overflow="
                    + overflow + " 无效，已使用 skip");
            settings.setOverflowPolicy(ItemRewardSettings.OverflowPolicy.SKIP);
        }

        ConfigurationSection entriesSection = section.getConfigurationSection("entries");
        if (entriesSection == null) return;
        for (String entryId : entriesSection.getKeys(false)) {
            ConfigurationSection entrySection = entriesSection.getConfigurationSection(entryId);
            if (entrySection == null) continue;
            try {
                ItemRewardEntry entry = loadItemRewardEntry(entryId, entrySection);
                settings.putEntry(entry);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("已跳过无效物品奖励 ponds." + pond.getId()
                        + ".itemReward.entries." + entryId + ": " + e.getMessage());
            }
        }
    }

    private ItemRewardEntry loadItemRewardEntry(String entryId, ConfigurationSection section) {
        ConfigurationSection source = section.getConfigurationSection("source");
        if (source == null) throw new IllegalArgumentException("缺少 source 配置");

        String typeName = source.getString("type", "minecraft").trim().toUpperCase(Locale.ROOT);
        ItemRewardEntry.SourceType sourceType;
        try {
            sourceType = ItemRewardEntry.SourceType.valueOf(typeName);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("不支持的 source.type: " + typeName);
        }

        ItemStack template;
        if (sourceType == ItemRewardEntry.SourceType.CAPTURED) {
            template = source.getItemStack("item");
            if (template == null || template.getType().isAir()) {
                throw new IllegalArgumentException("captured 来源缺少有效的 source.item");
            }
        } else {
            String materialName = source.getString("material");
            Material material = materialName == null ? null : Material.matchMaterial(materialName);
            if (material == null || material.isAir()) {
                throw new IllegalArgumentException("无效的 material: " + materialName);
            }
            template = new ItemStack(material);
            applySimpleItemMeta(template, section.getConfigurationSection("meta"));
        }

        return new ItemRewardEntry(entryId, sourceType,
                section.getBoolean("enabled", true),
                section.getDouble("weight", 1.0),
                section.getInt("amount.min", 1),
                section.getInt("amount.max", 1),
                template);
    }

    private void applySimpleItemMeta(ItemStack item, ConfigurationSection section) {
        if (section == null) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;

        if (section.isString("displayName")) {
            meta.displayName(ColorUtil.parseToComponent(section.getString("displayName")));
        }
        List<String> loreLines = section.getStringList("lore");
        if (!loreLines.isEmpty()) {
            meta.lore(loreLines.stream().map(ColorUtil::parseToComponent).toList());
        }
        meta.setUnbreakable(section.getBoolean("unbreakable", false));
        if (section.contains("customModelData")) {
            meta.setCustomModelData(section.getInt("customModelData"));
        }

        ConfigurationSection enchantments = section.getConfigurationSection("enchantments");
        if (enchantments != null) {
            for (String enchantmentName : enchantments.getKeys(false)) {
                NamespacedKey key = NamespacedKey.fromString(
                        enchantmentName.contains(":") ? enchantmentName : "minecraft:" + enchantmentName.toLowerCase(Locale.ROOT));
                Enchantment enchantment = key == null ? null : Enchantment.getByKey(key);
                if (enchantment == null) {
                    plugin.getLogger().warning("未知物品附魔: " + enchantmentName);
                    continue;
                }
                meta.addEnchant(enchantment, enchantments.getInt(enchantmentName), true);
            }
        }
        for (String flagName : section.getStringList("itemFlags")) {
            try {
                meta.addItemFlags(ItemFlag.valueOf(flagName.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("未知物品标记: " + flagName);
            }
        }
        item.setItemMeta(meta);
    }

    private void saveItemRewardSettings(Pond pond, ConfigurationSection pondSection) {
        ItemRewardSettings settings = pond.getItemRewardSettings();
        ConfigurationSection section = pondSection.createSection("itemReward");
        section.set("schemaVersion", ItemRewardSettings.SCHEMA_VERSION);
        section.set("enabled", settings.isEnabled());
        section.set("interval", settings.getIntervalSeconds());
        section.set("selection.mode", "weighted");
        section.set("selection.rolls", settings.getRolls());
        section.set("selection.chance", settings.getChance());
        section.set("maxSuccessfulRollsDaily", settings.getMaxSuccessfulRollsDaily());
        section.set("overflow", settings.getOverflowPolicy().name().toLowerCase(Locale.ROOT));

        ConfigurationSection entriesSection = section.createSection("entries");
        for (ItemRewardEntry entry : settings.getEntries()) {
            ConfigurationSection entrySection = entriesSection.createSection(entry.getId());
            entrySection.set("enabled", entry.isEnabled());
            entrySection.set("weight", entry.getWeight());
            entrySection.set("amount.min", entry.getMinAmount());
            entrySection.set("amount.max", entry.getMaxAmount());
            entrySection.set("source.type", entry.getSourceType().name().toLowerCase(Locale.ROOT));

            ItemStack template = entry.getTemplate();
            if (entry.getSourceType() == ItemRewardEntry.SourceType.CAPTURED) {
                entrySection.set("source.item", template);
            } else {
                entrySection.set("source.material", template.getType().name());
                saveSimpleItemMeta(template, entrySection);
            }
        }
    }

    private void saveSimpleItemMeta(ItemStack item, ConfigurationSection entrySection) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !item.hasItemMeta()) return;
        ConfigurationSection section = entrySection.createSection("meta");
        Component displayName = meta.displayName();
        if (displayName != null) section.set("displayName", LEGACY_AMPERSAND.serialize(displayName));
        List<Component> lore = meta.lore();
        if (lore != null && !lore.isEmpty()) {
            section.set("lore", lore.stream().map(LEGACY_AMPERSAND::serialize).toList());
        }
        if (meta.isUnbreakable()) section.set("unbreakable", true);
        if (meta.hasCustomModelData()) section.set("customModelData", meta.getCustomModelData());
        for (Map.Entry<Enchantment, Integer> enchantment : meta.getEnchants().entrySet()) {
            section.set("enchantments." + enchantment.getKey().getKey().toString(), enchantment.getValue());
        }
        if (!meta.getItemFlags().isEmpty()) {
            section.set("itemFlags", meta.getItemFlags().stream().map(ItemFlag::name).toList());
        }
    }

    private void setItemSetting(Pond pond, String path, Runnable setter) {
        try {
            setter.run();
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("挂机池 " + pond.getId() + " 的 itemReward." + path
                    + " 无效，已使用默认值: " + e.getMessage());
        }
    }
    
    /** 池 ID 只允许小写字母、数字、下划线和连字符（1-64 字符）。 */
    public static boolean isValidPondId(String id) {
        return id != null && POND_ID_PATTERN.matcher(id).matches();
    }

    // 创建池
    public Pond createPond(String id, String name, World world, Location minPoint, Location maxPoint) {
        if (!isValidPondId(id)) {
            return null; // 池 ID 不合法
        }

        if (ponds.containsKey(id)) {
            return null; // 池已存在
        }
        
        // 验证坐标有效性
        if (world == null || minPoint == null || maxPoint == null) {
            return null;
        }
        
        if (!minPoint.getWorld().equals(world) || !maxPoint.getWorld().equals(world)) {
            return null;
        }
        
        // 确保minPoint是真正的最小点，maxPoint是真正的最大点
        double minX = Math.min(minPoint.getX(), maxPoint.getX());
        double minY = Math.min(minPoint.getY(), maxPoint.getY());
        double minZ = Math.min(minPoint.getZ(), maxPoint.getZ());
        double maxX = Math.max(minPoint.getX(), maxPoint.getX());
        double maxY = Math.max(minPoint.getY(), maxPoint.getY());
        double maxZ = Math.max(minPoint.getZ(), maxPoint.getZ());
        
        // 验证坐标范围
        if (minX == maxX && minY == maxY && minZ == maxZ) {
            return null; // 坐标点相同，无法形成有效区域
        }
        
        Location adjustedMinPoint = new Location(world, minX, minY, minZ);
        Location adjustedMaxPoint = new Location(world, maxX, maxY, maxZ);
        
        Pond pond = new Pond(id, name, world, adjustedMinPoint, adjustedMaxPoint);
        ponds.put(id, pond);
        addPondToWorldMap(pond);
        return pond;
    }
    
    // 创建池（API用，接受世界名称）
    public Pond createPond(String id, String name, String worldName, 
                          double minX, double minY, double minZ,
                          double maxX, double maxY, double maxZ) {
        if (!isValidPondId(id)) {
            return null; // 池 ID 不合法
        }

        if (ponds.containsKey(id)) {
            return null; // 池已存在
        }
        
        World world = plugin.getServer().getWorld(worldName);
        if (world == null) {
            return null;
        }
        
        // 确保minPoint是真正的最小点，maxPoint是真正的最大点
        double adjustedMinX = Math.min(minX, maxX);
        double adjustedMinY = Math.min(minY, maxY);
        double adjustedMinZ = Math.min(minZ, maxZ);
        double adjustedMaxX = Math.max(minX, maxX);
        double adjustedMaxY = Math.max(minY, maxY);
        double adjustedMaxZ = Math.max(minZ, maxZ);
        
        Location minPoint = new Location(world, adjustedMinX, adjustedMinY, adjustedMinZ);
        Location maxPoint = new Location(world, adjustedMaxX, adjustedMaxY, adjustedMaxZ);
        
        Pond pond = new Pond(id, name, world, minPoint, maxPoint);
        ponds.put(id, pond);
        addPondToWorldMap(pond);
        return pond;
    }
    
    // 删除池
    public void removePond(String id) {
        deletePond(id);
    }
    
    // 删除池（API用，与ChlAFKpond兼容）
    public boolean deletePond(String id) {
        Pond pond = ponds.remove(id);
        if (pond != null) {
            removePondFromWorldMap(pond);
            playersByPool.remove(id);
            return true;
        }
        return false;
    }
    public Pond getPond(String id) {
        return ponds.get(id);
    }
    
    // 获取所有池
    public List<Pond> getPonds() {
        return new ArrayList<>(ponds.values());
    }
    
    // 获取所有池（兼容ChlAFKpond）
    public Collection<Pond> getAllPonds() {
        return List.copyOf(ponds.values());
    }
    
    // 根据位置获取池
    public Pond getPondByLocation(Location location) {
        if (location == null || location.getWorld() == null) {
            return null;
        }
        
        // 获取位置所在世界的名称
        String worldName = location.getWorld().getName();
        
        // 只遍历该世界的池，提高性能
        List<Pond> worldPonds = pondsByWorld.get(worldName);
        if (worldPonds != null) {
            for (Pond pond : worldPonds) {
                if (pond.isEnabled() && pond.isInPond(location)) {
                    return pond;
                }
            }
        }
        return null;
    }
    
    // 获取所有池的ID
    public List<String> getPondIds() {
        return new ArrayList<>(ponds.keySet());
    }
    
    // 检查池是否存在
    public boolean pondExists(String id) {
        return ponds.containsKey(id);
    }
    
    // 获取在指定池中的玩家列表
    public List<Player> getPlayersInPond(Pond pond) {
        Set<UUID> uuids = playersByPool.get(pond.getId());
        if (uuids == null || uuids.isEmpty()) return Collections.emptyList();

        List<Player> players = new ArrayList<>();
        for (UUID uuid : uuids) {
            Player player = plugin.getServer().getPlayer(uuid);
            if (player != null && player.isOnline()) {
                players.add(player);
            }
        }
        return players;
    }

    public void addPlayerToPool(String pondId, UUID playerUuid) {
        playersByPool.computeIfAbsent(pondId, k -> ConcurrentHashMap.newKeySet()).add(playerUuid);
    }

    public void removePlayerFromPool(String pondId, UUID playerUuid) {
        Set<UUID> uuids = playersByPool.get(pondId);
        if (uuids != null) {
            uuids.remove(playerUuid);
        }
    }

    public boolean isPlayerTracked(String pondId, UUID playerUuid) {
        Set<UUID> uuids = playersByPool.get(pondId);
        return uuids != null && uuids.contains(playerUuid);
    }

    public void removePlayerFromAllPools(UUID playerUuid) {
        for (Set<UUID> uuids : playersByPool.values()) {
            uuids.remove(playerUuid);
        }
    }

    public void clearPlayerTracking() {
        playersByPool.clear();
    }

    /** 当前被追踪在指定池中的玩家数；玩家退出时会被移出集合，无需逐个解析 Player。 */
    public int getTrackedPlayerCount(String pondId) {
        Set<UUID> uuids = playersByPool.get(pondId);
        return uuids == null ? 0 : uuids.size();
    }
}
