package com.yiyunafkpond.data.storage;

import com.yiyunafkpond.data.PlayerData;
import com.yiyunafkpond.libs.LibraryLoader;
import com.yiyunafkpond.util.DailyClock;
import org.bukkit.configuration.ConfigurationSection;

import java.io.File;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * SQLite / MySQL（兼容 MariaDB）存储。
 * <p>
 * 只在 DataManager 的存储线程上使用，所以单连接模式下也不会出现并发写入；
 * 每个玩家的四张表在同一个事务里写完，要么全部成功，要么全部回滚。
 */
public final class SqlPlayerStorage implements PlayerStorage {
    private final Logger logger;
    private final boolean mysql;
    private final String prefix;
    private final String jdbcUrl;
    private final Properties credentials;
    private final ConfigurationSection poolConfig;

    private Object dataSource;
    private Connection connection;

    public SqlPlayerStorage(boolean mysql, ConfigurationSection storage, File dataFolder, Logger logger) throws Exception {
        this.logger = logger;
        this.mysql = mysql;
        this.prefix = sanitizePrefix(storage.getString("table-prefix", "yiyunafkpond_"));
        this.credentials = new Properties();

        if (mysql) {
            String host = storage.getString("mysql.host", "localhost");
            int port = storage.getInt("mysql.port", 3306);
            String database = storage.getString("mysql.database", "yiyunafkpond");
            boolean ssl = storage.getBoolean("mysql.use-ssl", false);
            this.jdbcUrl = "jdbc:mysql://" + host + ":" + port + "/" + database
                    + "?useSSL=" + ssl
                    + "&allowPublicKeyRetrieval=true"
                    + "&characterEncoding=UTF-8"
                    + "&serverTimezone=" + ZoneId.systemDefault().getId();
            credentials.setProperty("user", storage.getString("mysql.username", "root"));
            credentials.setProperty("password", storage.getString("mysql.password", ""));
            this.poolConfig = storage.getConfigurationSection("mysql.pool");
        } else {
            this.jdbcUrl = "jdbc:sqlite:" + new File(dataFolder, "data.db").getAbsolutePath();
            this.poolConfig = null;
        }

        connect();
        try (Connection conn = borrow()) {
            createTables(conn);
        }
    }

    @Override
    public String type() {
        return mysql ? "mysql" : "sqlite";
    }

    // ==================== 连接 ====================

    private void connect() throws Exception {
        if (mysql && poolConfig != null && poolConfig.getBoolean("enabled", true) && LibraryLoader.isHikariCPAvailable()) {
            try {
                dataSource = createHikari();
                logger.info("MySQL 已连接（HikariCP 连接池）");
                return;
            } catch (Exception e) {
                logger.warning("HikariCP 初始化失败，改用单连接: " + e.getMessage());
            }
        }
        connection = openDirect();
        if (!mysql) {
            try (Statement stmt = connection.createStatement()) {
                stmt.executeUpdate("PRAGMA journal_mode=WAL");
                stmt.executeUpdate("PRAGMA busy_timeout=5000");
                stmt.executeUpdate("PRAGMA synchronous=NORMAL");
            }
        }
        logger.info((mysql ? "MySQL" : "SQLite") + " 已连接");
    }

    private Connection openDirect() throws Exception {
        return LibraryLoader.connect(mysql ? "com.mysql.cj.jdbc.Driver" : "org.sqlite.JDBC", jdbcUrl, credentials);
    }

