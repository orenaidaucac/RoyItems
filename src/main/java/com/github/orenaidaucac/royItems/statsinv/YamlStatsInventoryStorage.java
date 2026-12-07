package com.github.orenaidaucac.royItems.statsinv;

import com.github.orenaidaucac.royItems.item.ItemBuilder;
import com.github.orenaidaucac.royItems.item.ItemPDCManager;
import com.github.orenaidaucac.royItems.item.ItemRegistry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Atomic UTF-8 YAML backend stored under {@code plugins/RoyItems/data/stats-inventories/<player_name>.yml}.
 * Players are authoritatively indexed by UUID and automatically renamed when their username changes.
 */
public class YamlStatsInventoryStorage implements StatsInventoryStorage {

    private final Path dataDir;
    private final ItemPDCManager pdcManager;
    private final ItemRegistry registry;
    private final ItemBuilder itemBuilder;
    private final Logger logger;

    private final Map<UUID, Path> uuidToFile = new ConcurrentHashMap<>();
    private final Map<String, UUID> lowerNameToUuid = new ConcurrentHashMap<>();
    private final Object fileIoLock = new Object();

    public YamlStatsInventoryStorage(Path dataDir, ItemPDCManager pdcManager, ItemRegistry registry,
                                     ItemBuilder itemBuilder, Logger logger) {
        this.dataDir = dataDir;
        this.pdcManager = pdcManager;
        this.registry = registry;
        this.itemBuilder = itemBuilder;
        this.logger = logger;
    }

    @Override
    public String getBackendName() {
        return "YAML";
    }

