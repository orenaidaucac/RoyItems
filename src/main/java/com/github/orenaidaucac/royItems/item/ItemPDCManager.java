package com.github.orenaidaucac.royItems.item;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/**
 * Handles persistent metadata for RoyItems using Bukkit's PersistentDataContainer.
 */
public class ItemPDCManager {

    private final NamespacedKey KEY_TYPE;
    private final NamespacedKey KEY_ID;
    private final NamespacedKey KEY_UUID;
    private final NamespacedKey KEY_VERSION;
    private final NamespacedKey KEY_EXPIRE;
    private final NamespacedKey KEY_SOCKETS;
    private final NamespacedKey KEY_TIER;
    private final NamespacedKey KEY_ENCHANT_HASH;
    private final NamespacedKey KEY_SET_STATE;
    private final NamespacedKey KEY_SYNC_HASH;
    private final NamespacedKey KEY_MANAGED_LORE;

    public ItemPDCManager(Plugin plugin) {
        this.KEY_TYPE = new NamespacedKey(plugin, "item_type");
        this.KEY_ID = new NamespacedKey(plugin, "item_id");
        this.KEY_UUID = new NamespacedKey(plugin, "item_uuid");
        this.KEY_VERSION = new NamespacedKey(plugin, "item_version");
        this.KEY_EXPIRE = new NamespacedKey(plugin, "item_expire");
        this.KEY_SOCKETS = new NamespacedKey(plugin, "item_sockets");
        this.KEY_TIER = new NamespacedKey(plugin, "item_tier");
        this.KEY_ENCHANT_HASH = new NamespacedKey(plugin, "item_enchant_hash");
        this.KEY_SET_STATE = new NamespacedKey(plugin, "item_set_state");
        this.KEY_SYNC_HASH = new NamespacedKey(plugin, "item_sync_hash");
        this.KEY_MANAGED_LORE = new NamespacedKey(plugin, "managed_lore");
    }

    public NamespacedKey getKeyType() { return KEY_TYPE; }
    public NamespacedKey getKeyId() { return KEY_ID; }
    public NamespacedKey getKeyUuid() { return KEY_UUID; }
    public NamespacedKey getKeyVersion() { return KEY_VERSION; }
    public NamespacedKey getKeyExpire() { return KEY_EXPIRE; }
    public NamespacedKey getKeySockets() { return KEY_SOCKETS; }
    public NamespacedKey getKeyTier() { return KEY_TIER; }
    public NamespacedKey getKeyEnchantHash() { return KEY_ENCHANT_HASH; }
    public NamespacedKey getKeySetState() { return KEY_SET_STATE; }
    public NamespacedKey getKeySyncHash() { return KEY_SYNC_HASH; }
    public NamespacedKey getKeyManagedLore() { return KEY_MANAGED_LORE; }

    public String getManagedLoreData(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return getManagedLoreData(item.getItemMeta());
    }

    public String getManagedLoreData(ItemMeta meta) {
        if (meta == null) return null;
        return meta.getPersistentDataContainer().get(KEY_MANAGED_LORE, PersistentDataType.STRING);
    }

    public boolean hasManagedLoreData(ItemMeta meta) {
        if (meta == null) return false;
        return meta.getPersistentDataContainer().has(KEY_MANAGED_LORE, PersistentDataType.STRING);
    }

    public void setManagedLoreData(ItemMeta meta, String data) {
        if (meta == null) return;
        meta.getPersistentDataContainer().set(KEY_MANAGED_LORE, PersistentDataType.STRING, data != null ? data : "");
    }

    public int getSyncHash(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return 0;
        return getSyncHash(item.getItemMeta());
    }

    public int getSyncHash(ItemMeta meta) {
        if (meta == null) return 0;
        Integer hash = meta.getPersistentDataContainer().get(KEY_SYNC_HASH, PersistentDataType.INTEGER);
        return hash != null ? hash : 0;
    }

    public void setSyncHash(ItemMeta meta, int hash) {
        if (meta == null) return;
        meta.getPersistentDataContainer().set(KEY_SYNC_HASH, PersistentDataType.INTEGER, hash);
    }

    public int getEnchantHash(ItemStack item) {
        if (!isRoyItem(item)) return 0;
        return getEnchantHash(item.getItemMeta());
    }

    public int getEnchantHash(ItemMeta meta) {
        if (meta == null) return 0;
        Integer hash = meta.getPersistentDataContainer().get(KEY_ENCHANT_HASH, PersistentDataType.INTEGER);
        return hash != null ? hash : 0;
    }

    public void setEnchantHash(ItemMeta meta, int hash) {
        if (meta == null) return;
        meta.getPersistentDataContainer().set(KEY_ENCHANT_HASH, PersistentDataType.INTEGER, hash);
    }

