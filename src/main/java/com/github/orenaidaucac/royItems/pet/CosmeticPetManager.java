package com.github.orenaidaucac.royItems.pet;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.platform.PlatformScheduler;
import com.github.orenaidaucac.royItems.core.text.TextUtility;
import com.github.orenaidaucac.royItems.item.*;
import com.github.orenaidaucac.royItems.mechanics.ExpirationManager;
import com.github.orenaidaucac.royItems.pet.PetAnimationEngine.PlayerMotionState;
import com.github.orenaidaucac.royItems.pet.PetAnimationEngine.PoseResult;
import com.github.orenaidaucac.royItems.pet.PetCosmeticConfig.AnimationDefinition;
import com.github.orenaidaucac.royItems.tier_set.ItemTier;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.defaults.BukkitCommand;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Manages cosmetic {@link ItemDisplay} and optional {@link TextDisplay} PET companions
 * around online players across Paper, Purpur, Spigot, Bukkit, Leaf, and Folia.
 */
public class CosmeticPetManager {

    private static final String PDC_KEY_NAME = "cosmetic_pet";

    private static final class ActivePetSlot {
        String petId;
        String skinKey;
        ItemDisplay itemDisplay;
        TextDisplay nameDisplay;
        double lastScale = -1;
        Location lastLoc;
    }

    private static final class PlayerPetState {
        final List<ActivePetSlot> slots = new ArrayList<>();
        long lastMoveTick = 0;
        Location lastPlayerLoc;
        long skillReactUntil = 0;
        long showcaseUntil = 0;
        long showcaseCooldownUntil = 0;
        long combatUntil = 0;
        UUID lastCombatTargetUuid;
        int respawnCountWindow = 0;
        long respawnWindowStart = 0;
        long respawnBackoffUntil = 0;
        int visibleCount = 0;
    }

    private final RoyItems plugin;
    private final ItemRegistry registry;
    private final ItemPDCManager pdcManager;
    private final ItemBuilder itemBuilder;

    private final NamespacedKey cosmeticMarkerKey;
    private final String sessionToken = UUID.randomUUID().toString().substring(0, 8);

    private final PetCosmeticConfig config = new PetCosmeticConfig();
    private PetSettingsStorage storage;

    private final Map<UUID, PlayerPetSettings> settingsCache = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerPetState> activeStates = new ConcurrentHashMap<>();
    private final List<String> registeredAliases = new ArrayList<>();

    private PlatformScheduler.TaskHandle tickTask;
    private long tickCounter = 0L;
    private volatile boolean shuttingDown = false;

    public CosmeticPetManager(RoyItems plugin,
                              ItemRegistry registry,
                              ItemPDCManager pdcManager,
                              ItemBuilder itemBuilder) {
        this.plugin = plugin;
        this.registry = registry;
        this.pdcManager = pdcManager;
        this.itemBuilder = itemBuilder;
        this.cosmeticMarkerKey = new NamespacedKey(plugin, PDC_KEY_NAME);
    }

    public void initialize() {
        this.shuttingDown = false;
        loadConfigOnly();
        initStorage();
        registerCommandAliases();
        cleanupAllLoadedWorldsOrphans();
        startLoop();

        for (Player online : Bukkit.getOnlinePlayers()) {
            loadPlayerAsync(online);
        }
    }

    public void loadConfigOnly() {
        this.config.load(
                plugin.getConfig(),
                plugin.getDataFolder().toPath(),
                plugin.getLogger(),
                () -> plugin.getResource("pet-animations/_example-animation.yml")
        );
        for (PlayerPetSettings s : settingsCache.values()) {
            s.clampToConfig(config);
        }
    }

    private void initStorage() {
        String type = plugin.getConfig().getString("stats-inventories.storage.type", "YAML");
        this.storage = new PetSettingsStorage(
                type,
                plugin.getDataFolder().toPath(),
                plugin.getConfig().getConfigurationSection("stats-inventories.storage.mysql"),
                plugin.getLogger()
        );
        this.storage.initialize();
    }

    public void reload() {
        this.shuttingDown = true;
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        removeAllEntitiesSync();
        unregisterCommandAliases();
        if (storage != null) {
            storage.shutdown();
        }

        this.shuttingDown = false;
        loadConfigOnly();
        initStorage();
        registerCommandAliases();
        cleanupAllLoadedWorldsOrphans();
        startLoop();

        for (Player online : Bukkit.getOnlinePlayers()) {
            loadPlayerAsync(online);
        }
    }

