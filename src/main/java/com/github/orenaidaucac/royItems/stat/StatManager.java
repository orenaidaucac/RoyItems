package com.github.orenaidaucac.royItems.stat;

import com.github.orenaidaucac.royItems.item.ItemBuilder;
import com.github.orenaidaucac.royItems.item.ItemDefinition;
import com.github.orenaidaucac.royItems.item.ItemPDCManager;
import com.github.orenaidaucac.royItems.item.ItemRegistry;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.mechanics.RequirementChecker;
import com.github.orenaidaucac.royItems.tier_set.ItemSetManager;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Event-driven Stat Manager that computes and caches player stats from equipped items,
 * inventory talismans, slotted gems, and set bonuses, and dynamically synchronizes
 * Minecraft AttributeInstances on the Player entity.
 */
public class StatManager {

    private final ItemRegistry registry;
    private final ItemPDCManager pdcManager;
    private final ItemSetManager setManager;
    private RequirementChecker requirementChecker;
    private PermissionStatManager permissionStatManager;
    private com.github.orenaidaucac.royItems.lore.DynamicLoreEngine dynamicLoreEngine;
    private com.github.orenaidaucac.royItems.tier_set.SetBonusNotificationManager notificationManager;
    private com.github.orenaidaucac.royItems.statsinv.StatsInventoryManager statsInventoryManager;
    private final Map<UUID, PlayerStatCache> playerCaches = new ConcurrentHashMap<>();
    private final Map<UUID, Set<Attribute>> playerAppliedVanillaAttrs = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Integer>> playerSetCounts = new ConcurrentHashMap<>();
    private final Map<UUID, Set<String>> playerActiveSets = new ConcurrentHashMap<>();

    // NamespacedKeys for standard StatType attributes
    private static final NamespacedKey KEY_HEALTH_FLAT = new NamespacedKey("royitems", "stat_max_health_flat");
    private static final NamespacedKey KEY_HEALTH_PERCENT = new NamespacedKey("royitems", "stat_max_health_percent");

    private static final NamespacedKey KEY_SPEED_FLAT = new NamespacedKey("royitems", "stat_movement_speed_flat");
    private static final NamespacedKey KEY_SPEED_PERCENT = new NamespacedKey("royitems", "stat_movement_speed_percent");

    private static final NamespacedKey KEY_ATTACK_SPEED_FLAT = new NamespacedKey("royitems", "stat_attack_speed_flat");
    private static final NamespacedKey KEY_ATTACK_SPEED_PERCENT = new NamespacedKey("royitems", "stat_attack_speed_percent");

    private static final NamespacedKey KEY_ARMOR_FLAT = new NamespacedKey("royitems", "stat_armor_flat");
    private static final NamespacedKey KEY_ARMOR_PERCENT = new NamespacedKey("royitems", "stat_armor_percent");

    private static final NamespacedKey KEY_ARMOR_TOUGHNESS_FLAT = new NamespacedKey("royitems", "stat_armor_toughness_flat");
    private static final NamespacedKey KEY_ARMOR_TOUGHNESS_PERCENT = new NamespacedKey("royitems", "stat_armor_toughness_percent");

    private static final NamespacedKey KEY_KNOCKBACK_FLAT = new NamespacedKey("royitems", "stat_knockback_resistance_flat");
    private static final NamespacedKey KEY_KNOCKBACK_PERCENT = new NamespacedKey("royitems", "stat_knockback_resistance_percent");

    private static final NamespacedKey KEY_ATTACK_DAMAGE_FLAT = new NamespacedKey("royitems", "stat_attack_damage_flat");
    private static final NamespacedKey KEY_ATTACK_DAMAGE_PERCENT = new NamespacedKey("royitems", "stat_attack_damage_percent");

    public StatManager(ItemRegistry registry, ItemPDCManager pdcManager, ItemSetManager setManager) {
        this.registry = registry;
        this.pdcManager = pdcManager;
        this.setManager = setManager;
    }