    public boolean isRoyItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return isRoyItem(item.getItemMeta());
    }

    public boolean isRoyItem(ItemMeta meta) {
        if (meta == null) return false;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        return pdc.has(KEY_TYPE, PersistentDataType.STRING)
                && pdc.has(KEY_ID, PersistentDataType.STRING);
    }

    public ItemType getType(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return getType(item.getItemMeta());
    }

    public ItemType getType(ItemMeta meta) {
        if (!isRoyItem(meta)) return null;
        String raw = meta.getPersistentDataContainer().get(KEY_TYPE, PersistentDataType.STRING);
        return ItemType.fromString(raw);
    }

    public String getId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return getId(item.getItemMeta());
    }

    public String getId(ItemMeta meta) {
        if (!isRoyItem(meta)) return null;
        return meta.getPersistentDataContainer().get(KEY_ID, PersistentDataType.STRING);
    }

    public UUID getUUID(ItemStack item) {
        if (!isRoyItem(item)) return null;
        String raw = item.getItemMeta().getPersistentDataContainer().get(KEY_UUID, PersistentDataType.STRING);
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public int getVersion(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return 0;
        return getVersion(item.getItemMeta());
    }

    public int getVersion(ItemMeta meta) {
        if (!isRoyItem(meta)) return 0;
        Integer ver = meta.getPersistentDataContainer().get(KEY_VERSION, PersistentDataType.INTEGER);
        return ver != null ? ver : 0;
    }

    public long getExpireTime(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return 0L;
        return getExpireTime(item.getItemMeta());
    }

    public long getExpireTime(ItemMeta meta) {
        if (!isRoyItem(meta)) return 0L;
        Long exp = meta.getPersistentDataContainer().get(KEY_EXPIRE, PersistentDataType.LONG);
        return exp != null ? exp : 0L;
    }

    public String getSocketsData(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return getSocketsData(item.getItemMeta());
    }

    public String getSocketsData(ItemMeta meta) {
        if (!isRoyItem(meta)) return null;
        return meta.getPersistentDataContainer().get(KEY_SOCKETS, PersistentDataType.STRING);
    }

    public String getTier(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return getTier(item.getItemMeta());
    }

    public String getTier(ItemMeta meta) {
        if (!isRoyItem(meta)) return null;
        return meta.getPersistentDataContainer().get(KEY_TIER, PersistentDataType.STRING);
    }

    public String getSetState(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return getSetState(item.getItemMeta());
    }

    public String getSetState(ItemMeta meta) {
        if (!isRoyItem(meta)) return null;
        return meta.getPersistentDataContainer().get(KEY_SET_STATE, PersistentDataType.STRING);
    }

    public void setSetState(ItemMeta meta, String state) {
        if (meta == null) return;
        if (state != null && !state.isEmpty()) {
            meta.getPersistentDataContainer().set(KEY_SET_STATE, PersistentDataType.STRING, state.toLowerCase());
        } else {
            meta.getPersistentDataContainer().remove(KEY_SET_STATE);
        }
    }

    public void tagTier(ItemMeta meta, String tier) {
        if (meta == null) return;
        if (tier != null && !tier.isEmpty()) {
            meta.getPersistentDataContainer().set(KEY_TIER, PersistentDataType.STRING, tier.toLowerCase());
        } else {
            meta.getPersistentDataContainer().remove(KEY_TIER);
        }
    }

    public void tagItem(ItemMeta meta, ItemType type, String id, int version, long expireTimestamp, String socketsData) {
        if (meta == null) return;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(KEY_TYPE, PersistentDataType.STRING, type.name());
        pdc.set(KEY_ID, PersistentDataType.STRING, id.toLowerCase());
        // Do NOT generate random unique UUIDs on items, as this causes every crafted item
        // to have differing NBT / PDC data, preventing identical items from stacking together.
        pdc.remove(KEY_UUID);
        pdc.set(KEY_VERSION, PersistentDataType.INTEGER, version);
        if (expireTimestamp > 0) {
            pdc.set(KEY_EXPIRE, PersistentDataType.LONG, expireTimestamp);
        } else {
            pdc.remove(KEY_EXPIRE);
        }
        if (socketsData != null && !socketsData.isEmpty()) {
            pdc.set(KEY_SOCKETS, PersistentDataType.STRING, socketsData);
        } else {
            pdc.remove(KEY_SOCKETS);
        }
    }

    public void tagUUID(ItemMeta meta, UUID uuid) {
        if (meta == null) return;
        if (uuid != null) {
            meta.getPersistentDataContainer().set(KEY_UUID, PersistentDataType.STRING, uuid.toString());
        } else {
            meta.getPersistentDataContainer().remove(KEY_UUID);
        }
    }

    public void updateSockets(ItemStack item, String socketsData) {
        if (!isRoyItem(item)) return;
        ItemMeta meta = item.getItemMeta();
        if (socketsData == null || socketsData.isEmpty()) {
            meta.getPersistentDataContainer().remove(KEY_SOCKETS);
        } else {
            meta.getPersistentDataContainer().set(KEY_SOCKETS, PersistentDataType.STRING, socketsData);
        }
        item.setItemMeta(meta);
    }

    public void updateVersion(ItemStack item, int newVersion) {
        if (!isRoyItem(item)) return;
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(KEY_VERSION, PersistentDataType.INTEGER, newVersion);
        item.setItemMeta(meta);
    }

    public static String serializeItemToBase64(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        try {
            byte[] bytes = item.serializeAsBytes();
            return java.util.Base64.getEncoder().encodeToString(bytes);
        } catch (Throwable t) {
            return null;
        }
    }

    public static ItemStack deserializeItemFromBase64(String base64) {
        if (base64 == null || base64.isBlank()) return null;
        try {
            byte[] bytes = java.util.Base64.getDecoder().decode(base64.trim());
            return ItemStack.deserializeBytes(bytes);
        } catch (Throwable t) {
            return null;
        }
    }
}