    public void shutdown() {
        this.shuttingDown = true;
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        removeAllEntitiesSync();
        unregisterCommandAliases();
        if (storage != null) {
            for (PlayerPetSettings s : settingsCache.values()) {
                storage.save(s);
            }
            storage.shutdown();
        }
        settingsCache.clear();
        activeStates.clear();
    }

    public void loadPlayerAsync(Player player) {
        if (player == null || storage == null) return;
        UUID uuid = player.getUniqueId();
        plugin.getPlatformScheduler().runAsync(() -> {
            PlayerPetSettings loaded = storage.load(uuid, config);
            settingsCache.put(uuid, loaded);
        });
    }

    public void handlePlayerQuit(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        removeForPlayer(uuid);
        PlayerPetSettings s = settingsCache.remove(uuid);
        if (s != null && storage != null) {
            plugin.getPlatformScheduler().runAsync(() -> storage.save(s));
        }
    }

    public void saveSettingsAsync(PlayerPetSettings settings) {
        if (settings == null || storage == null) return;
        plugin.getPlatformScheduler().runAsync(() -> storage.save(settings));
    }

    public PlayerPetSettings getSettings(UUID uuid) {
        if (uuid == null) return new PlayerPetSettings(UUID.randomUUID(), config);
        return settingsCache.computeIfAbsent(uuid, k -> new PlayerPetSettings(k, config));
    }

    public PetCosmeticConfig getConfig() {
        return config;
    }

