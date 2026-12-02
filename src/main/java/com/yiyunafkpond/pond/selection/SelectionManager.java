package com.yiyunafkpond.pond.selection;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.pond.Pond;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 选区工具与粒子边框（选区预览、/yafk show 显示池边界）。
 */
public class SelectionManager {
    private static final Material TOOL_MATERIAL = Material.BLAZE_ROD;
    /** 1.0.x 时期的工具靠说明文字识别，这里继续兼容。 */
    private static final String LEGACY_TOOL_MARK = "YIYUNAFKPOND_SELECTION_TOOL";
    private static final int LEGACY_CUSTOM_MODEL_DATA = 1000001;

    private static final double PARTICLE_STEP = 0.3;
    private static final int RENDER_INTERVAL_TICKS = 8;
    private static final int MAX_FRAMES = 200 / RENDER_INTERVAL_TICKS;
    private static final int MAX_EDGE_LENGTH = 256;
    private static final Color SELECTION_COLOR = Color.fromRGB(135, 206, 235);
    private static final Color POND_COLOR = Color.fromRGB(142, 227, 176);
    private static final float PARTICLE_SIZE = 1.2f;

    private final YiyunAFKpond plugin;
    private final NamespacedKey toolKey;
    private final Map<UUID, PondSelection> playerSelections = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger> activeRenderFrames = new ConcurrentHashMap<>();

    public SelectionManager(YiyunAFKpond plugin) {
        this.plugin = plugin;
        this.toolKey = new NamespacedKey(plugin, "selection_tool");
    }

    private LanguageManager lang() {
        return plugin.getLanguageManager();
    }

    // ==================== 工具 ====================

    public void giveSelectionTool(Player player) {
        ItemStack tool = new ItemStack(TOOL_MATERIAL);
        ItemMeta meta = tool.getItemMeta();
        meta.displayName(lang().component("selection.tool-name").decoration(TextDecoration.ITALIC, false));
        meta.lore(lang().components("selection.tool-lore").stream()
                .map(line -> line.decoration(TextDecoration.ITALIC, false)).toList());
        meta.getPersistentDataContainer().set(toolKey, PersistentDataType.BYTE, (byte) 1);
        tool.setItemMeta(meta);

        java.util.Map<Integer, ItemStack> leftover = player.getInventory().addItem(tool);
        leftover.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        lang().send(player, "selection.received");
    }

    public boolean isSelectionTool(ItemStack item) {
        if (item == null || item.getType() != TOOL_MATERIAL || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta.getPersistentDataContainer().has(toolKey, PersistentDataType.BYTE)) return true;
        // 兼容旧版工具
        if (!meta.hasCustomModelData() || meta.getCustomModelData() != LEGACY_CUSTOM_MODEL_DATA) return false;
        List<Component> lore = meta.lore();
        if (lore == null) return false;
        for (Component line : lore) {
            String plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(line);
            if (plain.contains(LEGACY_TOOL_MARK)) return true;
        }
        return false;
    }

    // ==================== 选点 ====================

    public void setFirstPoint(Player player, Location location) {
        PondSelection selection = playerSelections.computeIfAbsent(player.getUniqueId(), k -> new PondSelection());
        resetIfOtherWorld(player, selection, location);
        selection.setFirstPoint(location);
        lang().send(player, "selection.point1", "x", location.getBlockX(), "y", location.getBlockY(), "z", location.getBlockZ());
        onPointChanged(player, selection);
    }

    public void setSecondPoint(Player player, Location location) {
        PondSelection selection = playerSelections.computeIfAbsent(player.getUniqueId(), k -> new PondSelection());
        resetIfOtherWorld(player, selection, location);
        selection.setSecondPoint(location);
        lang().send(player, "selection.point2", "x", location.getBlockX(), "y", location.getBlockY(), "z", location.getBlockZ());
        onPointChanged(player, selection);
    }

    private void resetIfOtherWorld(Player player, PondSelection selection, Location location) {
        Location existing = selection.getFirstPoint() != null ? selection.getFirstPoint() : selection.getSecondPoint();
        if (existing != null && existing.getWorld() != null && !existing.getWorld().equals(location.getWorld())) {
            selection.setFirstPoint(null);
            selection.setSecondPoint(null);
            lang().send(player, "selection.world-changed");
        }
    }

