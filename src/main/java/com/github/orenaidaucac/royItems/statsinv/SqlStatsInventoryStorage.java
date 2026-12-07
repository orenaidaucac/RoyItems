package com.github.orenaidaucac.royItems.statsinv;

import com.github.orenaidaucac.royItems.item.ItemBuilder;
import com.github.orenaidaucac.royItems.item.ItemPDCManager;
import com.github.orenaidaucac.royItems.item.ItemRegistry;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.configuration.ConfigurationSection;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;
import java.util.logging.Logger;

/**
 * HikariCP-backed SQLite & MySQL storage for {@code stats-inventories}
 * using table {@code royitems_statsinv} with optimistic locking ({@code data_version}).
 */
public class SqlStatsInventoryStorage implements StatsInventoryStorage {

    private static final String TABLE_NAME = "royitems_statsinv";

    private final boolean mysql;
    private final Path sqliteFile;
    private final ConfigurationSection mysqlConfig;
    private final ItemPDCManager pdcManager;
    private final ItemRegistry registry;
    private final ItemBuilder itemBuilder;
    private final Logger logger;

    private HikariDataSource dataSource;

    public SqlStatsInventoryStorage(boolean mysql, Path sqliteFile, ConfigurationSection mysqlConfig,
                                    ItemPDCManager pdcManager, ItemRegistry registry, ItemBuilder itemBuilder,
                                    Logger logger) {
        this.mysql = mysql;
        this.sqliteFile = sqliteFile;
        this.mysqlConfig = mysqlConfig;
        this.pdcManager = pdcManager;
        this.registry = registry;
        this.itemBuilder = itemBuilder;
        this.logger = logger;
    }

    @Override
    public String getBackendName() {
        return mysql ? "MYSQL" : "SQLITE";
    }

    @Override
    public void initialize() throws Exception {
        HikariConfig hc = new HikariConfig();
        hc.setPoolName("RoyItems-StatsInv-" + getBackendName());

        if (mysql) {
            String host = mysqlConfig != null ? mysqlConfig.getString("host", "localhost") : "localhost";
            int port = mysqlConfig != null ? mysqlConfig.getInt("port", 3306) : 3306;
            String db = mysqlConfig != null ? mysqlConfig.getString("database", "royitems") : "royitems";
            String user = mysqlConfig != null ? mysqlConfig.getString("username", "root") : "root";
            String pass = mysqlConfig != null ? mysqlConfig.getString("password", "") : "";
            boolean ssl = mysqlConfig != null && mysqlConfig.getBoolean("use-ssl", false);
            int poolSize = mysqlConfig != null ? Math.max(2, mysqlConfig.getInt("pool-size", 10)) : 10;
            long timeoutMs = mysqlConfig != null ? Math.max(2000L, mysqlConfig.getLong("connection-timeout-ms", 10_000L)) : 10_000L;

            hc.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + db
                    + "?useSSL=" + ssl + "&allowPublicKeyRetrieval=true&characterEncoding=utf8");
            hc.setUsername(user);
            hc.setPassword(pass);
            hc.setMaximumPoolSize(poolSize);
            hc.setConnectionTimeout(timeoutMs);
        } else {
            if (sqliteFile.getParent() != null) {
                Files.createDirectories(sqliteFile.getParent());
            }
            hc.setJdbcUrl("jdbc:sqlite:" + sqliteFile.toAbsolutePath());
            hc.setMaximumPoolSize(1);
            hc.setConnectionTestQuery("SELECT 1");
        }

