package com.yiyunafkpond.reward.item;

import com.yiyunafkpond.YiyunAFKpond;
import com.yiyunafkpond.config.LanguageManager;
import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.pond.Pond;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public final class ItemRewardService {
    private static final long NOTICE_COOLDOWN_MS = 60_000L;

    private final YiyunAFKpond plugin;
    private final Random random;
    private final Map<String, Long> lastNotice = new ConcurrentHashMap<>();

    public ItemRewardService(YiyunAFKpond plugin) {
        this(plugin, null);
    }

    ItemRewardService(YiyunAFKpond plugin, Random random) {
        this.plugin = plugin;
        this.random = random;
    }

    private Random random() {
        return random != null ? random : ThreadLocalRandom.current();
    }

    /** 抽取结果，供 /yafk item test 反馈给管理员。 */
    public record Result(boolean granted, String itemName, int amount, String reason) {
    }

    /**
     * 按池配置进行一轮抽取。必须在玩家所在线程调用。
     *
     * @param granted 输出：成功发放的奖励提示，会和其他奖励合并成一行显示
     * @return 是否至少发放了一次
     */
    public boolean processScheduledRolls(Player player, PlayerData data, Pond pond, List<Component> granted) {
        if (!player.hasPermission("yiyunafkpond.reward.item")) return false;
        ItemRewardSettings settings = pond.getItemRewardSettings();
        int successful = 0;
        for (int roll = 0; roll < settings.getRolls(); roll++) {
            int maxDaily = settings.getMaxSuccessfulRollsDaily();
            if (maxDaily > 0 && data.getDailyItemRollsByPool(pond.getId()) >= maxDaily) {
                if (successful == 0) notifyLimit(player, "limit.items", pond, null, 0);
                break;
            }
            if (random().nextDouble() * 100.0 >= settings.getChance()) continue;
            Result result = grantSelectedReward(player, pond, settings);
            if (result.granted()) {
                data.addTodayItemRoll(pond.getId());
                successful++;
                granted.add(plugin.getLanguageManager().component("reward.item",
                        "item", LanguageManager.escape(result.itemName()), "amount", result.amount(),
                        "pool_name", pond.getName()));
            }
        }
        return successful > 0;
    }

    /** 兼容旧签名。 */
    public boolean processScheduledRolls(Player player, PlayerData data, Pond pond) {
        List<Component> granted = new ArrayList<>();
        boolean any = processScheduledRolls(player, data, pond, granted);
        if (!granted.isEmpty()) plugin.getUiManager().notifyRewards(player, granted);
        return any;
    }

    /** 管理员测试：忽略概率和每日次数，直接抽一次。 */
    public Result grantTestReward(Player player, Pond pond) {
        if (!player.hasPermission("yiyunafkpond.reward.item")) {
            return new Result(false, null, 0, "no-permission");
        }
        return grantSelectedReward(player, pond, pond.getItemRewardSettings());
    }

    private Result grantSelectedReward(Player player, Pond pond, ItemRewardSettings settings) {
        List<ItemRewardEntry> entries = List.copyOf(settings.getEntries());
        ItemRewardEntry entry = WeightedPicker.pick(entries, ItemRewardEntry::isEnabled,
                ItemRewardEntry::getWeight, random());
        if (entry == null) return new Result(false, null, 0, "empty");

        int amount = entry.getMinAmount();
        if (entry.getMaxAmount() > entry.getMinAmount()) {
            amount += random().nextInt(entry.getMaxAmount() - entry.getMinAmount() + 1);
        }

        ItemStack template = entry.getTemplate();
        String itemName = getDisplayName(template);
        PlayerInventory inventory = player.getInventory();
        if (settings.getOverflowPolicy() == ItemRewardSettings.OverflowPolicy.SKIP
                && !canFit(inventory, template, amount)) {
            notifyLimit(player, "reward.inventory-full", pond, itemName, amount);
            return new Result(false, itemName, amount, "inventory-full");
        }

        for (ItemStack stack : splitStacks(template, amount)) {
            Map<Integer, ItemStack> leftovers = inventory.addItem(stack);
            for (ItemStack leftover : leftovers.values()) {
                // skip 模式已预先检查空间；这里兜底防止其他插件同时改动背包导致物品丢失
                player.getWorld().dropItemNaturally(player.getLocation(), leftover);
            }
        }
        return new Result(true, itemName, amount, null);
    }

    /** 玩家退出时清理提示冷却记录。 */
    public void cleanup(UUID uuid) {
        String prefix = uuid + ":";
        lastNotice.keySet().removeIf(key -> key.startsWith(prefix));
    }

    /** "次数已用完""背包满了"这类提示同一种每分钟最多一次，物品奖励间隔很短时也不会刷屏。 */
    private void notifyLimit(Player player, String key, Pond pond, String itemName, int amount) {
        String cooldownKey = player.getUniqueId() + ":" + pond.getId() + ":" + key;
        long now = System.currentTimeMillis();
        Long last = lastNotice.get(cooldownKey);
        if (last != null && now - last < NOTICE_COOLDOWN_MS) return;
        lastNotice.put(cooldownKey, now);
        plugin.getUiManager().notify(player, plugin.getConfigManager().getSettings().limitChannel,
                plugin.getLanguageManager().component(key,
                        "pool_name", pond.getName(), "pool_id", pond.getId(),
                        "item", LanguageManager.escape(itemName == null ? "" : itemName), "amount", amount));
    }

    public static String getDisplayName(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            Component displayName = meta.displayName();
            if (displayName != null) {
                return PlainTextComponentSerializer.plainText().serialize(displayName);
            }
        }
        return item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    static List<ItemStack> splitStacks(ItemStack template, int amount) {
        List<ItemStack> result = new ArrayList<>();
        int maxStackSize = Math.max(1, template.getMaxStackSize());
        int remaining = amount;
        while (remaining > 0) {
            ItemStack stack = template.clone();
            int stackAmount = Math.min(maxStackSize, remaining);
            stack.setAmount(stackAmount);
            result.add(stack);
            remaining -= stackAmount;
        }
        return result;
    }

    static boolean canFit(PlayerInventory inventory, ItemStack template, int amount) {
        int capacity = 0;
        int maxStackSize = Math.max(1, template.getMaxStackSize());
        for (ItemStack current : inventory.getStorageContents()) {
            if (current == null || current.getType().isAir()) {
                capacity += maxStackSize;
            } else if (current.isSimilar(template)) {
                capacity += Math.max(0, current.getMaxStackSize() - current.getAmount());
            }
            if (capacity >= amount) return true;
        }
        return false;
    }
}
