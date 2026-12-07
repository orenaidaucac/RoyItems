package com.github.orenaidaucac.royItems.statsinv;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.text.TextUtility;
import com.github.orenaidaucac.royItems.integration.ExcellentEconomyHook;
import com.github.orenaidaucac.royItems.integration.IntegrationManager;
import com.github.orenaidaucac.royItems.integration.PlayerPointsHook;
import com.github.orenaidaucac.royItems.integration.VaultHook;
import com.github.orenaidaucac.royItems.item.ItemBuilder;
import com.github.orenaidaucac.royItems.item.ItemPDCManager;
import com.github.orenaidaucac.royItems.item.ItemRegistry;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.stat.StatModifier;
import com.github.orenaidaucac.royItems.stat.StatType;
import com.github.orenaidaucac.royItems.statsinv.StatsInventoryDefinition.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.defaults.BukkitCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Central coordinator for Virtual Stats Inventories:
 * config loading, storage lifecycle, caching, dynamic commands, unlock economy,
 * combat/world restrictions, audit logging, and shared anti-dupe GUI sessions.
 */
public class StatsInventoryManager {

    private static final DateTimeFormatter AUDIT_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final RoyItems plugin;
    private final ItemRegistry registry;
    private final ItemPDCManager pdcManager;
    private final ItemBuilder itemBuilder;
    private final IntegrationManager integration;

    private StatsInventoryConfigManager configManager;
    private StatsInventoryStorage storage;

    private final Map<UUID, Map<String, StatsInventoryData>> playerCache = new ConcurrentHashMap<>();
    private final Map<String, StatsInventoryGui> activeSessions = new ConcurrentHashMap<>();
    private final Map<UUID, Long> combatTaggedUntil = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastSwapMillis = new ConcurrentHashMap<>();
    private final List<String> registeredAliases = new ArrayList<>();

    private volatile boolean shuttingDownOrReloading = false;
    private Path auditLogFile;

    public StatsInventoryManager(RoyItems plugin,
                                 ItemRegistry registry,
                                 ItemPDCManager pdcManager,
                                 ItemBuilder itemBuilder,
                                 IntegrationManager integration) {
        this.plugin = plugin;
        this.registry = registry;
        this.pdcManager = pdcManager;
        this.itemBuilder = itemBuilder;
        this.integration = integration;
    }

    public void initialize() {
        this.shuttingDownOrReloading = false;
        this.auditLogFile = plugin.getDataFolder().toPath().resolve("logs").resolve("stats-inventories-audit.log");

        this.configManager = new StatsInventoryConfigManager(
                plugin.getDataFolder().toPath(),
                plugin.getLogger(),
                registry,
                () -> plugin.getResource("stats-inventories/accessories.yml")
        );
        this.configManager.loadAll();

        initStorage();
        registerCommandAliases();

        for (Player online : Bukkit.getOnlinePlayers()) {
            loadPlayerAsync(online);
        }
    }

