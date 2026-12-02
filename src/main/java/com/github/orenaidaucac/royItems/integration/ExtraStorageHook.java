package com.github.orenaidaucac.royItems.integration;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Direct high-performance hook into ExtraStorage plugin for Crafting-Station ingredient resolution
 * and zero-lag Mine Radius storage deposits.
 *
 * Designed with 100% reflection and dynamic self-healing lifecycle:
 * - Zero compile-time classloader coupling (immune to Circular Softdepend & Paper PluginClassLoader isolation).
 * - Tolerates any startup loading order (whether RoyItems or ExtraStorage enables first).
 * - Automatically detects PlugmanX reloads by tracking the active Plugin instance identity.
 * - Dual-strategy user data resolution (direct UserManager + StorageAPI singleton).
 * - Multi-key resilient item finding (supports Enum names, ItemStacks, Materials, and RoyItems identifiers).
 */
public class ExtraStorageHook {

    private volatile boolean available = false;
    private volatile ResolvedHandles handles;

    private static final class ResolvedHandles {
        final Plugin plugin;
        final Method getComponentMethod; // BasePlugin#get(Class)
        final Class<?> userManagerClass;
        final Method getUserFromManagerMethod; // UserManager#getUser(UUID)

        final Method storageApiGetInstanceMethod; // StorageAPI#getInstance()
        final Method storageApiGetUserMethod; // StorageAPI#getUser(UUID)

        final Method userGetStorageMethod; // User#getStorage()
        final Method userSaveMethod; // User#save()

        final Method storageGetStatusMethod; // Storage#getStatus()
        final Method storageCanStoreMethod; // Storage#canStore(Object)
        final Method storageGetFreeSpaceMethod; // Storage#getFreeSpace()
        final Method storageGetItemMethod; // Storage#getItem(Object)
        final Method storageGetItemsMethod; // Storage#getItems()
        final Method storageAddMethod; // Storage#add(Object, long)
        final Method storageSubtractMethod; // Storage#subtract(Object, long)

        final Method itemGetKeyMethod; // Item#getKey()
        final Method itemGetQuantityMethod; // Item#getQuantity()

        ResolvedHandles(Plugin plugin) throws Throwable {
            this.plugin = plugin;
            ClassLoader cl = plugin.getClass().getClassLoader();

            Class<?> esClass = plugin.getClass();
            this.getComponentMethod = esClass.getMethod("get", Class.class);

            this.userManagerClass = Class.forName("me.hsgamer.extrastorage.manager.UserManager", true, cl);
            this.getUserFromManagerMethod = userManagerClass.getMethod("getUser", UUID.class);

            Class<?> storageApiClass = Class.forName("me.hsgamer.extrastorage.api.StorageAPI", true, cl);
            this.storageApiGetInstanceMethod = storageApiClass.getMethod("getInstance");
            this.storageApiGetUserMethod = storageApiClass.getMethod("getUser", UUID.class);

            Class<?> userClass = Class.forName("me.hsgamer.extrastorage.api.user.User", true, cl);
            this.userGetStorageMethod = userClass.getMethod("getStorage");
            this.userSaveMethod = userClass.getMethod("save");

            Class<?> storageClass = Class.forName("me.hsgamer.extrastorage.api.storage.Storage", true, cl);
            this.storageGetStatusMethod = storageClass.getMethod("getStatus");
            this.storageCanStoreMethod = storageClass.getMethod("canStore", Object.class);
            this.storageGetFreeSpaceMethod = storageClass.getMethod("getFreeSpace");
            this.storageGetItemMethod = storageClass.getMethod("getItem", Object.class);
            this.storageGetItemsMethod = storageClass.getMethod("getItems");
            this.storageAddMethod = storageClass.getMethod("add", Object.class, long.class);
            this.storageSubtractMethod = storageClass.getMethod("subtract", Object.class, long.class);

            Class<?> itemClass = Class.forName("me.hsgamer.extrastorage.api.item.Item", true, cl);
            this.itemGetKeyMethod = itemClass.getMethod("getKey");
            this.itemGetQuantityMethod = itemClass.getMethod("getQuantity");
        }
    }

    private ResolvedHandles resolveHandles() {
        try {
            if (Bukkit.getServer() == null || Bukkit.getPluginManager() == null) {
                this.available = false;
                this.handles = null;
                return null;
            }
            Plugin esPlugin = Bukkit.getPluginManager().getPlugin("ExtraStorage");
            if (esPlugin == null || !esPlugin.isEnabled()) {
                this.available = false;
                this.handles = null;
                return null;
            }
            ResolvedHandles current = this.handles;
            if (current != null && current.plugin == esPlugin) {
                this.available = true;
                return current;
            }
            synchronized (this) {
                current = this.handles;
                if (current != null && current.plugin == esPlugin) {
                    this.available = true;
                    return current;
                }
                ResolvedHandles fresh = new ResolvedHandles(esPlugin);
                this.handles = fresh;
                this.available = true;
                return fresh;
            }
        } catch (Throwable t) {
            this.available = false;
            this.handles = null;
            Bukkit.getLogger().log(Level.WARNING, "[RoyItems] Failed to resolve ExtraStorage reflection handles: " + t.getMessage(), t);
            return null;
        }
    }

