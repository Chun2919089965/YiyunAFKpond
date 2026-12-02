package com.yiyunafkpond.data.storage;

import com.yiyunafkpond.data.PlayerData;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 玩家数据的持久化后端。所有方法只会在 DataManager 的单一存储线程上调用，
 * 实现类不需要考虑并发。
 */
public interface PlayerStorage {

    /** yaml / sqlite / mysql */
    String type();

    /** @return 玩家数据；不存在返回 null */
    PlayerData load(UUID uuid) throws Exception;

    /** 保存一份快照（完整覆盖该玩家的数据）。 */
    void save(PlayerData snapshot) throws Exception;

    /** 删除该玩家的全部数据。 */
    void delete(UUID uuid) throws Exception;

    /** 全服汇总统计。 */
    GlobalStats aggregate() throws Exception;

    /** 清理早于 cutoff 的每日数据。 */
    void cleanupBefore(LocalDate cutoff) throws Exception;

    void close();

    record GlobalStats(int players, long afkMillis, long exp, double money, long points) {
    }
}