        this.dataSource = new HikariDataSource(hc);
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            String payloadType = mysql ? "LONGTEXT" : "TEXT";
            st.execute("CREATE TABLE IF NOT EXISTS " + TABLE_NAME + " ("
                    + "uuid VARCHAR(36) NOT NULL,"
                    + "player_name VARCHAR(32) NOT NULL,"
                    + "inventory_id VARCHAR(64) NOT NULL,"
                    + "items_data " + payloadType + " NOT NULL,"
                    + "updated_at BIGINT NOT NULL,"
                    + "data_version BIGINT NOT NULL DEFAULT 1,"
                    + "PRIMARY KEY (uuid, inventory_id)"
                    + ")");
        }
    }

    @Override
    public void shutdown() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }

    @Override
    public Map<String, StatsInventoryData> loadPlayer(UUID playerUuid, String currentPlayerName) throws Exception {
        Map<String, StatsInventoryData> result = new LinkedHashMap<>();
        if (dataSource == null || playerUuid == null) return result;

        String sql = "SELECT player_name, inventory_id, items_data, updated_at, data_version FROM " + TABLE_NAME + " WHERE uuid = ?";
        boolean nameChanged = false;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, playerUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String storedName = rs.getString("player_name");
                    String invId = rs.getString("inventory_id");
                    String json = rs.getString("items_data");
                    long updatedAt = rs.getLong("updated_at");
                    long version = rs.getLong("data_version");

                    if (currentPlayerName != null && !currentPlayerName.isBlank()
                            && !currentPlayerName.equals(storedName)) {
                        nameChanged = true;
                    }

                    StatsInventoryData data = new StatsInventoryData(
                            playerUuid,
                            (currentPlayerName != null && !currentPlayerName.isBlank()) ? currentPlayerName : storedName,
                            invId
                    );
                    data.setUpdatedAt(updatedAt);
                    data.setDataVersion(version);
                    StatsInventorySerialization.applyJsonPayload(json, data, registry, itemBuilder);
                    result.put(invId.toLowerCase(Locale.ROOT), data);
                }
            }
            if (nameChanged) {
                try (PreparedStatement upd = conn.prepareStatement(
                        "UPDATE " + TABLE_NAME + " SET player_name = ? WHERE uuid = ?")) {
                    upd.setString(1, currentPlayerName);
                    upd.setString(2, playerUuid.toString());
                    upd.executeUpdate();
                }
            }
        }
        return result;
    }

    @Override
    public boolean saveInventory(StatsInventoryData data) throws Exception {
        if (dataSource == null || data == null || data.getPlayerUuid() == null) return false;
        String json = StatsInventorySerialization.toJsonPayload(data, pdcManager);
        long expectedVer = data.getDataVersion();
        long nextVer = expectedVer + 1L;

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Attempt optimistic update first
                String updSql = "UPDATE " + TABLE_NAME
                        + " SET player_name = ?, items_data = ?, updated_at = ?, data_version = ?"
                        + " WHERE uuid = ? AND inventory_id = ? AND data_version = ?";
                int updated;
                try (PreparedStatement ps = conn.prepareStatement(updSql)) {
                    ps.setString(1, data.getPlayerName());
                    ps.setString(2, json);
                    ps.setLong(3, data.getUpdatedAt());
                    ps.setLong(4, nextVer);
                    ps.setString(5, data.getPlayerUuid().toString());
                    ps.setString(6, data.getInventoryId());
                    ps.setLong(7, expectedVer);
                    updated = ps.executeUpdate();
                }

                if (updated == 0) {
                    // Check if row exists (conflict vs first insert)
                    String checkSql = "SELECT data_version FROM " + TABLE_NAME + " WHERE uuid = ? AND inventory_id = ?";
                    boolean exists = false;
                    try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                        ps.setString(1, data.getPlayerUuid().toString());
                        ps.setString(2, data.getInventoryId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) exists = true;
                        }
                    }

                    if (exists) {
                        if (logger != null) {
                            logger.warning("[StatsInventories] Optimistic lock version mismatch for "
                                    + data.getPlayerName() + " (" + data.getInventoryId() + "); skipping stale overwrite.");
                        }
                        conn.rollback();
                        return false;
                    }

                    String insSql = "INSERT INTO " + TABLE_NAME
                            + " (uuid, player_name, inventory_id, items_data, updated_at, data_version)"
                            + " VALUES (?, ?, ?, ?, ?, ?)";
                    try (PreparedStatement ps = conn.prepareStatement(insSql)) {
                        ps.setString(1, data.getPlayerUuid().toString());
                        ps.setString(2, data.getPlayerName());
                        ps.setString(3, data.getInventoryId());
                        ps.setString(4, json);
                        ps.setLong(5, data.getUpdatedAt());
                        ps.setLong(6, nextVer);
                        ps.executeUpdate();
                    }
                }

                conn.commit();
                data.setDataVersion(nextVer);
                data.setDirty(false);
                return true;
            } catch (Exception e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    @Override
    public List<StatsInventoryData> loadAllRecords() throws Exception {
        List<StatsInventoryData> all = new ArrayList<>();
        if (dataSource == null) return all;
        String sql = "SELECT uuid, player_name, inventory_id, items_data, updated_at, data_version FROM " + TABLE_NAME;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                UUID uuid = UUID.fromString(rs.getString("uuid"));
                String name = rs.getString("player_name");
                String invId = rs.getString("inventory_id");
                StatsInventoryData data = new StatsInventoryData(uuid, name, invId);
                data.setUpdatedAt(rs.getLong("updated_at"));
                data.setDataVersion(rs.getLong("data_version"));
                StatsInventorySerialization.applyJsonPayload(rs.getString("items_data"), data, registry, itemBuilder);
                all.add(data);
            }
        }
        return all;
    }

    @Override
    public UUID findUuidByName(String playerName) {
        if (dataSource == null || playerName == null || playerName.isBlank()) return null;
        String sql = "SELECT uuid FROM " + TABLE_NAME + " WHERE LOWER(player_name) = LOWER(?) LIMIT 1";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, playerName.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return UUID.fromString(rs.getString("uuid"));
            }
        } catch (Exception ignored) {}
        return null;
    }
}
