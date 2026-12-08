package com.github.orenaidaucac.royItems.pet;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persists {@link PlayerPetSettings} using the same backend mode
 * ({@code YAML}, {@code SQLITE}, or {@code MYSQL}) configured for {@code stats-inventories}.
 */
public class PetSettingsStorage {

    private static final String TABLE_NAME = "royitems_pet_settings";
    private static final Gson GSON = new Gson();
    private static final Type LIST_TYPE = new TypeToken<List<String>>() {}.getType();
    private static final Type MAP_TYPE = new TypeToken<Map<String, String>>() {}.getType();

    private final String backendType;
    private final Path yamlDir;
    private final Path sqliteFile;
    private final ConfigurationSection mysqlConfig;
    private final Logger logger;

    private HikariDataSource dataSource;

    public PetSettingsStorage(String backendType,
                              Path dataDir,
                              ConfigurationSection mysqlConfig,
                              Logger logger) {
        this.backendType = backendType != null ? backendType.trim().toUpperCase(Locale.ROOT) : "YAML";
        this.yamlDir = dataDir.resolve("stats-inventories-data").resolve("pet-settings");
        this.sqliteFile = dataDir.resolve("stats-inventories.db");
        this.mysqlConfig = mysqlConfig;
        this.logger = logger;
    }