    @Override
    public void initialize() throws Exception {
        Files.createDirectories(dataDir);
        uuidToFile.clear();
        lowerNameToUuid.clear();

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dataDir, "*.yml")) {
            for (Path file : stream) {
                try {
                    String content = Files.readString(file, StandardCharsets.UTF_8);
                    YamlConfiguration cfg = new YamlConfiguration();
                    cfg.loadFromString(content);
                    String rawUuid = cfg.getString("uuid");
                    if (rawUuid == null || rawUuid.isBlank()) continue;
                    UUID uuid = UUID.fromString(rawUuid.trim());
                    String name = cfg.getString("player_name", file.getFileName().toString().replace(".yml", ""));
                    uuidToFile.put(uuid, file);
                    if (name != null && !name.isBlank()) {
                        lowerNameToUuid.put(name.toLowerCase(Locale.ROOT), uuid);
                    }
                } catch (Exception e) {
                    if (logger != null) {
                        logger.warning("[StatsInventories] Failed to index YAML file " + file.getFileName() + ": " + e.getMessage());
                    }
                }
            }
        }
    }

    @Override
    public void shutdown() {
        uuidToFile.clear();
        lowerNameToUuid.clear();
    }

    @Override
    public Map<String, StatsInventoryData> loadPlayer(UUID playerUuid, String currentPlayerName) throws Exception {
        Map<String, StatsInventoryData> result = new LinkedHashMap<>();
        if (playerUuid == null) return result;

        synchronized (fileIoLock) {
            Path file = resolvePlayerFile(playerUuid, currentPlayerName, true);
            if (file == null || !Files.exists(file)) return result;

            YamlConfiguration cfg = new YamlConfiguration();
            cfg.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
            String storedName = cfg.getString("player_name", currentPlayerName);
            if (currentPlayerName != null && !currentPlayerName.isBlank()) {
                lowerNameToUuid.put(currentPlayerName.toLowerCase(Locale.ROOT), playerUuid);
            }

            ConfigurationSection invRoot = cfg.getConfigurationSection("inventories");
            if (invRoot == null) return result;

            for (String invId : invRoot.getKeys(false)) {
                ConfigurationSection invSec = invRoot.getConfigurationSection(invId);
                if (invSec == null) continue;
                StatsInventoryData data = new StatsInventoryData(
                        playerUuid,
                        (currentPlayerName != null && !currentPlayerName.isBlank()) ? currentPlayerName : storedName,
                        invId
                );
                data.setDataVersion(invSec.getLong("data_version", 1L));
                data.setUpdatedAt(invSec.getLong("updated_at", System.currentTimeMillis()));
                for (Integer slot : invSec.getIntegerList("unlocked_slots")) {
                    if (slot != null) data.getUnlockedSlots().add(slot);
                }

                ConfigurationSection slotsSec = invSec.getConfigurationSection("slots");
                if (slotsSec != null) {
                    for (String slotKey : slotsSec.getKeys(false)) {
                        try {
                            int slot = Integer.parseInt(slotKey);
                            ConfigurationSection s = slotsSec.getConfigurationSection(slotKey);
                            if (s == null) continue;
                            StatsInventorySerialization.SlotRecord rec = new StatsInventorySerialization.SlotRecord();
                            rec.type = s.getString("type", "");
                            rec.id = s.getString("id", "");
                            rec.amount = s.getInt("amount", 1);
                            rec.data = s.getString("data", "");
                            ItemStack item = StatsInventorySerialization.decodeSlot(rec, registry, itemBuilder);
                            if (item != null && !item.getType().isAir()) {
                                data.getItems().put(slot, item);
                            }
                        } catch (NumberFormatException ignored) {}
                    }
                }
                data.setDirty(false);
                result.put(invId.toLowerCase(Locale.ROOT), data);
            }
        }
        return result;
    }

    @Override
    public boolean saveInventory(StatsInventoryData data) throws Exception {
        if (data == null || data.getPlayerUuid() == null) return false;
        synchronized (fileIoLock) {
            Files.createDirectories(dataDir);
            Path file = resolvePlayerFile(data.getPlayerUuid(), data.getPlayerName(), true);
            if (file == null) {
                String safeName = sanitizeFilename(data.getPlayerName(), data.getPlayerUuid());
                file = dataDir.resolve(safeName + ".yml");
                uuidToFile.put(data.getPlayerUuid(), file);
            }

            YamlConfiguration cfg = new YamlConfiguration();
            if (Files.exists(file)) {
                cfg.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
            }
            cfg.set("uuid", data.getPlayerUuid().toString());
            cfg.set("player_name", data.getPlayerName());
            if (data.getPlayerName() != null && !data.getPlayerName().isBlank()) {
                lowerNameToUuid.put(data.getPlayerName().toLowerCase(Locale.ROOT), data.getPlayerUuid());
            }

            String basePath = "inventories." + data.getInventoryId();
            long nextVer = data.getDataVersion() + 1L;
            cfg.set(basePath + ".data_version", nextVer);
            cfg.set(basePath + ".updated_at", data.getUpdatedAt());
            cfg.set(basePath + ".unlocked_slots", new ArrayList<>(data.snapshotUnlockedSlots()));
            cfg.set(basePath + ".slots", null);

            for (Map.Entry<Integer, ItemStack> entry : data.snapshotItems().entrySet()) {
                StatsInventorySerialization.SlotRecord rec = StatsInventorySerialization.encodeSlot(entry.getValue(), pdcManager);
                if (rec == null) continue;
                String slotPath = basePath + ".slots." + entry.getKey();
                cfg.set(slotPath + ".type", rec.type);
                cfg.set(slotPath + ".id", rec.id);
                cfg.set(slotPath + ".amount", rec.amount);
                cfg.set(slotPath + ".data", rec.data);
            }

            atomicWriteYaml(file, cfg.saveToString());
            data.setDataVersion(nextVer);
            data.setDirty(false);
            return true;
        }
    }

    @Override
    public List<StatsInventoryData> loadAllRecords() throws Exception {
        List<StatsInventoryData> all = new ArrayList<>();
        synchronized (fileIoLock) {
            for (UUID uuid : new ArrayList<>(uuidToFile.keySet())) {
                Map<String, StatsInventoryData> map = loadPlayer(uuid, null);
                all.addAll(map.values());
            }
        }
        return all;
    }

    @Override
    public UUID findUuidByName(String playerName) {
        if (playerName == null || playerName.isBlank()) return null;
        return lowerNameToUuid.get(playerName.trim().toLowerCase(Locale.ROOT));
    }

    private Path resolvePlayerFile(UUID uuid, String currentName, boolean renameIfChanged) {
        Path existing = uuidToFile.get(uuid);
        if (existing != null && Files.exists(existing) && renameIfChanged && currentName != null && !currentName.isBlank()) {
            String safeName = sanitizeFilename(currentName, uuid);
            Path desired = dataDir.resolve(safeName + ".yml");
            if (!desired.equals(existing) && !Files.exists(desired)) {
                try {
                    Files.move(existing, desired, StandardCopyOption.REPLACE_EXISTING);
                    uuidToFile.put(uuid, desired);
                    existing = desired;
                } catch (IOException ignored) {}
            }
        }
        return existing;
    }

    private static String sanitizeFilename(String name, UUID fallback) {
        if (name == null || name.isBlank()) return fallback.toString();
        String cleaned = name.replaceAll("[^a-zA-Z0-9._-]", "_");
        return cleaned.isBlank() ? fallback.toString() : cleaned;
    }

    private static void atomicWriteYaml(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