    public NamespacedKey getCosmeticMarkerKey() {
        return cosmeticMarkerKey;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    public int getVisiblePetCount(UUID uuid) {
        PlayerPetState st = activeStates.get(uuid);
        return st != null ? st.visibleCount : 0;
    }

    public void triggerSkillReaction(Player player) {
        if (player == null) return;
        PlayerPetState st = activeStates.get(player.getUniqueId());
        if (st != null) {
            st.skillReactUntil = System.currentTimeMillis() + 1200L;
        }
    }

    public void recordCombat(Player player, Entity target) {
        if (player == null) return;
        PlayerPetState st = activeStates.computeIfAbsent(player.getUniqueId(), k -> new PlayerPetState());
        st.combatUntil = System.currentTimeMillis() + (config.getCombatHideSeconds() * 1000L);
        if (target != null) {
            st.lastCombatTargetUuid = target.getUniqueId();
        }
    }

    public boolean triggerShowcase(Player player) {
        if (player == null) return false;
        PlayerPetState st = activeStates.computeIfAbsent(player.getUniqueId(), k -> new PlayerPetState());
        long now = System.currentTimeMillis();
        if (now < st.showcaseCooldownUntil) {
            long rem = (st.showcaseCooldownUntil - now + 999L) / 1000L;
            plugin.getMessageManager().send(player, "pet-showcase-cooldown", Map.of("%seconds%", String.valueOf(rem)));
            return false;
        }
        st.showcaseUntil = now + (config.getShowcaseDurationTicks() * 50L);
        st.showcaseCooldownUntil = now + (config.getShowcaseCooldownSeconds() * 1000L);
        plugin.getMessageManager().send(player, "pet-showcase-started");
        return true;
    }

    private void startLoop() {
        this.tickTask = plugin.getPlatformScheduler().runGlobalTimerHandle(handle -> {
            if (shuttingDown || !config.isEnabled()) return;
            tickCounter++;
            int updatesThisTick = 0;
            int maxUpdates = config.getMaxUpdatesPerTick();
            boolean lowTps = isLowTps();

            for (Player player : Bukkit.getOnlinePlayers()) {
                if (updatesThisTick >= maxUpdates) break;
                if (player == null || !player.isOnline()) continue;
                final boolean throttled = lowTps;
                plugin.getPlatformScheduler().runEntity(player, () -> updatePlayerPets(player, throttled));
                updatesThisTick++;
            }
        }, 1L, 1L);
    }

    private void updatePlayerPets(Player owner, boolean globalLowTps) {
        if (shuttingDown || !owner.isOnline() || !owner.isValid()) return;
        UUID uuid = owner.getUniqueId();
        PlayerPetSettings settings = getSettings(uuid);
        PlayerPetState state = activeStates.computeIfAbsent(uuid, k -> new PlayerPetState());

        if (shouldHideAllPets(owner, settings, state)) {
            clearPlayerSlots(state);
            state.visibleCount = 0;
            return;
        }

        List<ItemStack> activePetItems = collectVisiblePetItems(owner, settings);
        state.visibleCount = activePetItems.size();
        if (activePetItems.isEmpty()) {
            clearPlayerSlots(state);
            return;
        }

        // Check nearby viewers within viewDistance
        List<Player> nearbyViewers = getNearbyViewers(owner);
        boolean anyViewer = !nearbyViewers.isEmpty() || settings.isShowOwnPets();
        if (!anyViewer) {
            clearPlayerSlots(state);
            return;
        }

        // Motion tracking
        Location curLoc = owner.getLocation();
        boolean teleported = state.lastPlayerLoc != null
                && (!Objects.equals(state.lastPlayerLoc.getWorld(), curLoc.getWorld())
                || state.lastPlayerLoc.distanceSquared(curLoc) > 64.0);
        boolean moved = state.lastPlayerLoc == null
                || !Objects.equals(state.lastPlayerLoc.getWorld(), curLoc.getWorld())
                || state.lastPlayerLoc.distanceSquared(curLoc) > 0.0025;
        if (moved) {
            state.lastMoveTick = tickCounter;
        }
        state.lastPlayerLoc = curLoc.clone();

        boolean autoThrottle = globalLowTps
                || settings.isPerformanceMode()
                || nearbyViewers.size() > config.getAutoThrottleMaxViewers();

        int interval = moved ? config.getActiveUpdateIntervalTicks() : config.getIdleUpdateIntervalTicks();
        if (autoThrottle) interval = Math.max(interval, 4);

        boolean sizeChanged = state.slots.size() != activePetItems.size();
        if (!teleported && !sizeChanged && (tickCounter % interval != 0)) {
            return;
        }

        // Sync slot count cleanly
        while (state.slots.size() > activePetItems.size()) {
            ActivePetSlot removed = state.slots.remove(state.slots.size() - 1);
            despawnSlot(removed);
        }
        while (state.slots.size() < activePetItems.size()) {
            state.slots.add(new ActivePetSlot());
        }

        long now = System.currentTimeMillis();
        boolean idleEmote = !moved && (tickCounter - state.lastMoveTick) >= config.getIdleEmoteAfterTicks();
        boolean skillReacting = now < state.skillReactUntil;
        boolean showcasing = now < state.showcaseUntil;
        double combatYawOffset = resolveCombatTargetYaw(owner, state);

        PlayerMotionState motion = new PlayerMotionState(
                curLoc.getX(), curLoc.getY(), curLoc.getZ(),
                curLoc.getYaw(),
                moved,
                owner.isSprinting(),
                owner.isSneaking(),
                owner.isSwimming(),
                owner.isGliding(),
                owner.isInsideVehicle(),
                owner.isSleeping(),
                idleEmote,
                skillReacting,
                showcasing,
                combatYawOffset
        );

        int total = activePetItems.size();
        for (int i = 0; i < total; i++) {
            ItemStack petItem = activePetItems.get(i);
            String petId = pdcManager.getId(petItem);
            ItemDefinition petDef = registry.get(ItemType.PET, petId);
            if (petDef == null) continue;

            ActivePetSlot slot = state.slots.get(i);
            PetCosmeticOverride ov = petDef.getCosmeticOverride();
            String animId = (ov != null && ov.getAnimation() != null && !ov.getAnimation().isBlank())
                    ? ov.getAnimation()
                    : settings.getAnimation();
            AnimationDefinition animDef = config.getAnimationOrDefault(animId);

            double baseScale = ov != null ? ov.getBaseScale() : 1.0;
            double effectiveScale = config.clampScale(settings.getScale()) * baseScale;

            PoseResult pose = PetAnimationEngine.computePose(
                    animDef, motion, i, total, effectiveScale, settings.getShoulderSide(), tickCounter);

            Location targetLoc = new Location(curLoc.getWorld(), pose.worldX(), pose.worldY(), pose.worldZ(), pose.yaw(), pose.pitch());
            String skinId = settings.getPetSkins().get(petId.toLowerCase(Locale.ROOT));
            String expectedSkinKey = (petId + ":" + (skinId != null ? skinId : "")).toLowerCase(Locale.ROOT);

            boolean needsRespawn = slot.itemDisplay == null || !slot.itemDisplay.isValid()
                    || !Objects.equals(expectedSkinKey, slot.skinKey)
                    || !Objects.equals(slot.itemDisplay.getWorld(), targetLoc.getWorld());

            if (needsRespawn) {
                if (slot.itemDisplay != null && !slot.itemDisplay.isValid() && !canRespawnRateLimited(state, now)) {
                    continue;
                }
                despawnSlot(slot);
                spawnSlot(owner, slot, petDef, petItem, skinId, expectedSkinKey, targetLoc, (float) pose.effectiveScale(), settings);
            } else {
                updateExistingSlot(slot, targetLoc, (float) pose.effectiveScale(), teleported, settings, petDef);
            }

            syncSlotVisibility(owner, slot, settings, nearbyViewers);

            // Rarity aura particles (Creative Proposal #3, skipped under autoThrottle)
            if (!autoThrottle && config.isRarityAuraEnabled() && (tickCounter % 10 == 0)) {
                spawnRarityParticle(targetLoc, petDef, ov);
            }
        }
    }

    private void spawnSlot(Player owner,
                           ActivePetSlot slot,
                           ItemDefinition petDef,
                           ItemStack petItem,
                           String skinId,
                           String skinKey,
                           Location loc,
                           float scale,
                           PlayerPetSettings settings) {
        ItemStack visualStack = buildVisualStack(petDef, petItem, skinId, owner);
        ItemTier tier = resolveTier(petDef);
        PetCosmeticOverride ov = petDef.getCosmeticOverride();
        boolean glow = (ov != null && ov.getGlow() != null) ? ov.getGlow()
                : (tier != null && tier.getDropColor() != null && !tier.getDropColor().isBlank());

        ItemDisplay itemDisplay = loc.getWorld().spawn(loc, ItemDisplay.class, entity -> {
            entity.setItemStack(visualStack);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setPersistent(false);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setSilent(true);
            entity.setViewRange((float) Math.max(0.25, config.getViewDistance() / 64.0));
            entity.setInterpolationDuration(config.getInterpolationDurationTicks());
            entity.setTeleportDuration(config.getInterpolationDurationTicks());
            entity.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(),
                    new Vector3f(scale, scale, scale),
                    new AxisAngle4f()
            ));
            if (glow) {
                entity.setGlowing(true);
                Color glowColor = resolveTierBukkitColor(tier);
                if (glowColor != null) {
                    try {
                        entity.setGlowColorOverride(glowColor);
                    } catch (Throwable ignored) {}
                }
            }
            entity.getPersistentDataContainer().set(cosmeticMarkerKey, PersistentDataType.STRING,
                    owner.getUniqueId() + ":" + sessionToken);
        });

