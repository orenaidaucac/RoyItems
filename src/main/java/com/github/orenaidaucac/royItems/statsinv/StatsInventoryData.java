package com.github.orenaidaucac.royItems.statsinv;

import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single authoritative in-memory state for a {@code (playerUuid, inventoryId)} virtual bag.
 */
public class StatsInventoryData {

    private final UUID playerUuid;
    private volatile String playerName;
    private final String inventoryId;
    private final Map<Integer, ItemStack> items = new ConcurrentHashMap<>();
    private final Set<Integer> unlockedSlots = ConcurrentHashMap.newKeySet();
    private volatile long dataVersion = 1L;
    private volatile long updatedAt = System.currentTimeMillis();
    private volatile boolean dirty = false;

    public StatsInventoryData(UUID playerUuid, String playerName, String inventoryId) {
        this.playerUuid = playerUuid;
        this.playerName = playerName != null ? playerName : "Unknown";
        this.inventoryId = inventoryId.toLowerCase(Locale.ROOT);
    }

    public UUID getPlayerUuid() { return playerUuid; }
    public UUID getOwnerUuid() { return playerUuid; }

    public String getPlayerName() { return playerName; }
    public String getOwnerName() { return playerName; }
    public void setPlayerName(String playerName) { this.playerName = playerName; }

    public String getInventoryId() { return inventoryId; }
    public Map<Integer, ItemStack> getItems() { return items; }
    public Set<Integer> getUnlockedSlots() { return unlockedSlots; }

    public long getDataVersion() { return dataVersion; }
    public void setDataVersion(long dataVersion) { this.dataVersion = dataVersion; }

    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }

    public boolean isDirty() { return dirty; }
    public void setDirty(boolean dirty) { this.dirty = dirty; }
    public void markDirty() { this.dirty = true; }

    public synchronized ItemStack getItem(int slot) {
        return items.get(slot);
    }

    public synchronized void setItem(int slot, ItemStack item) {
        if (item == null || item.getType().isAir()) {
            items.remove(slot);
        } else {
            items.put(slot, item.clone());
        }
        touch();
    }

    public synchronized Map<Integer, ItemStack> snapshotItems() {
        Map<Integer, ItemStack> copy = new LinkedHashMap<>();
        for (Map.Entry<Integer, ItemStack> e : items.entrySet()) {
            if (e.getValue() != null && !e.getValue().getType().isAir()) {
                copy.put(e.getKey(), e.getValue().clone());
            }
        }
        return copy;
    }

    public synchronized void replaceAllItems(Map<Integer, ItemStack> next) {
        items.clear();
        if (next != null) {
            for (Map.Entry<Integer, ItemStack> e : next.entrySet()) {
                if (e.getValue() != null && !e.getValue().getType().isAir()) {
                    items.put(e.getKey(), e.getValue().clone());
                }
            }
        }
        touch();
    }

    public synchronized boolean isSlotUnlocked(int slot) {
        return unlockedSlots.contains(slot);
    }

    public synchronized void unlockSlot(int slot) {
        if (unlockedSlots.add(slot)) {
            touch();
        }
    }

    public synchronized Set<Integer> snapshotUnlockedSlots() {
        return new LinkedHashSet<>(unlockedSlots);
    }

    public synchronized int getUsedSlotCount() {
        int count = 0;
        for (ItemStack item : items.values()) {
            if (item != null && !item.getType().isAir()) {
                count++;
            }
        }
        return count;
    }

    public void touch() {
        this.updatedAt = System.currentTimeMillis();
        this.dirty = true;
    }
}
