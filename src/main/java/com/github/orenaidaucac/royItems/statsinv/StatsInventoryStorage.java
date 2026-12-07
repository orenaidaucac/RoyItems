package com.github.orenaidaucac.royItems.statsinv;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persistence contract for {@code stats-inventories} supporting YAML, SQLite, and MySQL.
 */
public interface StatsInventoryStorage {

    String getBackendName();

    void initialize() throws Exception;

    void shutdown();

    /**
     * Loads all virtual inventories for a player keyed by lowercase {@code inventoryId}.
     */
    Map<String, StatsInventoryData> loadPlayer(UUID playerUuid, String currentPlayerName) throws Exception;

    /**
     * Persists a single player's virtual inventory atomically.
     *
     * @return true if saved cleanly (or optimistic lock succeeded), false on conflict/failure
     */
    boolean saveInventory(StatsInventoryData data) throws Exception;

    /**
     * Exports all stored records for backend-to-backend migration.
     */
    List<StatsInventoryData> loadAllRecords() throws Exception;

    /**
     * Looks up a player UUID by last known username (for offline admin commands).
     */
    UUID findUuidByName(String playerName);
}