        slot.petId = petDef.getId();
        slot.skinKey = skinKey;
        slot.itemDisplay = itemDisplay;
        slot.lastScale = scale;
        slot.lastLoc = loc.clone();

        if (settings.isShowPetNames()) {
            spawnNameTag(owner, slot, petDef, tier, loc, scale);
        }
    }

    private void spawnNameTag(Player owner,
                              ActivePetSlot slot,
                              ItemDefinition petDef,
                              ItemTier tier,
                              Location baseLoc,
                              float scale) {
        PetCosmeticOverride ov = petDef.getCosmeticOverride();
        String tierColor = (tier != null && tier.getColor() != null) ? tier.getColor() : "";
        String rawTitle = (ov != null && ov.getTitle() != null && !ov.getTitle().isBlank())
                ? ov.getTitle()
                : config.getNameTagFormat()
                .replace("#tier_color#", tierColor)
                .replace("#name#", petDef.getName() != null ? petDef.getName() : petDef.getId());

        Location tagLoc = baseLoc.clone().add(0, 0.48 * scale, 0);
        TextDisplay td = tagLoc.getWorld().spawn(tagLoc, TextDisplay.class, entity -> {
            entity.text(TextUtility.formatGui(rawTitle));
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setShadowed(true);
            entity.setSeeThrough(false);
            entity.setPersistent(false);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setViewRange((float) Math.max(0.25, config.getViewDistance() / 64.0));
            entity.setTeleportDuration(config.getInterpolationDurationTicks());
            entity.getPersistentDataContainer().set(cosmeticMarkerKey, PersistentDataType.STRING,
                    owner.getUniqueId() + ":" + sessionToken);
        });
        slot.nameDisplay = td;
    }

    private void updateExistingSlot(ActivePetSlot slot,
                                    Location targetLoc,
                                    float scale,
                                    boolean snapTeleport,
                                    PlayerPetSettings settings,
                                    ItemDefinition petDef) {
        ItemDisplay display = slot.itemDisplay;
        if (display == null || !display.isValid()) return;

        if (snapTeleport) {
            display.setTeleportDuration(0);
            display.teleport(targetLoc);
            display.setTeleportDuration(config.getInterpolationDurationTicks());
        } else {
            display.teleport(targetLoc);
        }

        if (Math.abs(slot.lastScale - scale) > 0.005) {
            display.setInterpolationDelay(0);
            display.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(),
                    new Vector3f(scale, scale, scale),
                    new AxisAngle4f()
            ));
            slot.lastScale = scale;
        }
        slot.lastLoc = targetLoc.clone();

        if (settings.isShowPetNames()) {
            if (slot.nameDisplay == null || !slot.nameDisplay.isValid()) {
                spawnNameTag(Bukkit.getPlayer(UUID.fromString(
                        Objects.requireNonNull(display.getPersistentDataContainer()
                                .get(cosmeticMarkerKey, PersistentDataType.STRING)).split(":")[0])),
                        slot, petDef, resolveTier(petDef), targetLoc, scale);
            } else {
                Location tagLoc = targetLoc.clone().add(0, 0.48 * scale, 0);
                if (snapTeleport) {
                    slot.nameDisplay.setTeleportDuration(0);
                    slot.nameDisplay.teleport(tagLoc);
                    slot.nameDisplay.setTeleportDuration(config.getInterpolationDurationTicks());
                } else {
                    slot.nameDisplay.teleport(tagLoc);
                }
            }
        } else if (slot.nameDisplay != null) {
            if (slot.nameDisplay.isValid()) slot.nameDisplay.remove();
            slot.nameDisplay = null;
        }
    }

    private ItemStack buildVisualStack(ItemDefinition petDef, ItemStack sourcePet, String skinId, Player owner) {
        if (skinId != null && !skinId.isBlank()) {
            ItemDefinition skinDef = registry.get(ItemType.PET, skinId);
            if (skinDef != null) {
                return itemBuilder.build(skinDef, 1);
            }
        }
        PetCosmeticOverride ov = petDef.getCosmeticOverride();
        if (ov != null && ov.getMaterial() != null && !ov.getMaterial().isBlank()) {
            Material mat = Material.matchMaterial(ov.getMaterial().trim().toUpperCase(Locale.ROOT));
            if (mat != null) {
                ItemStack custom = new ItemStack(mat);
                var meta = custom.getItemMeta();
                if (meta != null) {
                    if (ov.getCustomModelData() > 0) meta.setCustomModelData(ov.getCustomModelData());
                    custom.setItemMeta(meta);
                }
                return custom;
            }
        }
        ItemStack copy = sourcePet.clone();
        copy.setAmount(1);
        return copy;
    }

    private void syncSlotVisibility(Player owner,
                                    ActivePetSlot slot,
                                    PlayerPetSettings ownerSettings,
                                    List<Player> nearbyViewers) {
        if (slot.itemDisplay != null && slot.itemDisplay.isValid()) {
            applyVisibilityForEntity(owner, slot.itemDisplay, ownerSettings.isShowOwnPets(), nearbyViewers);
        }
        if (slot.nameDisplay != null && slot.nameDisplay.isValid()) {
            applyVisibilityForEntity(owner, slot.nameDisplay, ownerSettings.isShowOwnPets(), nearbyViewers);
        }
    }

    private void applyVisibilityForEntity(Player owner, Entity entity, boolean showOwn, List<Player> nearbyViewers) {
        try {
            if (showOwn) {
                owner.showEntity(plugin, entity);
            } else {
                owner.hideEntity(plugin, entity);
            }
            for (Player viewer : nearbyViewers) {
                if (viewer.equals(owner)) continue;
                PlayerPetSettings vs = getSettings(viewer.getUniqueId());
                if (vs.isShowOthersPets()) {
                    viewer.showEntity(plugin, entity);
                } else {
                    viewer.hideEntity(plugin, entity);
                }
            }
        } catch (Throwable ignored) {}
    }

    private List<Player> getNearbyViewers(Player owner) {
        double maxDistSq = config.getViewDistance() * config.getViewDistance();
        List<Player> list = new ArrayList<>();
        World world = owner.getWorld();
        Location loc = owner.getLocation();
        for (Player p : world.getPlayers()) {
            if (p.equals(owner)) continue;
            if (p.getLocation().distanceSquared(loc) <= maxDistSq) {
                list.add(p);
            }
        }
        return list;
    }

    private boolean shouldHideAllPets(Player player, PlayerPetSettings settings, PlayerPetState state) {
        if (!settings.isShowOwnPets() && getNearbyViewers(player).isEmpty()) return true;
        if (config.isHideInSpectator() && player.getGameMode() == GameMode.SPECTATOR) return true;
        if (config.isHideWhenInvisible() && (player.isInvisible() || isVanished(player))) return true;
        if (settings.isHideInCombat() && System.currentTimeMillis() < state.combatUntil) return true;
        if (player.getWorld() != null && config.getDisabledWorlds().contains(player.getWorld().getName().toLowerCase(Locale.ROOT))) {
            return true;
        }
        return false;
    }

    private boolean isVanished(Player player) {
        try {
            for (MetadataValue mv : player.getMetadata("vanished")) {
                if (mv.asBoolean()) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public List<ItemStack> collectVisiblePetItems(Player player, PlayerPetSettings settings) {
        Map<String, ItemStack> uniquePets = new LinkedHashMap<>();

        for (ItemStack item : player.getInventory().getStorageContents()) {
            collectCandidatePet(player, item, uniquePets);
        }
        if (plugin.getStatsInventoryManager() != null && plugin.getStatsInventoryManager().isEnabled()) {
            for (ItemStack item : plugin.getStatsInventoryManager().getAllCachedItems(player.getUniqueId())) {
                collectCandidatePet(player, item, uniquePets);
            }
        }
        if (uniquePets.isEmpty() || config.getMaxVisiblePets() == 0) {
            return Collections.emptyList();
        }

        List<ItemStack> ordered = new ArrayList<>(uniquePets.values());
        List<String> preferred = settings != null ? settings.getSelectedPetIds() : Collections.emptyList();

        ordered.sort((a, b) -> {
            String idA = pdcManager.getId(a).toLowerCase(Locale.ROOT);
            String idB = pdcManager.getId(b).toLowerCase(Locale.ROOT);
            int prefA = preferred.indexOf(idA);
            int prefB = preferred.indexOf(idB);
            if (prefA >= 0 && prefB >= 0) return Integer.compare(prefA, prefB);
            if (prefA >= 0) return -1;
            if (prefB >= 0) return 1;

            int tierWeightA = getTierWeight(idA);
            int tierWeightB = getTierWeight(idB);
            return Integer.compare(tierWeightB, tierWeightA);
        });

        int cap = config.getMaxVisiblePets();
        if (cap > 0 && ordered.size() > cap) {
            return ordered.subList(0, cap);
        }
        return ordered;
    }

    private void collectCandidatePet(Player player, ItemStack item, Map<String, ItemStack> out) {
        if (item == null || item.getType().isAir() || !pdcManager.isRoyItem(item)) return;
        if (pdcManager.getType(item) != ItemType.PET) return;
        if (ExpirationManager.isExpired(pdcManager, item)) return;
        String id = pdcManager.getId(item);
        if (id == null) return;
        ItemDefinition def = registry.get(ItemType.PET, id);
        if (def == null) return;
        if (plugin.getRequirementChecker() != null && !plugin.getRequirementChecker().canUse(player, def)) {
            return;
        }
        out.putIfAbsent(id.toLowerCase(Locale.ROOT), item);
    }

    private int getTierWeight(String petId) {
        ItemDefinition def = registry.get(ItemType.PET, petId);
        ItemTier tier = resolveTier(def);
        return tier != null ? tier.getWeight() : 0;
    }

    private ItemTier resolveTier(ItemDefinition def) {
        if (def == null || def.getItemTier() == null || plugin.getItemTierManager() == null) return null;
        return plugin.getItemTierManager().get(def.getItemTier());
    }

    private Color resolveTierBukkitColor(ItemTier tier) {
        if (tier == null) return null;
        try {
            var ntc = tier.getDropNamedTextColor();
            if (ntc != null) {
                return Color.fromRGB(ntc.value());
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private double resolveCombatTargetYaw(Player owner, PlayerPetState state) {
        if (state.lastCombatTargetUuid == null) return 0.0;
        Entity target = Bukkit.getEntity(state.lastCombatTargetUuid);
        if (target == null || !target.isValid() || !Objects.equals(target.getWorld(), owner.getWorld())) {
            state.lastCombatTargetUuid = null;
            return 0.0;
        }
        Location pLoc = owner.getLocation();
        Location tLoc = target.getLocation();
        if (pLoc.distanceSquared(tLoc) > 256.0) return 0.0;
        double dx = tLoc.getX() - pLoc.getX();
        double dz = tLoc.getZ() - pLoc.getZ();
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    private void spawnRarityParticle(Location loc, ItemDefinition def, PetCosmeticOverride ov) {
        if (loc == null || loc.getWorld() == null) return;
        if (ov != null && ov.getParticle() != null && !ov.getParticle().isBlank()) {
            try {
                Particle p = Particle.valueOf(ov.getParticle().trim().toUpperCase(Locale.ROOT));
                Object safeData = com.github.orenaidaucac.royItems.skill.runtime.SkillExecutor
                        .resolveSafeParticleData(p, null, loc);
                if (safeData != null) {
                    loc.getWorld().spawnParticle(p, loc, 1, 0.12, 0.12, 0.12, 0.01, safeData);
                } else {
                    loc.getWorld().spawnParticle(p, loc, 1, 0.12, 0.12, 0.12, 0.01);
                }
                return;
            } catch (Throwable ignored) {}
        }
        ItemTier tier = resolveTier(def);
        Color dustColor = resolveTierBukkitColor(tier);
        if (dustColor != null) {
            try {
                loc.getWorld().spawnParticle(Particle.DUST, loc, 1, 0.15, 0.15, 0.15, 0.0,
                        new Particle.DustOptions(dustColor, 0.8f));
            } catch (Throwable ignored) {}
        }
    }

    private boolean canRespawnRateLimited(PlayerPetState state, long now) {
        if (now < state.respawnBackoffUntil) return false;
        if (now - state.respawnWindowStart > 10_000L) {
            state.respawnWindowStart = now;
            state.respawnCountWindow = 0;
        }
        state.respawnCountWindow++;
        if (state.respawnCountWindow > 3) {
            state.respawnBackoffUntil = now + 30_000L;
            return false;
        }
        return true;
    }

    private boolean isLowTps() {
        try {
            double[] tps = Bukkit.getTPS();
            return tps != null && tps.length > 0 && tps[0] < config.getAutoThrottleTps();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public void removeForPlayer(UUID uuid) {
        PlayerPetState state = activeStates.remove(uuid);
        if (state != null) {
            clearPlayerSlots(state);
        }
    }

    private void clearPlayerSlots(PlayerPetState state) {
        for (ActivePetSlot slot : state.slots) {
            despawnSlot(slot);
        }
        state.slots.clear();
    }

    private void despawnSlot(ActivePetSlot slot) {
        if (slot.itemDisplay != null) {
            try {
                if (slot.itemDisplay.isValid()) slot.itemDisplay.remove();
            } catch (Throwable ignored) {}
            slot.itemDisplay = null;
        }
        if (slot.nameDisplay != null) {
            try {
                if (slot.nameDisplay.isValid()) slot.nameDisplay.remove();
            } catch (Throwable ignored) {}
            slot.nameDisplay = null;
        }
    }

    private void removeAllEntitiesSync() {
        for (PlayerPetState st : activeStates.values()) {
            clearPlayerSlots(st);
        }
        activeStates.clear();
    }

    public void cleanupOrphanedInChunk(Chunk chunk) {
        if (chunk == null) return;
        for (Entity e : chunk.getEntities()) {
            if (isOrphanedCosmeticEntity(e)) {
                try {
                    e.remove();
                } catch (Throwable ignored) {}
            }
        }
    }

    private void cleanupAllLoadedWorldsOrphans() {
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (isOrphanedCosmeticEntity(e)) {
                    try {
                        e.remove();
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    private boolean isOrphanedCosmeticEntity(Entity e) {
        if (!(e instanceof Display)) return false;
        String marker = e.getPersistentDataContainer().get(cosmeticMarkerKey, PersistentDataType.STRING);
        if (marker == null) return false;
        return !marker.endsWith(":" + sessionToken);
    }

    // ==================== DYNAMIC COMMAND ALIASES (/pet, /pets) ====================

    private void registerCommandAliases() {
        CommandMap map = getCommandMap();
        if (map == null) return;
        for (String alias : config.getCommandAliases()) {
            BukkitCommand cmd = new BukkitCommand(alias) {
                @Override
                public boolean execute(CommandSender sender, String label, String[] args) {
                    if (!(sender instanceof Player player)) {
                        plugin.getMessageManager().send(sender, "player-only");
                        return true;
                    }
                    handlePetCommand(player, args);
                    return true;
                }
            };
            cmd.setDescription("Customize your RoyItems cosmetic PETs");
            cmd.setPermission("royitems.pet.use");
            map.register("royitems", cmd);
            registeredAliases.add(alias);
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                p.updateCommands();
            } catch (Throwable ignored) {}
        }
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
            Field f = null;
            Class<?> c = map.getClass();
            while (c != null) {
                try {
                    f = c.getDeclaredField("knownCommands");
                    break;
                } catch (NoSuchFieldException ignored) {
                    c = c.getSuperclass();
                }
            }
            if (f != null) {
                f.setAccessible(true);
                Map<String, Command> known = (Map<String, Command>) f.get(map);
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

    public void handlePetCommand(Player player, String[] args) {
        if (!player.hasPermission("royitems.pet.use")) {
            plugin.getMessageManager().send(player, "no-permission");
            return;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("gui") || args[0].equalsIgnoreCase("menu")) {
            new PetCustomizationGui(this, player).open();
            return;
        }

        PlayerPetSettings settings = getSettings(player.getUniqueId());
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "scale" -> {
                if (args.length < 2) {
                    plugin.getMessageManager().send(player, "pet-scale-usage",
                            Map.of("%min%", String.valueOf(config.getScaleMin()), "%max%", String.valueOf(config.getScaleMax())));
                    return;
                }
                try {
                    double val = Double.parseDouble(args[1]);
                    settings.setScale(val, config);
                    saveSettingsAsync(settings);
                    plugin.getMessageManager().send(player, "pet-scale-set",
                            Map.of("%scale%", String.valueOf(settings.getScale())));
                } catch (NumberFormatException e) {
                    plugin.getMessageManager().send(player, "pet-scale-usage",
                            Map.of("%min%", String.valueOf(config.getScaleMin()), "%max%", String.valueOf(config.getScaleMax())));
                }
            }
            case "animation", "anim" -> {
                if (!config.isAllowPlayerAnimationChoice() && !player.hasPermission("royitems.pet.admin")) {
                    plugin.getMessageManager().send(player, "no-permission");
                    return;
                }
                if (args.length < 2) {
                    plugin.getMessageManager().send(player, "pet-animation-list",
                            Map.of("%animations%", String.join(", ", config.getAnimations().keySet())));
                    return;
                }
                String animId = args[1].trim().toUpperCase(Locale.ROOT);
                AnimationDefinition anim = config.getAnimations().get(animId);
                if (anim == null) {
                    plugin.getMessageManager().send(player, "pet-animation-not-found", Map.of("%animation%", animId));
                    return;
                }
                if (config.isRequireAnimationPermission() && anim.getPermission() != null
                        && !player.hasPermission(anim.getPermission()) && !player.hasPermission("royitems.pet.admin")) {
                    plugin.getMessageManager().send(player, "no-permission");
                    return;
                }
                settings.setAnimation(animId);
                saveSettingsAsync(settings);
                plugin.getMessageManager().send(player, "pet-animation-set", Map.of("%animation%", anim.getDisplayName()));
            }
            case "toggle" -> {
                settings.setShowOwnPets(!settings.isShowOwnPets());
                saveSettingsAsync(settings);
                plugin.getMessageManager().send(player, settings.isShowOwnPets() ? "pet-toggle-own-on" : "pet-toggle-own-off");
            }
            case "others" -> {
                settings.setShowOthersPets(!settings.isShowOthersPets());
                saveSettingsAsync(settings);
                plugin.getMessageManager().send(player, settings.isShowOthersPets() ? "pet-toggle-others-on" : "pet-toggle-others-off");
            }
            case "names" -> {
                settings.setShowPetNames(!settings.isShowPetNames());
                saveSettingsAsync(settings);
                plugin.getMessageManager().send(player, settings.isShowPetNames() ? "pet-toggle-names-on" : "pet-toggle-names-off");
            }
            case "side" -> {
                settings.setShoulderSide(settings.getShoulderSide() == PlayerPetSettings.ShoulderSide.RIGHT
                        ? PlayerPetSettings.ShoulderSide.LEFT
                        : PlayerPetSettings.ShoulderSide.RIGHT);
                saveSettingsAsync(settings);
                plugin.getMessageManager().send(player, "pet-side-set", Map.of("%side%", settings.getShoulderSide().name()));
            }
            case "showcase" -> triggerShowcase(player);
            default -> new PetCustomizationGui(this, player).open();
        }
    }

    public RoyItems getPlugin() { return plugin; }
    public ItemRegistry getRegistry() { return registry; }
    public ItemPDCManager getPdcManager() { return pdcManager; }
}