    private void initStorage() {
        String type = plugin.getConfig().getString("stats-inventories.storage.type", "YAML")
                .trim().toUpperCase(Locale.ROOT);
        Path basePath = plugin.getDataFolder().toPath();

        if ("SQLITE".equals(type)) {
            this.storage = new SqlStatsInventoryStorage(
                    false,
                    basePath.resolve("stats-inventories.db"),
                    null,
                    pdcManager, registry, itemBuilder, plugin.getLogger());
        } else if ("MYSQL".equals(type)) {
            ConfigurationSection mysqlSec = plugin.getConfig().getConfigurationSection("stats-inventories.storage.mysql");
            this.storage = new SqlStatsInventoryStorage(
                    true,
                    null,
                    mysqlSec,
                    pdcManager, registry, itemBuilder, plugin.getLogger());
        } else {
            this.storage = new YamlStatsInventoryStorage(
                    basePath.resolve("stats-inventories-data"),
                    pdcManager, registry, itemBuilder, plugin.getLogger());
        }

        try {
            this.storage.initialize();
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE,
                    "Failed to initialize stats-inventories storage (" + type + "), falling back to YAML.", e);
            this.storage = new YamlStatsInventoryStorage(
                    basePath.resolve("stats-inventories-data"),
                    pdcManager, registry, itemBuilder, plugin.getLogger());
            try {
                this.storage.initialize();
            } catch (Exception ex) {
                plugin.getLogger().log(Level.SEVERE, "Fallback YAML storage failed to initialize!", ex);
            }
        }
    }

    public void reload() {
        this.shuttingDownOrReloading = true;
        closeAllOpenGuis();
        flushAllDirtySync();
        unregisterCommandAliases();

        if (this.storage != null) {
            this.storage.shutdown();
        }

        this.shuttingDownOrReloading = false;
        this.configManager.loadAll();
        initStorage();
        registerCommandAliases();

        for (Player online : Bukkit.getOnlinePlayers()) {
            loadPlayerAsync(online);
        }
    }

    public void shutdown() {
        this.shuttingDownOrReloading = true;
        closeAllOpenGuis();
        flushAllDirtySync();
        unregisterCommandAliases();
        if (this.storage != null) {
            this.storage.shutdown();
        }
        playerCache.clear();
        activeSessions.clear();
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("stats-inventories.enabled", true);
    }

    public boolean isAllowDuplicateWithMainInventory() {
        return plugin.getConfig().getBoolean("stats-inventories.allow-duplicate-with-main-inventory", false);
    }

    public boolean isShowMainInventoryStatsInSummary() {
        return plugin.getConfig().getBoolean("stats-inventories.apply-alongside-main-inventory", true);
    }

    public boolean isDropOnDeath(StatsInventoryDefinition def) {
        if (def != null && def.getDropOnDeathOverride() != null) {
            return def.getDropOnDeathOverride();
        }
        return plugin.getConfig().getBoolean("stats-inventories.drop-on-death", false);
    }

    public int getCombatCooldownSeconds(StatsInventoryDefinition def) {
        if (def != null && def.getCombatCooldownOverride() != null) {
            return Math.max(0, def.getCombatCooldownOverride());
        }
        return Math.max(0, plugin.getConfig().getInt("stats-inventories.combat-cooldown-seconds", 0));
    }

    public long getSwapCooldownMs(StatsInventoryDefinition def) {
        if (def != null && def.getSwapCooldownOverride() != null) {
            return Math.max(0L, def.getSwapCooldownOverride());
        }
        return Math.max(0L, plugin.getConfig().getLong("stats-inventories.swap-cooldown-ms", 250L));
    }

    public boolean isAuditLogEnabled() {
        return plugin.getConfig().getBoolean("stats-inventories.audit-log", true);
    }

    public void tagCombat(UUID playerId) {
        if (playerId == null) return;
        int maxConfigured = plugin.getConfig().getInt("stats-inventories.combat-cooldown-seconds", 0);
        for (StatsInventoryDefinition def : configManager.getAllDefinitions().values()) {
            maxConfigured = Math.max(maxConfigured, getCombatCooldownSeconds(def));
        }
        if (maxConfigured <= 0) return;
        combatTaggedUntil.put(playerId, System.currentTimeMillis() + (maxConfigured * 1000L));
    }

    public long getRemainingCombatSeconds(Player player, StatsInventoryDefinition def) {
        if (player == null || def == null || player.hasPermission("royitems.statsinv.admin")) return 0;
        int cd = getCombatCooldownSeconds(def);
        if (cd <= 0) return 0;
        Long until = combatTaggedUntil.get(player.getUniqueId());
        if (until == null) return 0;
        long diff = until - System.currentTimeMillis();
        if (diff <= 0) return 0;
        return (diff + 999L) / 1000L;
    }

    public boolean isWorldDisabled(Player player, StatsInventoryDefinition def) {
        if (player == null || player.getWorld() == null || player.hasPermission("royitems.statsinv.admin")) {
            return false;
        }
        String worldName = player.getWorld().getName().toLowerCase(Locale.ROOT);
        if (def != null && def.getDisabledWorlds().contains(worldName)) return true;
        List<String> globalDisabled = plugin.getConfig().getStringList("stats-inventories.disabled-worlds");
        for (String w : globalDisabled) {
            if (w != null && w.trim().toLowerCase(Locale.ROOT).equals(worldName)) return true;
        }
        return false;
    }

    public boolean checkAndTouchSwapCooldown(UUID actorId, StatsInventoryDefinition def) {
        long cd = getSwapCooldownMs(def);
        if (cd <= 0) return true;
        long now = System.currentTimeMillis();
        Long last = lastSwapMillis.get(actorId);
        if (last != null && (now - last) < cd) {
            return false;
        }
        lastSwapMillis.put(actorId, now);
        return true;
    }

    public void loadPlayerAsync(Player player) {
        if (player == null || storage == null) return;
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        plugin.getPlatformScheduler().runAsync(() -> {
            try {
                Map<String, StatsInventoryData> loaded = storage.loadPlayer(uuid, name);
                Map<String, StatsInventoryData> targetMap = playerCache.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());
                for (String invId : configManager.getAllDefinitions().keySet()) {
                    StatsInventoryData data = loaded.get(invId);
                    if (data == null) {
                        data = new StatsInventoryData(uuid, name, invId);
                    }
                    targetMap.put(invId, data);
                }
                for (Map.Entry<String, StatsInventoryData> entry : loaded.entrySet()) {
                    targetMap.putIfAbsent(entry.getKey(), entry.getValue());
                }
                if (player.isOnline()) {
                    plugin.getPlatformScheduler().runEntity(player, () -> {
                        if (player.isOnline()) {
                            recalculateOwner(uuid);
                        }
                    });
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Failed loading stats-inventories for " + name, e);
            }
        });
    }

    public void handlePlayerQuit(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        for (StatsInventoryGui gui : new ArrayList<>(activeSessions.values())) {
            gui.closeViewer(player);
        }
        combatTaggedUntil.remove(uuid);
        lastSwapMillis.remove(uuid);

        Map<String, StatsInventoryData> map = playerCache.remove(uuid);
        if (map != null && storage != null) {
            List<StatsInventoryData> toSave = new ArrayList<>();
            for (StatsInventoryData data : map.values()) {
                if (data.isDirty()) {
                    toSave.add(data);
                }
            }
            if (!toSave.isEmpty()) {
                plugin.getPlatformScheduler().runAsync(() -> {
                    for (StatsInventoryData data : toSave) {
                        try {
                            storage.saveInventory(data);
                        } catch (Exception e) {
                            plugin.getLogger().log(Level.WARNING, "Failed saving stats-inventory on quit for " + uuid, e);
                        }
                    }
                });
            }
        }
    }

    public void saveInventoryAsync(StatsInventoryData data) {
        if (data == null || storage == null) return;
        data.markDirty();
        if (shuttingDownOrReloading) {
            try {
                storage.saveInventory(data);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Failed saving stats-inventory during shutdown", e);
            }
            return;
        }
        plugin.getPlatformScheduler().runAsync(() -> {
            try {
                storage.saveInventory(data);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Failed saving stats-inventory async", e);
            }
        });
    }

    public void flushAllDirtySync() {
        if (storage == null) return;
        for (Map<String, StatsInventoryData> map : playerCache.values()) {
            for (StatsInventoryData data : map.values()) {
                if (data.isDirty()) {
                    try {
                        storage.saveInventory(data);
                    } catch (Exception e) {
                        plugin.getLogger().log(Level.WARNING, "Failed flushing stats-inventory sync", e);
                    }
                }
            }
        }
    }

    public StatsInventoryData getCachedData(UUID ownerId, String invId) {
        if (ownerId == null || invId == null) return null;
        Map<String, StatsInventoryData> map = playerCache.get(ownerId);
        return map != null ? map.get(invId.toLowerCase(Locale.ROOT)) : null;
    }

    public Map<String, StatsInventoryData> getCachedPlayerBags(UUID ownerId) {
        if (ownerId == null) return Collections.emptyMap();
        return playerCache.getOrDefault(ownerId, Collections.emptyMap());
    }

    public List<ItemStack> getAllCachedItems(UUID ownerId) {
        Map<String, StatsInventoryData> bags = playerCache.get(ownerId);
        if (bags == null || bags.isEmpty()) return Collections.emptyList();
        List<ItemStack> items = new ArrayList<>();
        for (Map.Entry<String, StatsInventoryData> entry : bags.entrySet()) {
            StatsInventoryDefinition def = configManager.getDefinition(entry.getKey());
            if (def == null) continue;
            for (Map.Entry<Integer, ItemStack> slotEntry : entry.getValue().getItems().entrySet()) {
                if (def.getItemSlots().containsKey(slotEntry.getKey()) && slotEntry.getValue() != null) {
                    items.add(slotEntry.getValue());
                }
            }
        }
        return items;
    }

    /**
     * Opens a virtual stats inventory for a viewer (self or admin inspecting another player).
     */
    public void openInventory(Player viewer, UUID targetOwnerId, String targetOwnerName, String invId) {
        if (viewer == null || shuttingDownOrReloading) return;
        if (!isEnabled()) {
            plugin.getMessageManager().send(viewer, "statsinv-disabled");
            return;
        }

        StatsInventoryDefinition def = configManager.getDefinition(invId);
        if (def == null) {
            plugin.getMessageManager().send(viewer, "statsinv-not-found", Map.of("%id%", invId != null ? invId : ""));
            return;
        }

        boolean isSelf = viewer.getUniqueId().equals(targetOwnerId);
        if (isSelf) {
            String perm = def.getPermission();
            if (perm != null && !perm.isBlank() && !viewer.hasPermission(perm)) {
                plugin.getMessageManager().send(viewer, "no-permission");
                return;
            }
            if (isWorldDisabled(viewer, def)) {
                plugin.getMessageManager().send(viewer, "statsinv-world-disabled",
                        Map.of("%world%", viewer.getWorld() != null ? viewer.getWorld().getName() : ""));
                return;
            }
            long combatSec = getRemainingCombatSeconds(viewer, def);
            if (combatSec > 0) {
                plugin.getMessageManager().send(viewer, "statsinv-combat-blocked",
                        Map.of("%seconds%", String.valueOf(combatSec)));
                return;
            }
        } else if (!viewer.hasPermission("royitems.statsinv.open.others")
                && !viewer.hasPermission("royitems.statsinv.admin")) {
            plugin.getMessageManager().send(viewer, "no-permission");
            return;
        }

        Map<String, StatsInventoryData> cachedMap = playerCache.get(targetOwnerId);
        if (cachedMap != null && cachedMap.containsKey(def.getId())) {
            openSessionOnEntity(viewer, def, cachedMap.get(def.getId()));
            return;
        }

        // Load asynchronously (e.g. offline player inspection)
        plugin.getPlatformScheduler().runAsync(() -> {
            try {
                Map<String, StatsInventoryData> loaded = storage.loadPlayer(targetOwnerId, targetOwnerName);
                StatsInventoryData data = loaded.getOrDefault(def.getId(),
                        new StatsInventoryData(targetOwnerId, targetOwnerName, def.getId()));
                if (Bukkit.getPlayer(targetOwnerId) != null) {
                    playerCache.computeIfAbsent(targetOwnerId, k -> new ConcurrentHashMap<>())
                            .putIfAbsent(def.getId(), data);
                }
                plugin.getPlatformScheduler().runEntity(viewer, () -> {
                    if (viewer.isOnline() && !shuttingDownOrReloading) {
                        openSessionOnEntity(viewer, def, data);
                    }
                });
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Failed loading offline stats-inventory for " + targetOwnerName, e);
            }
        });
    }

    private void openSessionOnEntity(Player viewer, StatsInventoryDefinition def, StatsInventoryData data) {
        String key = sessionKey(data.getOwnerUuid(), def.getId());
        StatsInventoryGui session = activeSessions.computeIfAbsent(key,
                k -> new StatsInventoryGui(this, def, data, () -> activeSessions.remove(key)));
        session.openFor(viewer);
    }

    public static String sessionKey(UUID ownerUuid, String invId) {
        return ownerUuid + ":" + invId.toLowerCase(Locale.ROOT);
    }

    public void closeAllOpenGuis() {
        for (StatsInventoryGui gui : new ArrayList<>(activeSessions.values())) {
            gui.closeAllViewers();
        }
        activeSessions.clear();
    }

    public void recalculateOwner(UUID ownerId) {
        Player owner = Bukkit.getPlayer(ownerId);
        if (owner == null || !owner.isOnline()) return;
        plugin.getPlatformScheduler().runEntity(owner, () -> {
            if (!owner.isOnline()) return;
            if (plugin.getStatManager() != null) {
                plugin.getStatManager().recalculate(owner);
            }
            if (plugin.getSkillManager() != null) {
                plugin.getSkillManager().rebuildPlayerIndex(owner);
            }
        });
    }

    /**
     * Validates placing {@code candidate} into {@code slot} of {@code def}.
     * Returns {@code null} if allowed, or an error message key + placeholder pairs if rejected.
     */
    public String validatePlacement(Player actor,
                                    StatsInventoryDefinition def,
                                    StatsInventoryData data,
                                    int slot,
                                    ItemStack candidate) {
        if (shuttingDownOrReloading) return "statsinv-disabled";
        if (candidate == null || candidate.getType().isAir()) return null;

        SlotConfig slotCfg = def.getItemSlots().get(slot);
        if (slotCfg == null) return "statsinv-slot-invalid";

        if (!isSlotUnlockedFor(actor, def, data, slotCfg)) {
            return "statsinv-slot-locked";
        }

        if (!pdcManager.isRoyItem(candidate)) {
            return "statsinv-only-royitems";
        }

        if (com.github.orenaidaucac.royItems.mechanics.ExpirationManager.isExpired(pdcManager, candidate)) {
            return "statsinv-item-expired";
        }

        ItemType type = pdcManager.getType(candidate);
        String itemId = pdcManager.getId(candidate);
        if (type == null || !slotCfg.getAllowedTypes().contains(type)) {
            return "statsinv-wrong-type";
        }

        if (!slotCfg.getAllowedIds().isEmpty()
                && (itemId == null || !slotCfg.getAllowedIds().contains(itemId.toLowerCase(Locale.ROOT)))) {
            return "statsinv-wrong-item-id";
        }

        if (candidate.getAmount() > slotCfg.getMaxAmount()) {
            return "statsinv-max-amount";
        }

        ItemStack existingInSlot = data.getItem(slot);
        boolean replacingEmpty = (existingInSlot == null || existingInSlot.getType().isAir());

        if (replacingEmpty && def.getMaxTotalItems() > 0 && data.getUsedSlotCount() >= def.getMaxTotalItems()) {
            return "statsinv-bag-full";
        }

        Integer typeLimit = def.getMaxPerType().get(type);
        if (typeLimit != null && typeLimit > 0) {
            int countOfType = 0;
            for (Map.Entry<Integer, ItemStack> entry : data.getItems().entrySet()) {
                if (entry.getKey() == slot) continue;
                ItemType existingType = pdcManager.getType(entry.getValue());
                if (existingType == type) countOfType++;
            }
            if (countOfType >= typeLimit) {
                return "statsinv-type-limit";
            }
        }

        if (!def.isAllowDuplicateId() && itemId != null) {
            String lowerId = itemId.toLowerCase(Locale.ROOT);
            for (Map.Entry<Integer, ItemStack> entry : data.getItems().entrySet()) {
                if (entry.getKey() == slot) continue;
                String existingId = pdcManager.getId(entry.getValue());
                if (existingId != null && existingId.equalsIgnoreCase(lowerId)) {
                    return "statsinv-duplicate-id";
                }
            }
        }

        return null;
    }

    public boolean isSlotUnlockedFor(Player actor,
                                     StatsInventoryDefinition def,
                                     StatsInventoryData data,
                                     SlotConfig slotCfg) {
        if (slotCfg == null) return false;
        SlotUnlockConfig unlock = slotCfg.getUnlock();
        if (unlock == null || unlock.getType() == UnlockType.NONE) return true;
        if (data.isSlotUnlocked(slotCfg.getSlot())) return true;
        if (unlock.getType() == UnlockType.PERMISSION) {
            String perm = unlock.getPermission();
            if (perm == null || perm.isBlank()) return true;
            Player owner = Bukkit.getPlayer(data.getOwnerUuid());
            if (owner != null && owner.hasPermission(perm)) return true;
            return actor != null && actor.getUniqueId().equals(data.getOwnerUuid()) && actor.hasPermission(perm);
        }
        return false;
    }

    public boolean tryUnlockSlot(Player player,
                                 StatsInventoryDefinition def,
                                 StatsInventoryData data,
                                 SlotConfig slotCfg) {
        if (player == null || slotCfg == null) return false;
        SlotUnlockConfig unlock = slotCfg.getUnlock();
        if (unlock == null || unlock.getType() == UnlockType.NONE) return true;
        if (data.isSlotUnlocked(slotCfg.getSlot())) return true;

        // Admins can unlock slots on inspection if desired? Keep normal economy rules for self; allow admin bypass via permission?
        switch (unlock.getType()) {
            case PERMISSION -> {
                if (unlock.getPermission() != null && !unlock.getPermission().isBlank()
                        && player.hasPermission(unlock.getPermission())) {
                    data.unlockSlot(slotCfg.getSlot());
                    saveInventoryAsync(data);
                    playSound(player, def.getUnlockSound());
                    return true;
                }
                plugin.getMessageManager().send(player, "statsinv-slot-locked-permission",
                        Map.of("%permission%", unlock.getPermission()));
                playSound(player, def.getRejectSound());
                return false;
            }
            case VAULT -> {
                VaultHook vault = integration.getVaultHook();
                if (!integration.hasVault() || vault == null) {
                    plugin.getMessageManager().send(player, "statsinv-economy-unavailable", Map.of("%provider%", "Vault"));
                    return false;
                }
                double cost = unlock.getCost();
                if (!vault.hasMoney(player, cost)) {
                    plugin.getMessageManager().send(player, "statsinv-unlock-not-enough",
                            Map.of("%cost%", formatNumber(cost), "%currency%", vault.getCurrencyName()));
                    playSound(player, def.getRejectSound());
                    return false;
                }
                if (!vault.withdraw(player, cost)) return false;
                return finishUnlock(player, def, data, slotCfg, formatNumber(cost) + " " + vault.getCurrencyName());
            }
            case PLAYERPOINTS -> {
                PlayerPointsHook pp = integration.getPlayerPointsHook();
                if (!integration.hasPlayerPoints() || pp == null) {
                    plugin.getMessageManager().send(player, "statsinv-economy-unavailable", Map.of("%provider%", "PlayerPoints"));
                    return false;
                }
                int cost = (int) Math.ceil(unlock.getCost());
                if (!pp.hasPoints(player, cost)) {
                    plugin.getMessageManager().send(player, "statsinv-unlock-not-enough",
                            Map.of("%cost%", String.valueOf(cost), "%currency%", "Points"));
                    playSound(player, def.getRejectSound());
                    return false;
                }
                if (!pp.takePoints(player, cost)) return false;
                return finishUnlock(player, def, data, slotCfg, cost + " Points");
            }
            case EXCELLENTECONOMY -> {
                ExcellentEconomyHook ee = integration.getExcellentEconomyHook();
                if (!integration.hasExcellentEconomy() || ee == null) {
                    plugin.getMessageManager().send(player, "statsinv-economy-unavailable", Map.of("%provider%", "ExcellentEconomy"));
                    return false;
                }
                String currencyId = unlock.getCurrencyId();
                double cost = unlock.getCost();
                if (!ee.hasBalance(player, currencyId, cost)) {
                    plugin.getMessageManager().send(player, "statsinv-unlock-not-enough",
                            Map.of("%cost%", formatNumber(cost), "%currency%", currencyId));
                    playSound(player, def.getRejectSound());
                    return false;
                }
                if (!ee.withdraw(player, currencyId, cost)) return false;
                return finishUnlock(player, def, data, slotCfg, formatNumber(cost) + " " + currencyId);
            }
            case EXP -> {
                int levels = (int) Math.ceil(unlock.getCost());
                if (player.getLevel() < levels) {
                    plugin.getMessageManager().send(player, "statsinv-unlock-not-enough",
                            Map.of("%cost%", String.valueOf(levels), "%currency%", "EXP Levels"));
                    playSound(player, def.getRejectSound());
                    return false;
                }
                player.setLevel(player.getLevel() - levels);
                return finishUnlock(player, def, data, slotCfg, levels + " EXP Levels");
            }
            case ITEM -> {
                if (!consumeUnlockItem(player, unlock)) {
                    plugin.getMessageManager().send(player, "statsinv-unlock-missing-item",
                            Map.of("%amount%", String.valueOf(unlock.getItemAmount()), "%item%", unlock.getItemId()));
                    playSound(player, def.getRejectSound());
                    return false;
                }
                return finishUnlock(player, def, data, slotCfg, unlock.getItemAmount() + "x " + unlock.getItemId());
            }
            default -> {
                return true;
            }
        }
    }

    private boolean finishUnlock(Player player,
                                 StatsInventoryDefinition def,
                                 StatsInventoryData data,
                                 SlotConfig slotCfg,
                                 String costDisplay) {
        data.unlockSlot(slotCfg.getSlot());
        saveInventoryAsync(data);
        playSound(player, def.getUnlockSound());
        plugin.getMessageManager().send(player, "statsinv-slot-unlocked",
                Map.of("%slot%", String.valueOf(slotCfg.getSlot()), "%cost%", costDisplay));
        audit(player, data.getOwnerUuid(), def.getId(), "UNLOCK_SLOT", slotCfg.getSlot(), costDisplay);
        return true;
    }

    private boolean consumeUnlockItem(Player player, SlotUnlockConfig unlock) {
        int needed = Math.max(1, unlock.getItemAmount());
        String itemTypeStr = unlock.getItemType();
        String itemIdStr = unlock.getItemId();
        boolean isRoyItemReq = !"MATERIAL".equalsIgnoreCase(itemTypeStr) && !itemTypeStr.isBlank();
        ItemType reqRoyType = null;
        Material reqMat = null;

        if (isRoyItemReq) {
            try {
                reqRoyType = ItemType.valueOf(itemTypeStr.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return false;
            }
        } else {
            reqMat = Material.matchMaterial(itemIdStr.toUpperCase(Locale.ROOT));
            if (reqMat == null) return false;
        }

        PlayerInventory inv = player.getInventory();
        int available = 0;
        for (ItemStack item : inv.getContents()) {
            if (matchesUnlockRequirement(item, isRoyItemReq, reqRoyType, reqMat, itemIdStr)) {
                available += item.getAmount();
            }
        }
        if (available < needed) return false;

        int remaining = needed;
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length && remaining > 0; i++) {
            ItemStack item = contents[i];
            if (!matchesUnlockRequirement(item, isRoyItemReq, reqRoyType, reqMat, itemIdStr)) continue;
            int take = Math.min(remaining, item.getAmount());
            if (take >= item.getAmount()) {
                contents[i] = null;
            } else {
                item.setAmount(item.getAmount() - take);
            }
            remaining -= take;
        }
        inv.setContents(contents);
        return true;
    }

    private boolean matchesUnlockRequirement(ItemStack item,
                                           boolean isRoyItemReq,
                                           ItemType reqRoyType,
                                           Material reqMat,
                                           String itemIdStr) {
        if (item == null || item.getType().isAir()) return false;
        if (isRoyItemReq) {
            if (!pdcManager.isRoyItem(item)) return false;
            return pdcManager.getType(item) == reqRoyType
                    && itemIdStr.equalsIgnoreCase(pdcManager.getId(item));
        }
        return !pdcManager.isRoyItem(item) && item.getType() == reqMat;
    }

    public List<ResonanceBonus> getActiveResonanceBonuses(StatsInventoryDefinition def, StatsInventoryData data) {
        if (def == null || data == null || def.getResonanceBonuses().isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> presentIds = new HashSet<>();
        for (Map.Entry<Integer, ItemStack> entry : data.getItems().entrySet()) {
            if (!def.getItemSlots().containsKey(entry.getKey())) continue;
            ItemStack item = entry.getValue();
            if (item == null || item.getType().isAir()) continue;
            if (com.github.orenaidaucac.royItems.mechanics.ExpirationManager.isExpired(pdcManager, item)) continue;
            String id = pdcManager.getId(item);
            if (id != null) presentIds.add(id.toLowerCase(Locale.ROOT));
        }

        List<ResonanceBonus> active = new ArrayList<>();
        for (ResonanceBonus bonus : def.getResonanceBonuses()) {
            int matched = 0;
            for (String reqId : bonus.getRequiredIds()) {
                if (presentIds.contains(reqId)) matched++;
            }
            if (matched >= bonus.getRequiredCount()) {
                active.add(bonus);
            }
        }
        return active;
    }

    public Map<StatType, StatModifier> computeBagStatContribution(UUID ownerId, StatsInventoryDefinition def) {
        Map<StatType, StatModifier> result = new EnumMap<>(StatType.class);
        StatsInventoryData data = getCachedData(ownerId, def.getId());
        if (data == null) return result;

        Player onlineOwner = Bukkit.getPlayer(ownerId);
        for (Map.Entry<Integer, ItemStack> entry : data.getItems().entrySet()) {
            if (!def.getItemSlots().containsKey(entry.getKey())) continue;
            ItemStack item = entry.getValue();
            if (item == null || item.getType().isAir()) continue;
            if (com.github.orenaidaucac.royItems.mechanics.ExpirationManager.isExpired(pdcManager, item)) continue;
            ItemType iType = pdcManager.getType(item);
            String iId = pdcManager.getId(item);
            if (onlineOwner != null && plugin.getRequirementChecker() != null && iType != null && iId != null) {
                com.github.orenaidaucac.royItems.item.ItemDefinition itemDef = registry.get(iType, iId);
                if (itemDef != null && !plugin.getRequirementChecker().canUse(onlineOwner, itemDef)) {
                    continue;
                }
            }
            if (plugin.getStatManager() != null) {
                plugin.getStatManager().collectItemStatsInto(item, result);
            }
        }

        for (ResonanceBonus bonus : getActiveResonanceBonuses(def, data)) {
            for (Map.Entry<StatType, StatModifier> s : bonus.getStats().entrySet()) {
                result.computeIfAbsent(s.getKey(), k -> new StatModifier(0, 0)).add(s.getValue());
            }
        }

        // Apply per-bag stat caps
        for (Map.Entry<StatType, Double> cap : def.getStatCaps().entrySet()) {
            StatModifier mod = result.get(cap.getKey());
            if (mod != null && mod.getFlat() > cap.getValue()) {
                mod.setFlat(cap.getValue());
            }
        }
        return result;
    }

    public void playSound(Player player, SoundEffect effect) {
        if (player == null || effect == null || effect.getSound() == null) return;
        try {
            player.playSound(player.getLocation(), effect.getSound(), effect.getVolume(), effect.getPitch());
        } catch (Throwable ignored) {}
    }

    public void playParticle(Player player, Particle particle) {
        if (player == null || particle == null) return;
        try {
            Location loc = player.getLocation().add(0, 1.0, 0);
            player.spawnParticle(particle, loc, 10, 0.35, 0.35, 0.35, 0.02);
        } catch (Throwable ignored) {}
    }

    public void audit(Player actor, UUID ownerId, String invId, String action, int slot, String details) {
        if (!isAuditLogEnabled() || auditLogFile == null) return;
        String actorName = actor != null ? actor.getName() + "(" + actor.getUniqueId() + ")" : "SYSTEM";
        String line = "[" + AUDIT_TIME_FMT.format(Instant.now()) + "] "
                + actorName + " | owner=" + ownerId + " | bag=" + invId
                + " | action=" + action + " | slot=" + slot + " | " + details + System.lineSeparator();
        plugin.getPlatformScheduler().runAsync(() -> {
            try {
                Files.createDirectories(auditLogFile.getParent());
                Files.writeString(auditLogFile, line, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                plugin.getLogger().log(Level.WARNING, "Failed writing stats-inventories audit log", e);
            }
        });
    }

    /**
     * Migrates all records from {@code fromType} (YAML/SQLITE/MYSQL) to {@code toType},
     * backing up local file/directory data first when applicable.
     */
    public void migrateStorage(CommandSender sender, String fromTypeRaw, String toTypeRaw) {
        String fromType = fromTypeRaw.trim().toUpperCase(Locale.ROOT);
        String toType = toTypeRaw.trim().toUpperCase(Locale.ROOT);
        if (fromType.equals(toType)) {
            plugin.getMessageManager().send(sender, "statsinv-migrate-same");
            return;
        }

        plugin.getPlatformScheduler().runAsync(() -> {
            Path basePath = plugin.getDataFolder().toPath();
            String timestamp = String.valueOf(System.currentTimeMillis());

            StatsInventoryStorage source = buildStorageForType(fromType, basePath);
            StatsInventoryStorage target = buildStorageForType(toType, basePath);
            if (source == null || target == null) {
                plugin.getPlatformScheduler().runGlobal(() ->
                        plugin.getMessageManager().send(sender, "statsinv-migrate-invalid-type"));
                return;
            }

            try {
                // Backup local target before writing
                if ("YAML".equals(toType)) {
                    Path yamlDir = basePath.resolve("stats-inventories-data");
                    if (Files.exists(yamlDir)) {
                        Path backupDir = basePath.resolve("stats-inventories-data-backup-" + timestamp);
                        copyDirectory(yamlDir, backupDir);
                    }
                } else if ("SQLITE".equals(toType)) {
                    Path dbFile = basePath.resolve("stats-inventories.db");
                    if (Files.exists(dbFile)) {
                        Files.copy(dbFile, basePath.resolve("stats-inventories-backup-" + timestamp + ".db"));
                    }
                }

                source.initialize();
                target.initialize();
                List<StatsInventoryData> all = source.loadAllRecords();
                int migrated = 0;
                for (StatsInventoryData rec : all) {
                    rec.markDirty();
                    if (target.saveInventory(rec)) {
                        migrated++;
                    }
                }
                final int count = migrated;
                plugin.getPlatformScheduler().runGlobal(() ->
                        plugin.getMessageManager().send(sender, "statsinv-migrate-success",
                                Map.of("%count%", String.valueOf(count), "%from%", fromType, "%to%", toType)));
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Migration failed from " + fromType + " to " + toType, e);
                plugin.getPlatformScheduler().runGlobal(() ->
                        plugin.getMessageManager().send(sender, "statsinv-migrate-failed",
                                Map.of("%error%", e.getMessage() != null ? e.getMessage() : "unknown")));
            } finally {
                source.shutdown();
                target.shutdown();
            }
        });
    }

    private StatsInventoryStorage buildStorageForType(String type, Path basePath) {
        return switch (type) {
            case "YAML" -> new YamlStatsInventoryStorage(
                    basePath.resolve("stats-inventories-data"),
                    pdcManager, registry, itemBuilder, plugin.getLogger());
            case "SQLITE" -> new SqlStatsInventoryStorage(
                    false, basePath.resolve("stats-inventories.db"), null,
                    pdcManager, registry, itemBuilder, plugin.getLogger());
            case "MYSQL" -> new SqlStatsInventoryStorage(
                    true, null, plugin.getConfig().getConfigurationSection("stats-inventories.storage.mysql"),
                    pdcManager, registry, itemBuilder, plugin.getLogger());
            default -> null;
        };
    }

    private void copyDirectory(Path source, Path target) throws IOException {
        Files.walk(source).forEach(src -> {
            Path dest = target.resolve(source.relativize(src));
            try {
                if (Files.isDirectory(src)) {
                    Files.createDirectories(dest);
                } else {
                    Files.copy(src, dest);
                }
            } catch (IOException ignored) {}
        });
    }

    // ==================== DYNAMIC COMMAND ALIASES ====================

    private void registerCommandAliases() {
        CommandMap map = getCommandMap();
        if (map == null) return;
        for (Map.Entry<String, String> entry : configManager.getAliasToId().entrySet()) {
            String alias = entry.getKey();
            String invId = entry.getValue();
            StatsInventoryDefinition def = configManager.getDefinition(invId);
            if (def == null) continue;

            BukkitCommand cmd = new BukkitCommand(alias) {
                @Override
                public boolean execute(CommandSender sender, String label, String[] args) {
                    if (!(sender instanceof Player player)) {
                        plugin.getMessageManager().send(sender, "player-only");
                        return true;
                    }
                    openInventory(player, player.getUniqueId(), player.getName(), invId);
                    return true;
                }
            };
            cmd.setDescription("Open RoyItems virtual inventory: " + invId);
            if (def.getPermission() != null && !def.getPermission().isBlank()) {
                cmd.setPermission(def.getPermission());
            }
            map.register("royitems", cmd);
            registeredAliases.add(alias);
        }
        syncCommandsSafely();
    }

    private void unregisterCommandAliases() {
        CommandMap map = getCommandMap();
        if (map != null) {
            for (String alias : registeredAliases) {
                unregisterCommand(map, alias);
            }
        }
        registeredAliases.clear();
    }

    @SuppressWarnings("unchecked")
    private void unregisterCommand(CommandMap map, String cmdName) {
        try {
            Field knownCommandsField = null;
            Class<?> clazz = map.getClass();
            while (clazz != null) {
                try {
                    knownCommandsField = clazz.getDeclaredField("knownCommands");
                    break;
                } catch (NoSuchFieldException ignored) {
                    clazz = clazz.getSuperclass();
                }
            }
            if (knownCommandsField != null) {
                knownCommandsField.setAccessible(true);
                Map<String, Command> known = (Map<String, Command>) knownCommandsField.get(map);
                if (known != null) {
                    known.remove(cmdName);
                    known.remove("royitems:" + cmdName);
                }
            }
        } catch (Throwable ignored) {}
    }

    private CommandMap getCommandMap() {
        try {
            return Bukkit.getServer().getCommandMap();
        } catch (Throwable t) {
            try {
                Field f = Bukkit.getServer().getClass().getDeclaredField("commandMap");
                f.setAccessible(true);
                return (CommandMap) f.get(Bukkit.getServer());
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    private void syncCommandsSafely() {
        if (plugin == null || !plugin.isEnabled()) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                p.updateCommands();
            } catch (Throwable ignored) {}
        }
    }

    public static String formatNumber(double value) {
        return new java.text.DecimalFormat("#,##0.##").format(value);
    }

    public RoyItems getPlugin() { return plugin; }
    public ItemRegistry getRegistry() { return registry; }
    public ItemPDCManager getPdcManager() { return pdcManager; }
    public ItemBuilder getItemBuilder() { return itemBuilder; }
    public IntegrationManager getIntegration() { return integration; }
    public StatsInventoryConfigManager getConfigManager() { return configManager; }
    public StatsInventoryStorage getStorage() { return storage; }
    public boolean isShuttingDownOrReloading() { return shuttingDownOrReloading; }
}