    public void setRequirementChecker(RequirementChecker requirementChecker) {
        this.requirementChecker = requirementChecker;
    }

    public void setPermissionStatManager(PermissionStatManager permissionStatManager) {
        this.permissionStatManager = permissionStatManager;
    }

    public PermissionStatManager getPermissionStatManager() {
        return permissionStatManager;
    }

    public void setDynamicLoreEngine(com.github.orenaidaucac.royItems.lore.DynamicLoreEngine dynamicLoreEngine) {
        this.dynamicLoreEngine = dynamicLoreEngine;
    }

    public com.github.orenaidaucac.royItems.lore.DynamicLoreEngine getDynamicLoreEngine() {
        return dynamicLoreEngine;
    }

    public void setNotificationManager(com.github.orenaidaucac.royItems.tier_set.SetBonusNotificationManager notificationManager) {
        this.notificationManager = notificationManager;
    }

    public com.github.orenaidaucac.royItems.tier_set.SetBonusNotificationManager getNotificationManager() {
        return notificationManager;
    }

    public void setStatsInventoryManager(com.github.orenaidaucac.royItems.statsinv.StatsInventoryManager statsInventoryManager) {
        this.statsInventoryManager = statsInventoryManager;
    }

    public com.github.orenaidaucac.royItems.statsinv.StatsInventoryManager getStatsInventoryManager() {
        return statsInventoryManager;
    }