    private Object createHikari() throws Exception {
        ClassLoader loader = LibraryLoader.getHikariClassLoader();
        Class<?> configClass = Class.forName("com.zaxxer.hikari.HikariConfig", true, loader);
        Class<?> sourceClass = Class.forName("com.zaxxer.hikari.HikariDataSource", true, loader);
        Object config = configClass.getDeclaredConstructor().newInstance();
        invoke(configClass, config, "setJdbcUrl", String.class, jdbcUrl);
        invoke(configClass, config, "setUsername", String.class, credentials.getProperty("user"));
        invoke(configClass, config, "setPassword", String.class, credentials.getProperty("password"));
        invoke(configClass, config, "setDriverClassName", String.class, "com.mysql.cj.jdbc.Driver");
        invoke(configClass, config, "setPoolName", String.class, "YiyunAFKpond-Pool");
        invoke(configClass, config, "setMaximumPoolSize", int.class, Math.max(1, poolConfig.getInt("max-size", 10)));
        invoke(configClass, config, "setMinimumIdle", int.class, Math.max(0, poolConfig.getInt("min-idle", 2)));
        invoke(configClass, config, "setConnectionTimeout", long.class, poolConfig.getLong("connection-timeout", 30000L));
        invoke(configClass, config, "setIdleTimeout", long.class, poolConfig.getLong("idle-timeout", 600000L));
        invoke(configClass, config, "setMaxLifetime", long.class, poolConfig.getLong("max-lifetime", 1800000L));

        ClassLoader original = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(loader);
            return sourceClass.getConstructor(configClass).newInstance(config);
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
    }

    private static void invoke(Class<?> type, Object target, String name, Class<?> param, Object value) throws Exception {
        Method method = type.getMethod(name, param);
        method.invoke(target, value);
    }

    /** 取得一个连接。连接池模式下用完需要关闭；单连接模式下返回不会被关闭的包装。 */
    private Connection borrow() throws SQLException {
        if (dataSource != null) {
            try {
                return (Connection) dataSource.getClass().getMethod("getConnection").invoke(dataSource);
            } catch (Exception e) {
                throw new SQLException("无法从连接池获取连接: " + e.getMessage(), e);
            }
        }
        try {
            if (connection == null || connection.isClosed() || !connection.isValid(5)) {
                if (connection != null) {
                    try {
                        connection.close();
                    } catch (SQLException ignored) {
                    }
                }
                logger.info("数据库连接已失效，正在重新连接...");
                connection = openDirect();
            }
        } catch (SQLException e) {
            throw e;
        } catch (Exception e) {
            throw new SQLException("数据库重新连接失败: " + e.getMessage(), e);
        }
        return new NonClosingConnection(connection).proxy();
    }

    // ==================== 表结构 ====================