    public synchronized boolean setup() {
        return resolveHandles() != null;
    }

    public void setAvailable(boolean available) {
        this.available = available;
        if (!available) {
            this.handles = null;
        }
    }

    public boolean isAvailable() {
        try {
            if (Bukkit.getServer() == null || Bukkit.getPluginManager() == null) {
                this.available = false;
                return false;
            }
            Plugin esPlugin = Bukkit.getPluginManager().getPlugin("ExtraStorage");
            if (esPlugin == null || !esPlugin.isEnabled()) {
                this.available = false;
                this.handles = null;
                return false;
            }
            ResolvedHandles current = this.handles;
            if (!this.available || current == null || current.plugin != esPlugin) {
                return resolveHandles() != null;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Resolves the ExtraStorage User object with dual fallback strategy.
     */
    public Object getUser(Player player) {
        if (player == null) return null;
        ResolvedHandles h = resolveHandles();
        return getUser(h, player);
    }

    private Object getUser(ResolvedHandles h, Player player) {
        if (h == null || player == null) return null;
        UUID uuid = player.getUniqueId();

        // Strategy 1: Direct from ExtraStorage plugin instance -> UserManager
        try {
            Object userManager = h.getComponentMethod.invoke(h.plugin, h.userManagerClass);
            if (userManager != null) {
                Object user = h.getUserFromManagerMethod.invoke(userManager, uuid);
                if (user != null) {
                    return user;
                }
            }
        } catch (Throwable t) {
            Bukkit.getLogger().log(Level.FINE, "[RoyItems] ExtraStorage UserManager lookup failed for " + player.getName(), t);
        }

        // Strategy 2: Via StorageAPI singleton
        try {
            Object api = h.storageApiGetInstanceMethod.invoke(null);
            if (api != null) {
                Object user = h.storageApiGetUserMethod.invoke(api, uuid);
                if (user != null) {
                    return user;
                }
            }
        } catch (Throwable t) {
            Bukkit.getLogger().log(Level.FINE, "[RoyItems] ExtraStorage StorageAPI lookup failed for " + player.getName(), t);
        }

        return null;
    }

    @SuppressWarnings("unchecked")
    private Optional<Object> invokeGetItem(ResolvedHandles h, Object storage, Object key) {
        try {
            Object res = h.storageGetItemMethod.invoke(storage, key);
            if (res instanceof Optional<?> opt) {
                return (Optional<Object>) opt;
            }
        } catch (Throwable ignored) {}
        return Optional.empty();
    }

    /**
     * Finds an item inside a player's ExtraStorage with resilient multi-key matching.
     */
    public Optional<Object> findItem(Object storage, Object key) {
        if (storage == null || key == null) return Optional.empty();
        ResolvedHandles h = resolveHandles();
        return findItem(h, storage, key);
    }

    @SuppressWarnings("unchecked")
    private Optional<Object> findItem(ResolvedHandles h, Object storage, Object key) {
        if (h == null || storage == null || key == null) return Optional.empty();

        // 1. Direct query with raw key
        Optional<Object> direct = invokeGetItem(h, storage, key);
        if (direct.isPresent()) return direct;

        // 2. Material resolution
        if (key instanceof Material mat) {
            Optional<Object> byName = invokeGetItem(h, storage, mat.name());
            if (byName.isPresent()) return byName;
            Optional<Object> byStack = invokeGetItem(h, storage, new ItemStack(mat));
            if (byStack.isPresent()) return byStack;
        } else if (key instanceof String strKey) {
            // String representing Material name
            try {
                Material mat = Material.matchMaterial(strKey);
                if (mat != null) {
                    Optional<Object> byName = invokeGetItem(h, storage, mat.name());
                    if (byName.isPresent()) return byName;
                    Optional<Object> byStack = invokeGetItem(h, storage, new ItemStack(mat));
                    if (byStack.isPresent()) return byStack;
                }
            } catch (Throwable ignored) {}

            // RoyItems key case variants
            if (strKey.toUpperCase(Locale.ROOT).startsWith("ROYITEMS:MATERIAL:")) {
                Optional<Object> optUpper = invokeGetItem(h, storage, strKey.toUpperCase(Locale.ROOT));
                if (optUpper.isPresent()) return optUpper;

                String[] parts = strKey.split(":", 3);
                if (parts.length == 3) {
                    Optional<Object> optNorm = invokeGetItem(h, storage, "ROYITEMS:MATERIAL:" + parts[2].toLowerCase(Locale.ROOT));
                    if (optNorm.isPresent()) return optNorm;
                }
            }

            // Fallback scan across storage items
            try {
                Object allObj = h.storageGetItemsMethod.invoke(storage);
                if (allObj instanceof Map<?, ?> allItems) {
                    for (Map.Entry<?, ?> entry : allItems.entrySet()) {
                        if (entry.getKey() != null && entry.getKey().toString().equalsIgnoreCase(strKey)) {
                            return Optional.ofNullable(entry.getValue());
                        }
                    }
                }
            } catch (Throwable ignored) {}
        } else if (key instanceof ItemStack is) {
            Optional<Object> byType = invokeGetItem(h, storage, is.getType().name());
            if (byType.isPresent()) return byType;
        }

        return Optional.empty();
    }

    /**
     * Directly deposits items into player's ExtraStorage safely.
     * Respects user storage status, filter rules, and free space limits.
     *
     * @param player the player who owns the storage
     * @param item   the item stack to deposit
     * @return the number of items successfully stored, or 0 if storage is full/unavailable
     */
    public int store(Player player, ItemStack item) {
        if (player == null || item == null || item.getAmount() <= 0) return 0;
        ResolvedHandles h = resolveHandles();
        if (h == null) return 0;

        try {
            Object user = getUser(h, player);
            if (user == null) return 0;
            Object storage = h.userGetStorageMethod.invoke(user);
            if (storage == null) return 0;

            boolean status = (Boolean) h.storageGetStatusMethod.invoke(storage);
            if (!status) return 0;

            boolean canStore = (Boolean) h.storageCanStoreMethod.invoke(storage, item);
            if (!canStore) return 0;

            long freeSpace = ((Number) h.storageGetFreeSpaceMethod.invoke(storage)).longValue();
            if (freeSpace == 0) return 0;

            int toStore = item.getAmount();
            if (freeSpace > 0 && freeSpace < toStore) {
                toStore = (int) freeSpace;
            }

            h.storageAddMethod.invoke(storage, item, (long) toStore);
            try {
                h.userSaveMethod.invoke(user);
            } catch (Throwable ignored) {}
            return toStore;
        } catch (Throwable t) {
            Bukkit.getLogger().log(Level.WARNING, "[RoyItems] Error storing item to ExtraStorage for " + player.getName(), t);
        }
        return 0;
    }

    /**
     * Get item quantity from ExtraStorage for a player and specified storage key.
     */
    public int getAmount(Player player, Object key) {
        if (player == null || key == null) return 0;
        ResolvedHandles h = resolveHandles();
        if (h == null) return 0;

        try {
            Object user = getUser(h, player);
            if (user == null) return 0;
            Object storage = h.userGetStorageMethod.invoke(user);
            if (storage == null) return 0;

            Optional<Object> itemOpt = findItem(h, storage, key);
            if (itemOpt.isPresent()) {
                long qty = ((Number) h.itemGetQuantityMethod.invoke(itemOpt.get())).longValue();
                return (int) Math.min(Integer.MAX_VALUE, Math.max(0, qty));
            }
        } catch (Throwable t) {
            Bukkit.getLogger().log(Level.WARNING, "[RoyItems] Error getting item amount from ExtraStorage for " + player.getName() + " (key=" + key + ")", t);
        }
        return 0;
    }

    /**
     * Deducts item quantity from player's ExtraStorage safely.
     * Returns true if successful, false if insufficient items or error.
     */
    public boolean take(Player player, Object key, int amount) {
        if (amount <= 0) return true;
        if (player == null || key == null) return false;
        ResolvedHandles h = resolveHandles();
        if (h == null) return false;

        try {
            Object user = getUser(h, player);
            if (user == null) return false;
            Object storage = h.userGetStorageMethod.invoke(user);
            if (storage == null) return false;

            Optional<Object> itemOpt = findItem(h, storage, key);
            if (!itemOpt.isPresent()) return false;

            Object item = itemOpt.get();
            long qty = ((Number) h.itemGetQuantityMethod.invoke(item)).longValue();
            if (qty < amount) return false;

            Object itemKey = h.itemGetKeyMethod.invoke(item);
            h.storageSubtractMethod.invoke(storage, itemKey, (long) amount);
            try {
                h.userSaveMethod.invoke(user);
            } catch (Throwable ignored) {}
            return true;
        } catch (Throwable t) {
            Bukkit.getLogger().log(Level.WARNING, "[RoyItems] Error deducting item from ExtraStorage for " + player.getName() + " (key=" + key + ")", t);
        }
        return false;
    }

    /**
     * Adds items back to ExtraStorage (used for atomic rollback if recipe fails midway).
     */
    public void give(Player player, Object key, int amount) {
        if (amount <= 0 || player == null || key == null) return;
        ResolvedHandles h = resolveHandles();
        if (h == null) return;

        try {
            Object user = getUser(h, player);
            if (user == null) return;
            Object storage = h.userGetStorageMethod.invoke(user);
            if (storage == null) return;

            Optional<Object> itemOpt = findItem(h, storage, key);
            String targetKey = itemOpt.isPresent()
                    ? String.valueOf(h.itemGetKeyMethod.invoke(itemOpt.get()))
                    : key.toString();

            h.storageAddMethod.invoke(storage, targetKey, (long) amount);
            try {
                h.userSaveMethod.invoke(user);
            } catch (Throwable ignored) {}
        } catch (Throwable t) {
            Bukkit.getLogger().log(Level.WARNING, "[RoyItems] Error giving item back to ExtraStorage for " + player.getName() + " (key=" + key + ")", t);
        }
    }
}