    public void collectItemStatsInto(ItemStack item, Map<StatType, StatModifier> target) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta() || target == null) return;
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (!pdcManager.isRoyItem(meta)) return;
        ItemType type = pdcManager.getType(meta);
        if (type == null) return;
        PlayerStatCache tmp = new PlayerStatCache();
        processItemMeta(meta, type, tmp, new HashMap<>(), null);
        for (Map.Entry<StatType, StatModifier> entry : tmp.getStats().entrySet()) {
            StatModifier m = entry.getValue();
            if (Math.abs(m.getFlat()) > 0.00001 || Math.abs(m.getPercent()) > 0.00001) {
                target.computeIfAbsent(entry.getKey(), k -> new StatModifier(0, 0)).add(m);
            }
        }
    }

    public int getEquippedSetPieceCount(Player player, String setId) {
        if (player == null || setId == null) return 0;
        Map<String, Integer> counts = playerSetCounts.get(player.getUniqueId());
        return counts != null ? counts.getOrDefault(setId.toLowerCase(), 0) : 0;
    }

    public boolean isSetBonusActive(Player player, String setId) {
        if (player == null || setId == null) return false;
        Set<String> active = playerActiveSets.get(player.getUniqueId());
        return active != null && active.contains(setId.toLowerCase());
    }

    public Set<String> getActiveItemSets(Player player) {
        if (player == null) return Collections.emptySet();
        Set<String> active = playerActiveSets.get(player.getUniqueId());
        return active != null ? active : Collections.emptySet();
    }

    public PlayerStatCache getCache(Player player) {
        if (player == null) return new PlayerStatCache();
        return playerCaches.computeIfAbsent(player.getUniqueId(), k -> new PlayerStatCache());
    }

    public void removePlayer(UUID uuid) {
        playerCaches.remove(uuid);
        playerAppliedVanillaAttrs.remove(uuid);
        playerSetCounts.remove(uuid);
        playerActiveSets.remove(uuid);
        if (permissionStatManager != null) {
            permissionStatManager.invalidate(uuid);
        }
        if (notificationManager != null) {
            notificationManager.cleanupPlayer(uuid);
        }
    }

    /**
     * Recalculates all stats for a player based on equipment, gems, talismans, and sets,
     * and synchronizes the Bukkit attributes on the Player entity.
     */
    public void recalculate(Player player) {
        if (player == null || !player.isValid()) return;

        PlayerStatCache cache = getCache(player);
        cache.reset();

        PlayerInventory inv = player.getInventory();
        Map<String, Integer> setCounts = new HashMap<>();

        // 1. Process Main Hand (only equipment types valid for MAIN_HAND)
        processEquippedItem(inv.getItemInMainHand(), org.bukkit.inventory.EquipmentSlot.HAND, cache, setCounts, player);

        // 2. Process Off Hand (only equipment types valid for OFF_HAND)
        processEquippedItem(inv.getItemInOffHand(), org.bukkit.inventory.EquipmentSlot.OFF_HAND, cache, setCounts, player);

        // 3. Process Armor pieces in their explicit armor slots
        processEquippedItem(inv.getHelmet(), org.bukkit.inventory.EquipmentSlot.HEAD, cache, setCounts, player);
        processEquippedItem(inv.getChestplate(), org.bukkit.inventory.EquipmentSlot.CHEST, cache, setCounts, player);
        processEquippedItem(inv.getLeggings(), org.bukkit.inventory.EquipmentSlot.LEGS, cache, setCounts, player);
        processEquippedItem(inv.getBoots(), org.bukkit.inventory.EquipmentSlot.FEET, cache, setCounts, player);

        // 4. Process Inventory-Passive items (TALISMAN & PET) once from storage contents
        int maxMainPets = -1;
        boolean allowDupMainPetId = false;
        if (statsInventoryManager != null && statsInventoryManager.getPlugin() != null) {
            var cfg = statsInventoryManager.getPlugin().getConfig();
            maxMainPets = cfg.getInt("pet-stats.max-active-in-main-inventory", -1);
            allowDupMainPetId = cfg.getBoolean("pet-stats.allow-duplicate-id-in-main-inventory", false);
        }
        Set<String> mainPassiveIds = new HashSet<>();
        Set<String> seenMainPetIds = new HashSet<>();
        int activeMainPets = 0;

        for (ItemStack item : inv.getStorageContents()) {
            if (item == null || item.getType().isAir() || !pdcManager.isRoyItem(item)) continue;
            ItemType t = pdcManager.getType(item);
            String id = pdcManager.getId(item);
            if (t == null || !t.isInventoryPassive() || id == null) continue;

            if (t == ItemType.PET) {
                String lowerId = id.toLowerCase(Locale.ROOT);
                if (!allowDupMainPetId && !seenMainPetIds.add(lowerId)) {
                    continue;
                }
                if (maxMainPets >= 0 && activeMainPets >= maxMainPets) {
                    continue;
                }
                activeMainPets++;
            }

            processPassiveInventoryItem(item, cache, setCounts, player);
            mainPassiveIds.add(id.toLowerCase(Locale.ROOT));
        }

        // 4.5. Process Virtual Stats Inventories (TALISMAN & PET bags)
        if (statsInventoryManager != null && statsInventoryManager.isEnabled()) {
            boolean allowDupMain = statsInventoryManager.isAllowDuplicateWithMainInventory();
            for (Map.Entry<String, com.github.orenaidaucac.royItems.statsinv.StatsInventoryData> entry :
                    statsInventoryManager.getCachedPlayerBags(player.getUniqueId()).entrySet()) {
                com.github.orenaidaucac.royItems.statsinv.StatsInventoryDefinition bagDef =
                        statsInventoryManager.getConfigManager().getDefinition(entry.getKey());
                if (bagDef == null) continue;
                com.github.orenaidaucac.royItems.statsinv.StatsInventoryData bagData = entry.getValue();
                PlayerStatCache bagCache = new PlayerStatCache();

                for (Map.Entry<Integer, ItemStack> slotEntry : bagData.getItems().entrySet()) {
                    if (!bagDef.getItemSlots().containsKey(slotEntry.getKey())) continue;
                    ItemStack vItem = slotEntry.getValue();
                    if (vItem == null || vItem.getType().isAir() || !vItem.hasItemMeta()) continue;
                    org.bukkit.inventory.meta.ItemMeta vMeta = vItem.getItemMeta();
                    if (!pdcManager.isRoyItem(vMeta)) continue;
                    ItemType vType = pdcManager.getType(vMeta);
                    String vId = pdcManager.getId(vMeta);
                    if (vType == null || vId == null) continue;
                    if (!allowDupMain && mainPassiveIds.contains(vId.toLowerCase(Locale.ROOT))) {
                        continue;
                    }
                    processItemMeta(vMeta, vType, bagCache, setCounts, player);
                }

                for (com.github.orenaidaucac.royItems.statsinv.StatsInventoryDefinition.ResonanceBonus bonus :
                        statsInventoryManager.getActiveResonanceBonuses(bagDef, bagData)) {
                    for (Map.Entry<StatType, StatModifier> s : bonus.getStats().entrySet()) {
                        bagCache.addStat(s.getKey(), s.getValue());
                    }
                }

                for (Map.Entry<StatType, Double> cap : bagDef.getStatCaps().entrySet()) {
                    StatModifier mod = bagCache.getStats().get(cap.getKey());
                    if (mod != null && mod.getFlat() > cap.getValue()) {
                        mod.setFlat(cap.getValue());
                    }
                }

                for (Map.Entry<StatType, StatModifier> st : bagCache.getStats().entrySet()) {
                    cache.addStat(st.getKey(), st.getValue());
                }
                for (Map.Entry<Attribute, StatModifier> va : bagCache.getVanillaAttributes().entrySet()) {
                    cache.addVanillaAttribute(va.getKey(), va.getValue());
                }
            }
        }

        // 5. Apply Item Set Bonuses
        Set<String> newActiveSets = new HashSet<>();
        if (setManager != null) {
            setManager.applySetBonuses(setCounts, cache);
            for (Map.Entry<String, Integer> entry : setCounts.entrySet()) {
                if (setManager.isSetBonusActive(entry.getKey(), entry.getValue())) {
                    newActiveSets.add(entry.getKey().toLowerCase());
                }
            }
        }
        playerSetCounts.put(player.getUniqueId(), Collections.unmodifiableMap(new HashMap<>(setCounts)));
        playerActiveSets.put(player.getUniqueId(), Collections.unmodifiableSet(newActiveSets));

        // 5.2. Synchronize dynamic item set lore across player's inventory & equipment
        synchronizePlayerSetLore(player, newActiveSets);

        // 5.3. Handle set bonus activation / deactivation notifications (debounced)
        if (notificationManager != null) {
            notificationManager.handleActiveSetsChanged(player, newActiveSets, this);
        }

        // 5.5. Apply Permission Stats (independent of equipment)
        if (permissionStatManager != null && permissionStatManager.isEnabled()) {
            permissionStatManager.applyToCache(player, cache);
        }

        // 6. Apply attributes directly to Player entity
        applyAttributes(player, cache);
    }

    private void processEquippedItem(ItemStack item, org.bukkit.inventory.EquipmentSlot slot,
                                     PlayerStatCache cache, Map<String, Integer> setCounts, Player player) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return;
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (!pdcManager.isRoyItem(meta)) return;
        ItemType type = pdcManager.getType(meta);
        if (type == null || !type.isValidEquipmentSlot(slot, item.getType())) return;
        processItemMeta(meta, type, cache, setCounts, player);
    }

    private void processPassiveInventoryItem(ItemStack item, PlayerStatCache cache,
                                             Map<String, Integer> setCounts, Player player) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return;
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (!pdcManager.isRoyItem(meta)) return;
        ItemType type = pdcManager.getType(meta);
        if (type == null || !type.isInventoryPassive()) return;
        processItemMeta(meta, type, cache, setCounts, player);
    }

    private void processItemMeta(org.bukkit.inventory.meta.ItemMeta meta, ItemType type,
                                 PlayerStatCache cache, Map<String, Integer> setCounts, Player player) {
        String id = pdcManager.getId(meta);
        ItemDefinition def = registry.get(type, id);
        if (def == null) return;
        if (com.github.orenaidaucac.royItems.mechanics.ExpirationManager.isExpired(pdcManager, meta)) {
            return;
        }

        // Check player usage requirements (level, class, permissions)
        if (player != null && requirementChecker != null && !requirementChecker.canUse(player, def)) {
            return;
        }

        // Base item stats
        if (def.getStats() != null) {
            for (Map.Entry<StatType, StatModifier> entry : def.getStats().entrySet()) {
                cache.addStat(entry.getKey(), entry.getValue());
            }
        }

        // Custom vanilla attributes
        if (def.getVanillaAttributes() != null) {
            for (Map.Entry<Attribute, StatModifier> entry : def.getVanillaAttributes().entrySet()) {
                cache.addVanillaAttribute(entry.getKey(), entry.getValue());
            }
        }

        // Slotted gems stats (only matching base stats by default)
        boolean onlyMatchingBase = true;
        if (statsInventoryManager != null && statsInventoryManager.getPlugin() != null) {
            onlyMatchingBase = statsInventoryManager.getPlugin().getConfig()
                    .getBoolean("gem-socketing.only-matching-base-stats", true);
        }
        String socketsRaw = pdcManager.getSocketsData(meta);
        if (socketsRaw != null && !socketsRaw.isEmpty()) {
            List<String> slotted = ItemBuilder.deserializeSockets(socketsRaw);
            for (String gemId : slotted) {
                if (gemId == null || gemId.isEmpty()) continue;
                ItemDefinition gemDef = com.github.orenaidaucac.royItems.socket.GemSocketManager
                        .resolveGemDefinition(registry, gemId);
                if (gemDef != null) {
                    if (gemDef.getGemStats() != null) {
                        for (Map.Entry<StatType, StatModifier> gemEntry : gemDef.getGemStats().entrySet()) {
                            if (onlyMatchingBase) {
                                StatModifier baseMod = def.getStats() != null ? def.getStats().get(gemEntry.getKey()) : null;
                                if (baseMod == null || baseMod.isEmpty()) continue;
                            }
                            cache.addStat(gemEntry.getKey(), gemEntry.getValue());
                        }
                    }
                    if (gemDef.getVanillaAttributes() != null) {
                        for (Map.Entry<Attribute, StatModifier> vaEntry : gemDef.getVanillaAttributes().entrySet()) {
                            if (onlyMatchingBase) {
                                StatModifier baseAttr = def.getVanillaAttributes() != null
                                        ? def.getVanillaAttributes().get(vaEntry.getKey()) : null;
                                if (baseAttr == null || baseAttr.isEmpty()) continue;
                            }
                            cache.addVanillaAttribute(vaEntry.getKey(), vaEntry.getValue());
                        }
                    }
                }
            }
        }

        // Track Set items
        if (def.getItemSet() != null && !def.getItemSet().isEmpty()) {
            setCounts.put(def.getItemSet(), setCounts.getOrDefault(def.getItemSet(), 0) + 1);
        }
    }

    /**
     * Scans and updates dynamic lore for set items in the player's equipment and inventory
     * whenever their active set bonus status changes.
     */
    public void synchronizePlayerSetLore(Player player, Set<String> activeSets) {
        if (player == null || dynamicLoreEngine == null) return;
        PlayerInventory inv = player.getInventory();

        // 1. Armor contents
        ItemStack[] armor = inv.getArmorContents();
        if (checkAndSyncSetLore(armor, activeSets, player)) {
            inv.setArmorContents(armor);
        }

        // 2. Main hand
        ItemStack mainHand = inv.getItemInMainHand();
        if (syncSingleItemSetLore(mainHand, activeSets, player)) {
            inv.setItemInMainHand(mainHand);
        }

        // 3. Off hand
        ItemStack offHand = inv.getItemInOffHand();
        if (syncSingleItemSetLore(offHand, activeSets, player)) {
            inv.setItemInOffHand(offHand);
        }

        // 4. Storage contents
        ItemStack[] storage = inv.getStorageContents();
        if (checkAndSyncSetLore(storage, activeSets, player)) {
            inv.setStorageContents(storage);
        }
    }

    private boolean checkAndSyncSetLore(ItemStack[] items, Set<String> activeSets, Player player) {
        if (items == null) return false;
        boolean anyChanged = false;
        for (ItemStack item : items) {
            if (syncSingleItemSetLore(item, activeSets, player)) {
                anyChanged = true;
            }
        }
        return anyChanged;
    }

    private boolean syncSingleItemSetLore(ItemStack item, Set<String> activeSets, Player player) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        if (pdcManager == null) return false;

        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (!pdcManager.isRoyItem(meta)) return false;

        ItemType type = pdcManager.getType(meta);
        String id = pdcManager.getId(meta);
        ItemDefinition def = registry.get(type, id);
        if (def == null || def.getItemSet() == null || def.getItemSet().isEmpty()) return false;

        String setId = def.getItemSet().toLowerCase();
        boolean shouldBeActive = activeSets.contains(setId);
        String targetState = shouldBeActive ? "active" : "inactive";
        String currentState = pdcManager.getSetState(meta);

        if (!targetState.equalsIgnoreCase(currentState)) {
            return dynamicLoreEngine.synchronizeItemSetLore(item, shouldBeActive, player);
        }
        return false;
    }

    /**
     * Applies computed stats and custom attributes directly to the player entity.
     */
    public void applyAttributes(Player player, PlayerStatCache cache) {
        if (player == null || !player.isValid()) return;

        // 1. MAX_HEALTH
        applyHealthAttribute(player, cache);

        // 2. MOVEMENT_SPEED
        applyAttributeModifier(player, StatType.MOVEMENT_SPEED.getVanillaAttribute(),
                KEY_SPEED_FLAT, KEY_SPEED_PERCENT,
                cache.getFlat(StatType.MOVEMENT_SPEED), cache.getPercent(StatType.MOVEMENT_SPEED));

        // 3. ATTACK_SPEED
        applyAttributeModifier(player, StatType.ATTACK_SPEED.getVanillaAttribute(),
                KEY_ATTACK_SPEED_FLAT, KEY_ATTACK_SPEED_PERCENT,
                cache.getFlat(StatType.ATTACK_SPEED), cache.getPercent(StatType.ATTACK_SPEED));

        // 4. ARMOR
        applyAttributeModifier(player, StatType.ARMOR.getVanillaAttribute(),
                KEY_ARMOR_FLAT, KEY_ARMOR_PERCENT,
                cache.getFlat(StatType.ARMOR), cache.getPercent(StatType.ARMOR));

        // 5. ARMOR_TOUGHNESS
        applyAttributeModifier(player, StatType.ARMOR_TOUGHNESS.getVanillaAttribute(),
                KEY_ARMOR_TOUGHNESS_FLAT, KEY_ARMOR_TOUGHNESS_PERCENT,
                cache.getFlat(StatType.ARMOR_TOUGHNESS), cache.getPercent(StatType.ARMOR_TOUGHNESS));

        // 6. KNOCKBACK_RESISTANCE
        applyAttributeModifier(player, StatType.KNOCKBACK_RESISTANCE.getVanillaAttribute(),
                KEY_KNOCKBACK_FLAT, KEY_KNOCKBACK_PERCENT,
                cache.getFlat(StatType.KNOCKBACK_RESISTANCE), cache.getPercent(StatType.KNOCKBACK_RESISTANCE));

        // 7. ATTACK_DAMAGE
        applyAttributeModifier(player, StatType.ATTACK_DAMAGE.getVanillaAttribute(),
                KEY_ATTACK_DAMAGE_FLAT, KEY_ATTACK_DAMAGE_PERCENT,
                cache.getFlat(StatType.ATTACK_DAMAGE), cache.getPercent(StatType.ATTACK_DAMAGE));

        // 8. Custom Vanilla Attributes (e.g. generic.scale, step_height, etc.)
        applyCustomVanillaAttributes(player, cache);
    }

    private void applyHealthAttribute(Player player, PlayerStatCache cache) {
        Attribute attr = StatType.MAX_HEALTH.getVanillaAttribute();
        if (attr == null) return;
        AttributeInstance instance = player.getAttribute(attr);
        if (instance == null) return;

        double oldMaxHealth = instance.getValue();
        double currentHealth = player.getHealth();

        removeModifierSafely(instance, KEY_HEALTH_FLAT);
        removeModifierSafely(instance, KEY_HEALTH_PERCENT);

        double flat = cache.getFlat(StatType.MAX_HEALTH);
        double percent = cache.getPercent(StatType.MAX_HEALTH);

        if (Math.abs(flat) > 0.0001) {
            instance.addTransientModifier(new AttributeModifier(KEY_HEALTH_FLAT, flat, AttributeModifier.Operation.ADD_NUMBER));
        }
        if (Math.abs(percent) > 0.0001) {
            instance.addTransientModifier(new AttributeModifier(KEY_HEALTH_PERCENT, percent, AttributeModifier.Operation.ADD_SCALAR));
        }

        double newMaxHealth = instance.getValue();
        if (newMaxHealth < 1.0) newMaxHealth = 1.0;

        if (player.isValid() && !player.isDead() && currentHealth > 0.0) {
            if (newMaxHealth > oldMaxHealth) {
                double diff = newMaxHealth - oldMaxHealth;
                player.setHealth(Math.min(newMaxHealth, currentHealth + diff));
            } else if (newMaxHealth < oldMaxHealth) {
                if (currentHealth > newMaxHealth) {
                    player.setHealth(newMaxHealth);
                }
            }
        }
    }

    private void applyAttributeModifier(Player player, Attribute attr, NamespacedKey flatKey, NamespacedKey percentKey, double flat, double percent) {
        if (attr == null) return;
        AttributeInstance instance = player.getAttribute(attr);
        if (instance == null) return;

        removeModifierSafely(instance, flatKey);
        removeModifierSafely(instance, percentKey);

        if (Math.abs(flat) > 0.0001) {
            instance.addTransientModifier(new AttributeModifier(flatKey, flat, AttributeModifier.Operation.ADD_NUMBER));
        }
        if (Math.abs(percent) > 0.0001) {
            instance.addTransientModifier(new AttributeModifier(percentKey, percent, AttributeModifier.Operation.ADD_SCALAR));
        }
    }

    private void removeModifierSafely(AttributeInstance instance, NamespacedKey key) {
        if (instance == null || key == null) return;
        try {
            instance.removeModifier(key);
        } catch (Throwable ignored) {}
        try {
            for (AttributeModifier mod : new ArrayList<>(instance.getModifiers())) {
                if (key.equals(mod.getKey())) {
                    instance.removeModifier(mod);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void applyCustomVanillaAttributes(Player player, PlayerStatCache cache) {
        UUID uuid = player.getUniqueId();
        Set<Attribute> previouslyApplied = playerAppliedVanillaAttrs.getOrDefault(uuid, Collections.emptySet());
        Set<Attribute> currentlyApplied = new HashSet<>();

        // Remove old attributes that are no longer present
        for (Attribute oldAttr : previouslyApplied) {
            if (!cache.getVanillaAttributes().containsKey(oldAttr)) {
                AttributeInstance instance = player.getAttribute(oldAttr);
                if (instance != null) {
                    String cleanKey = oldAttr.getKey().getKey().replace('.', '_');
                    removeModifierSafely(instance, new NamespacedKey("royitems", "attr_" + cleanKey + "_flat"));
                    removeModifierSafely(instance, new NamespacedKey("royitems", "attr_" + cleanKey + "_percent"));
                }
            }
        }

        // Apply new/updated custom attributes
        for (Map.Entry<Attribute, StatModifier> entry : cache.getVanillaAttributes().entrySet()) {
            Attribute attr = entry.getKey();
            StatModifier mod = entry.getValue();
            if (attr == null || mod == null || mod.isEmpty()) continue;

            AttributeInstance instance = player.getAttribute(attr);
            if (instance == null) continue;

            String cleanKey = attr.getKey().getKey().replace('.', '_');
            NamespacedKey flatKey = new NamespacedKey("royitems", "attr_" + cleanKey + "_flat");
            NamespacedKey percentKey = new NamespacedKey("royitems", "attr_" + cleanKey + "_percent");

            removeModifierSafely(instance, flatKey);
            removeModifierSafely(instance, percentKey);

            if (Math.abs(mod.getFlat()) > 0.0001) {
                instance.addTransientModifier(new AttributeModifier(flatKey, mod.getFlat(), AttributeModifier.Operation.ADD_NUMBER));
            }
            if (Math.abs(mod.getPercent()) > 0.0001) {
                instance.addTransientModifier(new AttributeModifier(percentKey, mod.getPercent(), AttributeModifier.Operation.ADD_SCALAR));
            }
            currentlyApplied.add(attr);
        }

        if (currentlyApplied.isEmpty()) {
            playerAppliedVanillaAttrs.remove(uuid);
        } else {
            playerAppliedVanillaAttrs.put(uuid, currentlyApplied);
        }
    }

    /**
     * Cleans up all RoyItems modifiers from a player entity (e.g. on quit or plugin disable).
     */
    public void cleanupPlayer(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        playerCaches.remove(uuid);
        if (permissionStatManager != null) {
            permissionStatManager.invalidate(uuid);
        }

        try {
            cleanAttribute(player, StatType.MAX_HEALTH.getVanillaAttribute(), KEY_HEALTH_FLAT, KEY_HEALTH_PERCENT);
            cleanAttribute(player, StatType.MOVEMENT_SPEED.getVanillaAttribute(), KEY_SPEED_FLAT, KEY_SPEED_PERCENT);
            cleanAttribute(player, StatType.ATTACK_SPEED.getVanillaAttribute(), KEY_ATTACK_SPEED_FLAT, KEY_ATTACK_SPEED_PERCENT);
            cleanAttribute(player, StatType.ARMOR.getVanillaAttribute(), KEY_ARMOR_FLAT, KEY_ARMOR_PERCENT);
            cleanAttribute(player, StatType.ARMOR_TOUGHNESS.getVanillaAttribute(), KEY_ARMOR_TOUGHNESS_FLAT, KEY_ARMOR_TOUGHNESS_PERCENT);
            cleanAttribute(player, StatType.KNOCKBACK_RESISTANCE.getVanillaAttribute(), KEY_KNOCKBACK_FLAT, KEY_KNOCKBACK_PERCENT);
            cleanAttribute(player, StatType.ATTACK_DAMAGE.getVanillaAttribute(), KEY_ATTACK_DAMAGE_FLAT, KEY_ATTACK_DAMAGE_PERCENT);

            Set<Attribute> applied = playerAppliedVanillaAttrs.remove(uuid);
            if (applied != null) {
                for (Attribute attr : applied) {
                    AttributeInstance instance = player.getAttribute(attr);
                    if (instance != null) {
                        String cleanKey = attr.getKey().getKey().replace('.', '_');
                        removeModifierSafely(instance, new NamespacedKey("royitems", "attr_" + cleanKey + "_flat"));
                        removeModifierSafely(instance, new NamespacedKey("royitems", "attr_" + cleanKey + "_percent"));
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private void cleanAttribute(Player player, Attribute attr, NamespacedKey flatKey, NamespacedKey percentKey) {
        if (attr == null) return;
        AttributeInstance instance = player.getAttribute(attr);
        if (instance != null) {
            removeModifierSafely(instance, flatKey);
            removeModifierSafely(instance, percentKey);
        }
    }
}