    private void createTables(Connection conn) throws SQLException {
        String money = mysql ? "DECIMAL(16,2)" : "REAL";
        String table = mysql ? " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4" : "";
        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("CREATE TABLE IF NOT EXISTS `" + prefix + "player` ("
                    + "`uuid` CHAR(36) NOT NULL PRIMARY KEY, "
                    + "`name` VARCHAR(16) NOT NULL, "
                    + "`total_afk_time` BIGINT NOT NULL DEFAULT 0, "
                    + "`total_xp_gained` BIGINT NOT NULL DEFAULT 0, "
                    + "`total_money_gained` " + money + " NOT NULL DEFAULT 0, "
                    + "`total_point_gained` INT NOT NULL DEFAULT 0, "
                    + "`last_reset` DATE NOT NULL, "
                    + "`created_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "`updated_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP"
                    + (mysql ? " ON UPDATE CURRENT_TIMESTAMP" : "") + ")" + table);
            stmt.executeUpdate("CREATE TABLE IF NOT EXISTS `" + prefix + "player_daily` ("
                    + "`uuid` CHAR(36) NOT NULL, "
                    + "`pond_id` VARCHAR(64) NOT NULL, "
                    + "`daily_date` DATE NOT NULL, "
                    + "`daily_exp` BIGINT NOT NULL DEFAULT 0, "
                    + "`daily_money` " + money + " NOT NULL DEFAULT 0, "
                    + "`daily_point` INT NOT NULL DEFAULT 0, "
                    + "`afk_time` BIGINT NOT NULL DEFAULT 0, "
                    + "PRIMARY KEY (`uuid`, `pond_id`, `daily_date`))" + table);
            stmt.executeUpdate("CREATE TABLE IF NOT EXISTS `" + prefix + "player_pond_stats` ("
                    + "`uuid` CHAR(36) NOT NULL, "
                    + "`pond_id` VARCHAR(64) NOT NULL, "
                    + "`total_afk_time` BIGINT NOT NULL DEFAULT 0, "
                    + "PRIMARY KEY (`uuid`, `pond_id`))" + table);
            stmt.executeUpdate("CREATE TABLE IF NOT EXISTS `" + prefix + "player_item_daily` ("
                    + "`uuid` CHAR(36) NOT NULL, "
                    + "`pond_id` VARCHAR(64) NOT NULL, "
                    + "`daily_date` DATE NOT NULL, "
                    + "`successful_rolls` INT NOT NULL DEFAULT 0, "
                    + "PRIMARY KEY (`uuid`, `pond_id`, `daily_date`))" + table);
        }
        createIndex(conn, "player_daily", "idx_daily_date", "daily_date");
        createIndex(conn, "player_item_daily", "idx_item_daily_date", "daily_date");
    }

    private void createIndex(Connection conn, String table, String index, String column) throws SQLException {
        String tableName = prefix + table;
        String indexName = prefix + index;
        if (mysql) {
            try (PreparedStatement check = conn.prepareStatement("SELECT COUNT(*) FROM information_schema.statistics "
                    + "WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ?")) {
                check.setString(1, tableName);
                check.setString(2, indexName);
                try (ResultSet rs = check.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) return;
                }
            }
            try (Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("CREATE INDEX `" + indexName + "` ON `" + tableName + "` (`" + column + "`)");
            }
        } else {
            try (Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("CREATE INDEX IF NOT EXISTS `" + indexName + "` ON `" + tableName + "` (`" + column + "`)");
            }
        }
    }

    // ==================== 读写 ====================

    @Override
    public PlayerData load(UUID uuid) throws SQLException {
        String id = uuid.toString();
        try (Connection conn = borrow()) {
            PlayerData data;
            try (PreparedStatement ps = conn.prepareStatement("SELECT name, total_afk_time, total_xp_gained, "
                    + "total_money_gained, total_point_gained, last_reset FROM `" + prefix + "player` WHERE uuid = ?")) {
                ps.setString(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    data = new PlayerData(uuid, rs.getString("name"));
                    data.setTotalAfkTime(rs.getLong("total_afk_time"));
                    data.setTotalXpGained(rs.getLong("total_xp_gained"));
                    data.setTotalMoneyGained(rs.getDouble("total_money_gained"));
                    data.setTotalPointGained(rs.getInt("total_point_gained"));
                    java.sql.Date lastReset = rs.getDate("last_reset");
                    data.setLastResetDay(lastReset == null ? null : lastReset.toLocalDate());
                }
            }

            LocalDate today = DailyClock.today();
            java.sql.Date todaySql = java.sql.Date.valueOf(today);
            if (today.equals(data.getLastResetDay())) {
                try (PreparedStatement ps = conn.prepareStatement("SELECT pond_id, daily_exp, daily_money, daily_point, afk_time "
                        + "FROM `" + prefix + "player_daily` WHERE uuid = ? AND daily_date = ?")) {
                    ps.setString(1, id);
                    ps.setDate(2, todaySql);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String pondId = rs.getString("pond_id");
                            data.setPoolTodayExp(pondId, rs.getLong("daily_exp"));
                            data.setPoolTodayMoney(pondId, rs.getDouble("daily_money"));
                            data.setPoolTodayPoint(pondId, rs.getInt("daily_point"));
                            data.setPoolTodayAfkTime(pondId, rs.getLong("afk_time"));
                        }
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement("SELECT pond_id, successful_rolls FROM `"
                        + prefix + "player_item_daily` WHERE uuid = ? AND daily_date = ?")) {
                    ps.setString(1, id);
                    ps.setDate(2, todaySql);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            data.setPoolTodayItemRolls(rs.getString("pond_id"), rs.getInt("successful_rolls"));
                        }
                    }
                }
                data.recalculateTodayTotals();
            }

            try (PreparedStatement ps = conn.prepareStatement("SELECT pond_id, total_afk_time FROM `"
                    + prefix + "player_pond_stats` WHERE uuid = ?")) {
                ps.setString(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        data.setPondAfkTime(rs.getString("pond_id"), rs.getLong("total_afk_time"));
                    }
                }
            }
            data.checkAndResetDailyData();
            return data;
        }
    }

    @Override
    public void save(PlayerData data) throws SQLException {
        String id = data.getUuid().toString();
        java.sql.Date day = java.sql.Date.valueOf(data.getLastResetDay());
        try (Connection conn = borrow()) {
            boolean autoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                upsertPlayer(conn, data, id, day);
                replaceRows(conn, "player_daily", id, day);
                if (!data.getPoolTodayExp().isEmpty() || !data.getPoolTodayMoney().isEmpty()
                        || !data.getPoolTodayPoint().isEmpty() || !data.getPoolTodayAfkTime().isEmpty()) {
                    java.util.Set<String> ponds = new java.util.HashSet<>();
                    ponds.addAll(data.getPoolTodayExp().keySet());
                    ponds.addAll(data.getPoolTodayMoney().keySet());
                    ponds.addAll(data.getPoolTodayPoint().keySet());
                    ponds.addAll(data.getPoolTodayAfkTime().keySet());
                    try (PreparedStatement ps = conn.prepareStatement("INSERT INTO `" + prefix + "player_daily` "
                            + "(uuid, pond_id, daily_date, daily_exp, daily_money, daily_point, afk_time) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                        for (String pondId : ponds) {
                            ps.setString(1, id);
                            ps.setString(2, pondId);
                            ps.setDate(3, day);
                            ps.setLong(4, data.getDailyExpByPool(pondId));
                            ps.setDouble(5, data.getDailyMoneyByPool(pondId));
                            ps.setInt(6, data.getDailyPointByPool(pondId));
                            ps.setLong(7, data.getDailyAfkTimeByPool(pondId));
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }

                replaceRows(conn, "player_item_daily", id, day);
                Map<String, Integer> rolls = data.getPoolTodayItemRolls();
                if (!rolls.isEmpty()) {
                    try (PreparedStatement ps = conn.prepareStatement("INSERT INTO `" + prefix + "player_item_daily` "
                            + "(uuid, pond_id, daily_date, successful_rolls) VALUES (?, ?, ?, ?)")) {
                        for (Map.Entry<String, Integer> entry : rolls.entrySet()) {
                            ps.setString(1, id);
                            ps.setString(2, entry.getKey());
                            ps.setDate(3, day);
                            ps.setInt(4, entry.getValue());
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }

                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM `" + prefix + "player_pond_stats` WHERE uuid = ?")) {
                    ps.setString(1, id);
                    ps.executeUpdate();
                }
                Map<String, Long> afkTimes = data.getPondAfkTimes();
                if (!afkTimes.isEmpty()) {
                    try (PreparedStatement ps = conn.prepareStatement("INSERT INTO `" + prefix + "player_pond_stats` "
                            + "(uuid, pond_id, total_afk_time) VALUES (?, ?, ?)")) {
                        for (Map.Entry<String, Long> entry : afkTimes.entrySet()) {
                            ps.setString(1, id);
                            ps.setString(2, entry.getKey());
                            ps.setLong(3, entry.getValue());
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }
                conn.commit();
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollback) {
                    logger.warning("回滚失败: " + rollback.getMessage());
                }
                throw e;
            } finally {
                try {
                    conn.setAutoCommit(autoCommit);
                } catch (SQLException ignored) {
                }
            }
        }
    }

    private void upsertPlayer(Connection conn, PlayerData data, String id, java.sql.Date day) throws SQLException {
        String sql = mysql
                ? "INSERT INTO `" + prefix + "player` (uuid, name, total_afk_time, total_xp_gained, total_money_gained, "
                + "total_point_gained, last_reset) VALUES (?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE "
                + "name = VALUES(name), total_afk_time = VALUES(total_afk_time), total_xp_gained = VALUES(total_xp_gained), "
                + "total_money_gained = VALUES(total_money_gained), total_point_gained = VALUES(total_point_gained), "
                + "last_reset = VALUES(last_reset)"
                : "INSERT INTO `" + prefix + "player` (uuid, name, total_afk_time, total_xp_gained, total_money_gained, "
                + "total_point_gained, last_reset) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT(uuid) DO UPDATE SET "
                + "name = excluded.name, total_afk_time = excluded.total_afk_time, total_xp_gained = excluded.total_xp_gained, "
                + "total_money_gained = excluded.total_money_gained, total_point_gained = excluded.total_point_gained, "
                + "last_reset = excluded.last_reset";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            String name = data.getName() == null ? "Unknown" : data.getName();
            ps.setString(1, id);
            ps.setString(2, name.length() > 16 ? name.substring(0, 16) : name);
            ps.setLong(3, data.getTotalAfkTime());
            ps.setLong(4, data.getTotalXpGained());
            ps.setDouble(5, data.getTotalMoneyGained());
            ps.setInt(6, data.getTotalPointGained());
            ps.setDate(7, day);
            ps.executeUpdate();
        }
    }

    private void replaceRows(Connection conn, String table, String id, java.sql.Date day) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM `" + prefix + table + "` WHERE uuid = ? AND daily_date = ?")) {
            ps.setString(1, id);
            ps.setDate(2, day);
            ps.executeUpdate();
        }
    }

    @Override
    public void delete(UUID uuid) throws SQLException {
        try (Connection conn = borrow()) {
            boolean autoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                for (String table : new String[]{"player_daily", "player_item_daily", "player_pond_stats", "player"}) {
                    try (PreparedStatement ps = conn.prepareStatement("DELETE FROM `" + prefix + table + "` WHERE uuid = ?")) {
                        ps.setString(1, uuid.toString());
                        ps.executeUpdate();
                    }
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(autoCommit);
            }
        }
    }

    @Override
    public GlobalStats aggregate() throws SQLException {
        try (Connection conn = borrow();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*), COALESCE(SUM(total_afk_time), 0), "
                     + "COALESCE(SUM(total_xp_gained), 0), COALESCE(SUM(total_money_gained), 0), "
                     + "COALESCE(SUM(total_point_gained), 0) FROM `" + prefix + "player`")) {
            if (!rs.next()) return new GlobalStats(0, 0, 0, 0, 0);
            return new GlobalStats(rs.getInt(1), rs.getLong(2), rs.getLong(3), rs.getDouble(4), rs.getLong(5));
        }
    }

    @Override
    public void cleanupBefore(LocalDate cutoff) throws SQLException {
        try (Connection conn = borrow()) {
            java.sql.Date date = java.sql.Date.valueOf(cutoff);
            int removed = 0;
            for (String table : new String[]{"player_daily", "player_item_daily"}) {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM `" + prefix + table + "` WHERE daily_date < ?")) {
                    ps.setDate(1, date);
                    removed += ps.executeUpdate();
                }
            }
            if (removed > 0) {
                logger.info("已清理 " + removed + " 条 " + cutoff + " 之前的每日数据");
            }
        }
    }

    @Override
    public void close() {
        if (dataSource != null) {
            try {
                dataSource.getClass().getMethod("close").invoke(dataSource);
            } catch (Exception e) {
                logger.warning("关闭连接池失败: " + e.getMessage());
            }
            dataSource = null;
        }
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
            }
            connection = null;
        }
    }

    private static String sanitizePrefix(String prefix) {
        if (prefix == null) return "yiyunafkpond_";
        String sanitized = prefix.replaceAll("[^a-zA-Z0-9_]", "");
        if (sanitized.isEmpty()) return "yiyunafkpond_";
        return sanitized.endsWith("_") ? sanitized : sanitized + "_";
    }

    /** 单连接模式下让 try-with-resources 不真正关闭共享连接。 */
    private record NonClosingConnection(Connection delegate) {
        Connection proxy() {
            return (Connection) java.lang.reflect.Proxy.newProxyInstance(
                    Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        if ("close".equals(method.getName())) return null;
                        try {
                            return method.invoke(delegate, args);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
        }
    }
}