    private void onPointChanged(Player player, PondSelection selection) {
        if (!selection.isComplete()) return;
        Location min = selection.getMinPoint();
        Location max = selection.getMaxPoint();
        lang().send(player, "selection.complete",
                "size", selection.getSize(),
                "dx", max.getBlockX() - min.getBlockX() + 1,
                "dy", max.getBlockY() - min.getBlockY() + 1,
                "dz", max.getBlockZ() - min.getBlockZ() + 1);
        renderBox(player, min.getWorld(), min.getBlockX(), min.getBlockY(), min.getBlockZ(),
                max.getBlockX(), max.getBlockY(), max.getBlockZ(), SELECTION_COLOR);
    }

    public PondSelection getSelection(Player player) {
        return playerSelections.get(player.getUniqueId());
    }

    public void clearSelection(Player player) {
        playerSelections.remove(player.getUniqueId());
        cancelParticleRender(player);
        lang().send(player, "selection.cleared");
    }

    /** 创建或修改区域后静默清除选区。 */
    public void discardSelection(Player player) {
        playerSelections.remove(player.getUniqueId());
        cancelParticleRender(player);
    }

    public Material getSelectionToolMaterial() {
        return TOOL_MATERIAL;
    }

    // ==================== 粒子边框 ====================

    /** 用粒子显示挂机池的边界 10 秒。 */
    public void showPondBounds(Player player, Pond pond) {
        renderBox(player, pond.getWorld(), pond.getMinX(), pond.getMinY(), pond.getMinZ(),
                pond.getMaxX(), pond.getMaxY(), pond.getMaxZ(), POND_COLOR);
    }

    private void renderBox(Player player, World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                           Color color) {
        cancelParticleRender(player);
        AtomicInteger frames = new AtomicInteger();
        activeRenderFrames.put(player.getUniqueId(), frames);
        Box box = new Box(world, minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1,
                new Particle.DustOptions(color, PARTICLE_SIZE));
        scheduleNextFrame(player, box, frames);
    }

    private record Box(World world, double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                       Particle.DustOptions dust) {
    }

    private void scheduleNextFrame(Player player, Box box, AtomicInteger frames) {
        if (!player.isOnline() || frames.incrementAndGet() > MAX_FRAMES) {
            activeRenderFrames.remove(player.getUniqueId(), frames);
            return;
        }
        if (box.world() != null && box.world().equals(player.getWorld())) {
            drawEdges(player, box);
        }
        plugin.getSchedulerManager().getAdapter().runAtEntityLater(player,
                () -> scheduleNextFrame(player, box, frames), RENDER_INTERVAL_TICKS);
    }

    private void drawEdges(Player player, Box b) {
        line(player, b, b.minX, b.minY, b.minZ, b.maxX, b.minY, b.minZ);
        line(player, b, b.maxX, b.minY, b.minZ, b.maxX, b.minY, b.maxZ);
        line(player, b, b.maxX, b.minY, b.maxZ, b.minX, b.minY, b.maxZ);
        line(player, b, b.minX, b.minY, b.maxZ, b.minX, b.minY, b.minZ);
        line(player, b, b.minX, b.maxY, b.minZ, b.maxX, b.maxY, b.minZ);
        line(player, b, b.maxX, b.maxY, b.minZ, b.maxX, b.maxY, b.maxZ);
        line(player, b, b.maxX, b.maxY, b.maxZ, b.minX, b.maxY, b.maxZ);
        line(player, b, b.minX, b.maxY, b.maxZ, b.minX, b.maxY, b.minZ);
        line(player, b, b.minX, b.minY, b.minZ, b.minX, b.maxY, b.minZ);
        line(player, b, b.maxX, b.minY, b.minZ, b.maxX, b.maxY, b.minZ);
        line(player, b, b.maxX, b.minY, b.maxZ, b.maxX, b.maxY, b.maxZ);
        line(player, b, b.minX, b.minY, b.maxZ, b.minX, b.maxY, b.maxZ);
    }

    private void line(Player player, Box box, double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double dz = z2 - z1;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length == 0) return;
        // 超大区域按比例放大步长，避免一次生成过多粒子
        double step = Math.max(PARTICLE_STEP, length / (MAX_EDGE_LENGTH / PARTICLE_STEP));
        int steps = Math.max(1, (int) (length / step));
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            player.spawnParticle(Particle.REDSTONE, x1 + dx * t, y1 + dy * t, z1 + dz * t, 1, 0, 0, 0, 0, box.dust());
        }
    }

    public void cancelParticleRender(Player player) {
        AtomicInteger previous = activeRenderFrames.remove(player.getUniqueId());
        if (previous != null) previous.set(MAX_FRAMES + 1);
    }
}