    public void initialize() {
        try {
            if ("SQLITE".equals(backendType) || "MYSQL".equals(backendType)) {
                HikariConfig hc = new HikariConfig();
                if ("MYSQL".equals(backendType) && mysqlConfig != null) {
                    String host = mysqlConfig.getString("host", "localhost");
                    int port = mysqlConfig.getInt("port", 3306);
                    String db = mysqlConfig.getString("database", "royitems");
                    boolean useSsl = mysqlConfig.getBoolean("use-ssl", false);
                    hc.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + db + "?useSSL=" + useSsl + "&autoReconnect=true");
                    hc.setUsername(mysqlConfig.getString("username", "root"));
                    hc.setPassword(mysqlConfig.getString("password", ""));
                    hc.setMaximumPoolSize(Math.max(2, mysqlConfig.getInt("pool-size", 5)));
                } else {
                    Files.createDirectories(sqliteFile.getParent());
                    hc.setJdbcUrl("jdbc:sqlite:" + sqliteFile.toAbsolutePath());
                    hc.setMaximumPoolSize(1);
                }
                hc.setPoolName("RoyItems-PetSettings");
                this.dataSource = new HikariDataSource(hc);
                try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                    st.executeUpdate("CREATE TABLE IF NOT EXISTS " + TABLE_NAME + " ("
                            + "uuid VARCHAR(36) PRIMARY KEY,"
                            + "scale DOUBLE NOT NULL,"
                            + "animation VARCHAR(64) NOT NULL,"
                            + "show_own BOOLEAN NOT NULL,"
                            + "show_others BOOLEAN NOT NULL,"
                            + "show_names BOOLEAN NOT NULL,"
                            + "shoulder_side VARCHAR(16) NOT NULL,"
                            + "hide_combat BOOLEAN NOT NULL,"
                            + "perf_mode BOOLEAN NOT NULL,"
                            + "selected_pets TEXT,"
                            + "pet_skins TEXT"
                            + ")");
                }
            } else {
                Files.createDirectories(yamlDir);
            }
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed initializing PetSettingsStorage (" + backendType + "), falling back to YAML.", e);
            if (this.dataSource != null) {
                this.dataSource.close();
                this.dataSource = null;
            }
            try {
                Files.createDirectories(yamlDir);
            } catch (IOException ignored) {}
        }
    }

    public PlayerPetSettings load(UUID uuid, PetCosmeticConfig cfg) {
        PlayerPetSettings s = new PlayerPetSettings(uuid, cfg);
        if (uuid == null) return s;

        if (dataSource != null) {
            String sql = "SELECT * FROM " + TABLE_NAME + " WHERE uuid = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        s.setScale(rs.getDouble("scale"), cfg);
                        s.setAnimation(rs.getString("animation"));
                        s.setShowOwnPets(rs.getBoolean("show_own"));
                        s.setShowOthersPets(rs.getBoolean("show_others"));
                        s.setShowPetNames(rs.getBoolean("show_names"));
                        try {
                            s.setShoulderSide(PlayerPetSettings.ShoulderSide.valueOf(rs.getString("shoulder_side")));
                        } catch (IllegalArgumentException ignored) {}
                        s.setHideInCombat(rs.getBoolean("hide_combat"));
                        s.setPerformanceMode(rs.getBoolean("perf_mode"));
                        List<String> sel = GSON.fromJson(rs.getString("selected_pets"), LIST_TYPE);
                        if (sel != null) s.getSelectedPetIds().addAll(sel);
                        Map<String, String> skins = GSON.fromJson(rs.getString("pet_skins"), MAP_TYPE);
                        if (skins != null) s.getPetSkins().putAll(skins);
                    }
                }
            } catch (Exception e) {
                logger.log(Level.WARNING, "Failed loading pet settings from SQL for " + uuid, e);
            }
            s.clampToConfig(cfg);
            return s;
        }

        Path file = yamlDir.resolve(uuid + ".yml");
        if (Files.exists(file)) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
            if (yaml.contains("scale")) s.setScale(yaml.getDouble("scale"), cfg);
            if (yaml.contains("animation")) s.setAnimation(yaml.getString("animation"));
            if (yaml.contains("show-own")) s.setShowOwnPets(yaml.getBoolean("show-own"));
            if (yaml.contains("show-others")) s.setShowOthersPets(yaml.getBoolean("show-others"));
            if (yaml.contains("show-names")) s.setShowPetNames(yaml.getBoolean("show-names"));
            if (yaml.contains("shoulder-side")) {
                try {
                    s.setShoulderSide(PlayerPetSettings.ShoulderSide.valueOf(yaml.getString("shoulder-side", "RIGHT")));
                } catch (IllegalArgumentException ignored) {}
            }
            if (yaml.contains("hide-in-combat")) s.setHideInCombat(yaml.getBoolean("hide-in-combat"));
            if (yaml.contains("performance-mode")) s.setPerformanceMode(yaml.getBoolean("performance-mode"));
            s.getSelectedPetIds().addAll(yaml.getStringList("selected-pets"));
            ConfigurationSection skinSec = yaml.getConfigurationSection("pet-skins");
            if (skinSec != null) {
                for (String key : skinSec.getKeys(false)) {
                    s.getPetSkins().put(key.toLowerCase(Locale.ROOT), skinSec.getString(key));
                }
            }
        }
        s.clampToConfig(cfg);
        return s;
    }

    public void save(PlayerPetSettings s) {
        if (s == null || s.getPlayerUuid() == null) return;
        if (dataSource != null) {
            String sql = "MYSQL".equals(backendType)
                    ? "INSERT INTO " + TABLE_NAME + " (uuid, scale, animation, show_own, show_others, show_names, shoulder_side, hide_combat, perf_mode, selected_pets, pet_skins) "
                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE "
                    + "scale=VALUES(scale), animation=VALUES(animation), show_own=VALUES(show_own), show_others=VALUES(show_others), "
                    + "show_names=VALUES(show_names), shoulder_side=VALUES(shoulder_side), hide_combat=VALUES(hide_combat), "
                    + "perf_mode=VALUES(perf_mode), selected_pets=VALUES(selected_pets), pet_skins=VALUES(pet_skins)"
                    : "INSERT INTO " + TABLE_NAME + " (uuid, scale, animation, show_own, show_others, show_names, shoulder_side, hide_combat, perf_mode, selected_pets, pet_skins) "
                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(uuid) DO UPDATE SET "
                    + "scale=excluded.scale, animation=excluded.animation, show_own=excluded.show_own, show_others=excluded.show_others, "
                    + "show_names=excluded.show_names, shoulder_side=excluded.shoulder_side, hide_combat=excluded.hide_combat, "
                    + "perf_mode=excluded.perf_mode, selected_pets=excluded.selected_pets, pet_skins=excluded.pet_skins";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, s.getPlayerUuid().toString());
                ps.setDouble(2, s.getScale());
                ps.setString(3, s.getAnimation());
                ps.setBoolean(4, s.isShowOwnPets());
                ps.setBoolean(5, s.isShowOthersPets());
                ps.setBoolean(6, s.isShowPetNames());
                ps.setString(7, s.getShoulderSide().name());
                ps.setBoolean(8, s.isHideInCombat());
                ps.setBoolean(9, s.isPerformanceMode());
                ps.setString(10, GSON.toJson(s.getSelectedPetIds()));
                ps.setString(11, GSON.toJson(s.getPetSkins()));
                ps.executeUpdate();
            } catch (Exception e) {
                logger.log(Level.WARNING, "Failed saving pet settings to SQL for " + s.getPlayerUuid(), e);
            }
            return;
        }

        try {
            Files.createDirectories(yamlDir);
            Path file = yamlDir.resolve(s.getPlayerUuid() + ".yml");
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.set("scale", s.getScale());
            yaml.set("animation", s.getAnimation());
            yaml.set("show-own", s.isShowOwnPets());
            yaml.set("show-others", s.isShowOthersPets());
            yaml.set("show-names", s.isShowPetNames());
            yaml.set("shoulder-side", s.getShoulderSide().name());
            yaml.set("hide-in-combat", s.isHideInCombat());
            yaml.set("performance-mode", s.isPerformanceMode());
            yaml.set("selected-pets", new ArrayList<>(s.getSelectedPetIds()));
            for (Map.Entry<String, String> entry : s.getPetSkins().entrySet()) {
                yaml.set("pet-skins." + entry.getKey(), entry.getValue());
            }
            yaml.save(file.toFile());
        } catch (IOException e) {
            logger.log(Level.WARNING, "Failed saving pet settings YAML for " + s.getPlayerUuid(), e);
        }
    }

    public void shutdown() {
        if (dataSource != null) {
            dataSource.close();
            dataSource = null;
        }
    }
}
