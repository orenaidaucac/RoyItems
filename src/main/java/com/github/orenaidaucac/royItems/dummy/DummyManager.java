package com.github.orenaidaucac.royItems.dummy;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.platform.PlatformScheduler;
import com.github.orenaidaucac.royItems.dummy.event.DummyDamageEvent;
import com.github.orenaidaucac.royItems.stat.PlayerStatCache;
import com.github.orenaidaucac.royItems.stat.StatType;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Real-entity Training Dummy manager.
 * Spawns inert, protected server entities paired with TextDisplay holograms:
 * - Zero dependency on PacketEvents or ProtocolLib
 * - Bypasses GameRule/WorldGuard spawn blocks strictly for RoyItems Dummies
 * - Protected against environmental damage, interactions, void, and mob targeting
 * - Rate-limited self-healing if removed externally (/kill, ClearLag, etc.)
 * - Persistent across restarts and chunk unloads via PDC + dummy/<id>.yml
 */
public class DummyManager {

    private static final int MAX_HEALS_PER_WINDOW = 3;
    private static final long HEAL_WINDOW_MS = 10_000L;
    private static final long HEAL_BACKOFF_MS = 30_000L;

    private final RoyItems plugin;
    private final NamespacedKey dummyIdKey;
    private final NamespacedKey hologramIdKey;

    private final Map<String, TrainingDummy> dummies = new ConcurrentHashMap<>();
    private final Set<String> intentionalRemovals = ConcurrentHashMap.newKeySet();
    private final Set<String> spawningLocationKeys = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> playerLastEventTime = new ConcurrentHashMap<>();
    private final Map<UUID, Long> playerLastAttackTime = new ConcurrentHashMap<>();
    private final Map<UUID, ProjectileTracker> activeProjectiles = new ConcurrentHashMap<>();

    private volatile boolean shuttingDownOrReloading = false;
    private PlatformScheduler.TaskHandle tickerTaskHandle;
    private PlatformScheduler.TaskHandle projectileTickerTaskHandle;

    public static class ProjectileTracker {
        final WeakReference<Projectile> projectileRef;
        final UUID shooterId;
        Location lastLocation;
        final long spawnTime;
        final ItemStack weaponUsed;

        public ProjectileTracker(Projectile projectile, Player shooter, ItemStack weaponUsed) {
            this.projectileRef = new WeakReference<>(projectile);
            this.shooterId = shooter.getUniqueId();
            this.lastLocation = projectile.getLocation().clone();
            this.spawnTime = System.currentTimeMillis();
            this.weaponUsed = weaponUsed != null ? weaponUsed.clone() : null;
        }
    }

    public DummyManager(RoyItems plugin) {
        this.plugin = plugin;
        this.dummyIdKey = new NamespacedKey(plugin, "dummy_id");
        this.hologramIdKey = new NamespacedKey(plugin, "dummy_hologram");
    }

    public void initialize() {
        shuttingDownOrReloading = false;
        intentionalRemovals.clear();
        loadDummies();
        for (TrainingDummy dummy : dummies.values()) {
            ensureSpawnedIfChunkLoaded(dummy);
        }
        startTicker();
        startProjectileTicker();
        plugin.getLogger().info("[TrainingDummy] Real-entity Training Dummy engine active (" + dummies.size() + " loaded).");
    }

    public boolean isSpawningDummyAt(Location loc) {
        if (loc == null || loc.getWorld() == null) return false;
        return spawningLocationKeys.contains(locationKey(loc));
    }

    private static String locationKey(Location loc) {
        return loc.getWorld().getName() + ":" + loc.getBlockX() + ":" + loc.getBlockY() + ":" + loc.getBlockZ();
    }

    public TrainingDummy getDummy(String id) {
        return id != null ? dummies.get(id.toLowerCase(Locale.ROOT)) : null;
    }

    public Collection<TrainingDummy> getDummies() {
        return dummies.values();
    }

    public TrainingDummy getDummyByEntity(Entity entity) {
        if (entity == null) return null;
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        String id = pdc.get(dummyIdKey, PersistentDataType.STRING);
        return id != null ? dummies.get(id.toLowerCase(Locale.ROOT)) : null;
    }

    public boolean isDummyHologram(Entity entity) {
        if (entity == null) return false;
        return entity.getPersistentDataContainer().has(hologramIdKey, PersistentDataType.STRING);
    }

    public boolean isDummyOrHologram(Entity entity) {
        return getDummyByEntity(entity) != null || isDummyHologram(entity);
    }

    public File getDummyDirectory() {
        File dir = new File(plugin.getDataFolder(), "dummy");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public TrainingDummy spawnDummy(String id, Location loc, String mobTypeName, Player spawner) {
        if (id == null || loc == null || loc.getWorld() == null) return null;
        String key = id.toLowerCase(Locale.ROOT);

        if (dummies.containsKey(key)) {
            despawnDummy(key);
        }

        EntityType entityType = resolveEntityType(mobTypeName);
        Location centered = loc.clone();
        centered.setX(loc.getBlockX() + 0.5);
        centered.setZ(loc.getBlockZ() + 0.5);

        TrainingDummy dummy = new TrainingDummy(id, centered, mobTypeName, entityType);
        applyGlobalDpsConfig(dummy);
        dummies.put(key, dummy);
        saveDummyToFile(dummy);
        spawnRealEntities(dummy);
        return dummy;
    }

    private void ensureSpawnedIfChunkLoaded(TrainingDummy dummy) {
        Location loc = dummy.getLocation();
        if (loc == null || loc.getWorld() == null) return;
        int cx = loc.getBlockX() >> 4;
        int cz = loc.getBlockZ() >> 4;
        if (loc.getWorld().isChunkLoaded(cx, cz)) {
            spawnRealEntities(dummy);
        }
    }

    public void spawnRealEntities(TrainingDummy dummy) {
        if (dummy == null || shuttingDownOrReloading || !plugin.isEnabled()) return;
        Location loc = dummy.getLocation();
        if (loc == null || loc.getWorld() == null) return;

        plugin.getPlatformScheduler().runLocation(loc, () -> {
            if (shuttingDownOrReloading || !plugin.isEnabled()) return;
            String key = dummy.getId().toLowerCase(Locale.ROOT);
            if (!dummies.containsKey(key)) return;

            // Reuse existing matching PDC entity in chunk if already present
            Entity existingMob = findOrDeduplicateInChunk(loc, dummyIdKey, dummy.getId());
            if (existingMob != null && existingMob.isValid()) {
                dummy.setLiveEntityUuid(existingMob.getUniqueId());
                configureInertMob(existingMob, dummy);
            } else {
                String locKey = locationKey(loc);
                spawningLocationKeys.add(locKey);
                try {
                    Class<? extends Entity> clazz = dummy.getEntityType().getEntityClass();
                    if (clazz == null || !LivingEntity.class.isAssignableFrom(clazz)) {
                        clazz = Zombie.class;
                    }
                    Entity spawned = spawnWithBypass(loc, clazz, e -> configureInertMob(e, dummy));
                    if (spawned != null) {
                        dummy.setLiveEntityUuid(spawned.getUniqueId());
                    }
                } finally {
                    spawningLocationKeys.remove(locKey);
                }
            }

            if (dummy.isHologramEnabled()) {
                Location holoLoc = loc.clone().add(0, dummy.getHologramHeight(), 0);
                Entity existingHolo = findOrDeduplicateInChunk(loc, hologramIdKey, dummy.getId());
                if (existingHolo instanceof TextDisplay td && existingHolo.isValid()) {
                    dummy.setLiveHologramUuid(td.getUniqueId());
                    configureHologram(td, dummy);
                    td.teleportAsync(holoLoc);
                } else {
                    String locKey = locationKey(holoLoc);
                    spawningLocationKeys.add(locKey);
                    try {
                        TextDisplay td = spawnWithBypass(holoLoc, TextDisplay.class, e -> configureHologram(e, dummy));
                        if (td != null) {
                            dummy.setLiveHologramUuid(td.getUniqueId());
                        }
                    } finally {
                        spawningLocationKeys.remove(locKey);
                    }
                }
            }
        });
    }

    @SuppressWarnings("unchecked")
    private <T extends Entity> T spawnWithBypass(Location loc, Class<T> clazz, java.util.function.Consumer<T> preConfigure) {
        try {
            return loc.getWorld().spawn(loc, clazz, CreatureSpawnEvent.SpawnReason.CUSTOM, preConfigure);
        } catch (NoSuchMethodError | UnsupportedOperationException e) {
            return loc.getWorld().spawn(loc, clazz, entity -> preConfigure.accept((T) entity));
        }
    }

    private void configureInertMob(Entity entity, TrainingDummy dummy) {
        entity.getPersistentDataContainer().set(dummyIdKey, PersistentDataType.STRING, dummy.getId());
        entity.setSilent(true);
        entity.setGravity(false);
        entity.setPersistent(true);
        entity.setInvulnerable(false);
        entity.setFireTicks(0);

        if (entity instanceof LivingEntity le) {
            le.setRemoveWhenFarAway(false);
            le.setCanPickupItems(false);
            le.setCollidable(false);
            AttributeInstance kb = le.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
            if (kb != null) kb.setBaseValue(1.0);
            AttributeInstance maxHp = le.getAttribute(Attribute.MAX_HEALTH);
            if (maxHp != null) le.setHealth(maxHp.getValue());
            EntityEquipment eq = le.getEquipment();
            if (eq != null) eq.clear();
        }
        if (entity instanceof Mob mob) {
            mob.setAI(false);
            mob.setAware(false);
            mob.setTarget(null);
        }
        if (entity instanceof Zombie z) {
            z.setShouldBurnInDay(false);
        }
        if (entity instanceof AbstractSkeleton sk) {
            sk.setShouldBurnInDay(false);
        }
        if (entity instanceof Ageable age) {
            age.setAdult();
        }
    }

    private void configureHologram(TextDisplay td, TrainingDummy dummy) {
        td.getPersistentDataContainer().set(hologramIdKey, PersistentDataType.STRING, dummy.getId());
        td.setPersistent(true);
        td.setInvulnerable(true);
        td.setGravity(false);
        td.setBillboard(dummy.getBukkitBillboard());
        td.setShadowed(dummy.isHologramShadow());
        td.setBackgroundColor(Color.fromARGB(dummy.getHologramBackgroundColor()));
        td.text(dummy.getHologramText());
    }

    private Entity findOrDeduplicateInChunk(Location loc, NamespacedKey key, String id) {
        if (loc.getWorld() == null) return null;
        Chunk chunk = loc.getChunk();
        Entity kept = null;
        for (Entity e : chunk.getEntities()) {
            String tag = e.getPersistentDataContainer().get(key, PersistentDataType.STRING);
            if (tag != null && tag.equalsIgnoreCase(id)) {
                if (kept == null && e.isValid()) {
                    kept = e;
                } else {
                    try { e.remove(); } catch (Throwable ignored) {}
                }
            }
        }
        return kept;
    }

    public boolean despawnDummy(String id) {
        if (id == null) return false;
        String key = id.toLowerCase(Locale.ROOT);
        TrainingDummy dummy = dummies.remove(key);
        if (dummy == null) return false;

        intentionalRemovals.add(key);
        try {
            removeLiveEntities(dummy);
            deleteDummyFile(dummy.getId());
        } finally {
            intentionalRemovals.remove(key);
        }
        return true;
    }

    public int despawnAll() {
        int count = dummies.size();
        for (String id : new ArrayList<>(dummies.keySet())) {
            despawnDummy(id);
        }
        return count;
    }

    private void removeLiveEntities(TrainingDummy dummy) {
        removeEntityByUuid(dummy.getLiveEntityUuid());
        removeEntityByUuid(dummy.getLiveHologramUuid());
        dummy.setLiveEntityUuid(null);
        dummy.setLiveHologramUuid(null);
    }

    private void removeEntityByUuid(UUID uuid) {
        if (uuid == null) return;
        Entity e = Bukkit.getEntity(uuid);
        if (e != null && e.isValid()) {
            plugin.getPlatformScheduler().runEntityNowOrSchedule(e, () -> {
                if (e.isValid()) e.remove();
            });
        }
    }

    // --- Self-Healing & Chunk Lifecycle ---

    public void onExternalEntityRemoved(Entity entity, String cause) {
        if (shuttingDownOrReloading || entity == null || !plugin.isEnabled()) return;
        String id = entity.getPersistentDataContainer().get(dummyIdKey, PersistentDataType.STRING);
        if (id == null) {
            id = entity.getPersistentDataContainer().get(hologramIdKey, PersistentDataType.STRING);
        }
        if (id == null) return;
        String key = id.toLowerCase(Locale.ROOT);
        if (intentionalRemovals.contains(key)) return;

        TrainingDummy dummy = dummies.get(key);
        if (dummy != null) {
            scheduleHeal(dummy, cause);
        }
    }

    public void scheduleHeal(TrainingDummy dummy, String cause) {
        if (dummy == null || shuttingDownOrReloading || !plugin.isEnabled()) return;
        String key = dummy.getId().toLowerCase(Locale.ROOT);
        if (!dummies.containsKey(key) || intentionalRemovals.contains(key)) return;

        long now = System.currentTimeMillis();
        if (!dummy.tryAcquireHealSlot(now, MAX_HEALS_PER_WINDOW, HEAL_WINDOW_MS, HEAL_BACKOFF_MS)) {
            if (dummy.shouldWarnBackoff()) {
                plugin.getLogger().warning("[TrainingDummy] Dummy '" + dummy.getId()
                        + "' was removed repeatedly (cause=" + cause + "). Pausing self-healing for 30s to prevent loop.");
            }
            return;
        }
        plugin.getPlatformScheduler().runLocationDelayed(dummy.getLocation(), () -> {
            if (!shuttingDownOrReloading && dummies.containsKey(key) && plugin.isEnabled()) {
                spawnRealEntities(dummy);
            }
        }, 2L);
    }

    public void handleChunkEntitiesLoad(Chunk chunk, List<Entity> entities) {
        if (chunk == null || entities == null) return;
        for (Entity e : entities) {
            String dId = e.getPersistentDataContainer().get(dummyIdKey, PersistentDataType.STRING);
            if (dId != null) {
                TrainingDummy dummy = dummies.get(dId.toLowerCase(Locale.ROOT));
                if (dummy == null) {
                    e.remove(); // Orphaned dummy deleted while chunk was unloaded
                } else if (dummy.getLiveEntityUuid() == null || !dummy.getLiveEntityUuid().equals(e.getUniqueId())) {
                    dummy.setLiveEntityUuid(e.getUniqueId());
                    configureInertMob(e, dummy);
                }
            }
            String hId = e.getPersistentDataContainer().get(hologramIdKey, PersistentDataType.STRING);
            if (hId != null) {
                TrainingDummy dummy = dummies.get(hId.toLowerCase(Locale.ROOT));
                if (dummy == null) {
                    e.remove();
                } else if (e instanceof TextDisplay td) {
                    dummy.setLiveHologramUuid(td.getUniqueId());
                    configureHologram(td, dummy);
                }
            }
        }

        // Ensure any registered dummy inside this chunk that is missing gets spawned
        for (TrainingDummy dummy : dummies.values()) {
            Location l = dummy.getLocation();
            if (l.getWorld() != null && l.getWorld().equals(chunk.getWorld())
                    && (l.getBlockX() >> 4) == chunk.getX()
                    && (l.getBlockZ() >> 4) == chunk.getZ()) {
                Entity mob = dummy.getLiveEntityUuid() != null ? Bukkit.getEntity(dummy.getLiveEntityUuid()) : null;
                if (mob == null || !mob.isValid()) {
                    spawnRealEntities(dummy);
                }
            }
        }
    }

    public void handleChunkEntitiesUnload(List<Entity> entities) {
        if (entities == null) return;
        for (Entity e : entities) {
            String dId = e.getPersistentDataContainer().get(dummyIdKey, PersistentDataType.STRING);
            if (dId != null) {
                TrainingDummy dummy = dummies.get(dId.toLowerCase(Locale.ROOT));
                if (dummy != null && e.getUniqueId().equals(dummy.getLiveEntityUuid())) {
                    dummy.setLiveEntityUuid(null);
                }
            }
            String hId = e.getPersistentDataContainer().get(hologramIdKey, PersistentDataType.STRING);
            if (hId != null) {
                TrainingDummy dummy = dummies.get(hId.toLowerCase(Locale.ROOT));
                if (dummy != null && e.getUniqueId().equals(dummy.getLiveHologramUuid())) {
                    dummy.setLiveHologramUuid(null);
                }
            }
        }
    }

    // --- Combat & Raytrace ---

    public void checkPlayerAttackRayTrace(Player player) {
        if (player == null || dummies.isEmpty()) return;
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        double maxReach = 4.5;

        TrainingDummy bestTarget = null;
        double bestDist = Double.MAX_VALUE;

        for (TrainingDummy dummy : dummies.values()) {
            Location dLoc = dummy.getLocation();
            if (dLoc.getWorld() == null || !dLoc.getWorld().equals(player.getWorld())) continue;
            if (eye.distanceSquared(dLoc) > (maxReach + 2.0) * (maxReach + 2.0)) continue;

            BoundingBox box = dummy.getBoundingBox();
            RayTraceResult hit = box.rayTrace(eye.toVector(), dir, maxReach);
            if (hit != null) {
                double hitDist = eye.toVector().distance(hit.getHitPosition());
                if (hitDist < bestDist) {
                    bestDist = hitDist;
                    bestTarget = dummy;
                }
            }
        }
        if (bestTarget != null) {
            handlePlayerAttack(player, bestTarget);
        }
    }

    public void registerActiveProjectile(Projectile proj, Player player) {
        if (proj == null || player == null || dummies.isEmpty()) return;
        ItemStack weapon = player.getInventory().getItemInMainHand();
        if (weapon.getType() == Material.AIR) {
            weapon = player.getInventory().getItemInOffHand();
        }
        activeProjectiles.put(proj.getUniqueId(), new ProjectileTracker(proj, player, weapon));
    }

    private void startProjectileTicker() {
        if (projectileTickerTaskHandle != null) projectileTickerTaskHandle.cancel();
        projectileTickerTaskHandle = plugin.getPlatformScheduler().runGlobalTimerHandle(handle -> tickActiveProjectiles(), 1L, 1L);
    }

    private void tickActiveProjectiles() {
        if (activeProjectiles.isEmpty() || dummies.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, ProjectileTracker>> it = activeProjectiles.entrySet().iterator(); it.hasNext(); ) {
            ProjectileTracker tracker = it.next().getValue();
            Projectile proj = tracker.projectileRef.get();
            if (proj == null || !proj.isValid() || proj.isDead() || proj.isOnGround() || (now - tracker.spawnTime > 15000L)) {
                it.remove();
                continue;
            }
            Location current = proj.getLocation();
            Location previous = tracker.lastLocation;
            tracker.lastLocation = current.clone();
            if (current.getWorld() == null || !current.getWorld().equals(previous.getWorld())) {
                it.remove();
                continue;
            }
            Vector seg = current.toVector().subtract(previous.toVector());
            double dist = seg.length();
            if (dist > 0.001) {
                Vector dir = seg.clone().normalize();
                for (TrainingDummy dummy : dummies.values()) {
                    if (dummy.getLocation().getWorld() == null || !dummy.getLocation().getWorld().equals(current.getWorld())) continue;
                    BoundingBox box = dummy.getBoundingBox();
                    if (box.rayTrace(previous.toVector(), dir, dist + 0.35) != null || box.contains(current.toVector())) {
                        Player shooter = Bukkit.getPlayer(tracker.shooterId);
                        if (shooter != null && shooter.isOnline()) {
                            handleProjectileDamage(shooter, dummy, proj, tracker.weaponUsed);
                        }
                        try { proj.remove(); } catch (Throwable ignored) {}
                        it.remove();
                        break;
                    }
                }
            }
        }
    }

    public void handleProjectileHitFallback(Projectile proj, Player player, ProjectileHitEvent event) {
        if (proj == null || player == null || dummies.isEmpty()) return;
        activeProjectiles.remove(proj.getUniqueId());
        if (event.getHitEntity() != null && getDummyByEntity(event.getHitEntity()) != null) {
            return; // Handled directly by EntityDamageByEntityEvent
        }
        Location hitLoc = event.getHitBlock() != null ? event.getHitBlock().getLocation().clone().add(0.5, 0.5, 0.5) : proj.getLocation();
        for (TrainingDummy dummy : dummies.values()) {
            if (dummy.getLocation().getWorld() == null || !dummy.getLocation().getWorld().equals(hitLoc.getWorld())) continue;
            if (hitLoc.distanceSquared(dummy.getLocation().clone().add(0, 1.0, 0)) <= 2.2 * 2.2) {
                handleProjectileDamage(player, dummy, proj, player.getInventory().getItemInMainHand());
                try { proj.remove(); } catch (Throwable ignored) {}
                break;
            }
        }
    }

    public void handleProjectileDamage(Player player, TrainingDummy dummy, Projectile proj, ItemStack weapon) {
        if (player == null || dummy == null || proj == null) return;
        if (!player.isOnline() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) return;
        if (proj.hasMetadata("roy_dummy_hit_registered")) return;
        proj.setMetadata("roy_dummy_hit_registered", new FixedMetadataValue(plugin, true));

        plugin.getPlatformScheduler().runEntity(player, () -> {
            PlayerStatCache cache = plugin.getStatManager().getCache(player);
            double baseDamage = 8.0;
            boolean isArrowCrit = false;

            if (proj instanceof AbstractArrow arrow) {
                double speed = Math.max(0.1, arrow.getVelocity().length());
                if (speed < 0.2) speed = 2.5;
                baseDamage = speed * arrow.getDamage();
                isArrowCrit = arrow.isCritical();
                if (isArrowCrit) {
                    baseDamage += (ThreadLocalRandom.current().nextDouble() * (baseDamage / 2.0 + 1.0));
                }
                if (weapon != null) {
                    int power = weapon.getEnchantmentLevel(Enchantment.POWER);
                    if (power > 0) baseDamage *= (1.0 + 0.25 * (power + 1));
                }
            } else if (proj instanceof Trident) {
                baseDamage = 9.0;
                if (weapon != null) {
                    int impaling = weapon.getEnchantmentLevel(Enchantment.IMPALING);
                    if (impaling > 0 && isAquatic(dummy.getMobTypeName())) baseDamage += (2.5 * impaling);
                }
            }

            baseDamage += cache.calculateTotal(StatType.ARROW_DAMAGE, 0.0);
            double critRate = cache.calculateTotal(StatType.CRIT_RATE, 0.0);
            boolean isCrit = isArrowCrit || (critRate > 0.0 && ThreadLocalRandom.current().nextDouble() * 100.0 < critRate);
            double finalDamage = baseDamage;
            if (isCrit) {
                double critBonus = cache.calculateTotal(StatType.CRIT_DAMAGE, 50.0);
                finalDamage *= Math.max(1.5, 1.0 + (critBonus / 100.0));
            }
            finalDamage += cache.calculateTotal(StatType.PVE_DAMAGE, 0.0);

            DummyDamageEvent event = new DummyDamageEvent(player, dummy, finalDamage, isCrit, true);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled() || event.getDamage() <= 0.0) return;
            applyDamageToDummy(player, dummy, event.getDamage(), event.isCrit(), proj.getLocation(), true);
        });
    }

    private void applyGlobalDpsConfig(TrainingDummy dummy) {
        if (dummy == null || plugin.getConfig() == null) return;
        dummy.setDpsWindowSeconds(plugin.getConfig().getDouble("training-dummy.dps-window-seconds", 5.0));
        dummy.setDpsMinDurationSeconds(plugin.getConfig().getDouble("training-dummy.dps-min-duration-seconds", 1.0));
        dummy.setSessionResetDelaySeconds(plugin.getConfig().getInt("training-dummy.session-reset-delay-seconds", 5));
    }

    public void handleSkillDamage(Player caster, TrainingDummy dummy, double skillDamage) {
        if (dummy == null || Double.isNaN(skillDamage) || Double.isInfinite(skillDamage) || skillDamage <= 0.0) return;
        if (caster != null && (caster.isDead() || caster.getGameMode() == GameMode.SPECTATOR)) return;

        Runnable recordTask = () -> {
            DummyDamageEvent event = new DummyDamageEvent(caster, dummy, skillDamage, false, false);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled() || event.getDamage() <= 0.0) return;
            applyDamageToDummy(caster, dummy, event.getDamage(), event.isCrit(), dummy.getLocation().clone().add(0, 1.0, 0), false);
        };

        if (caster != null && caster.isOnline()) {
            plugin.getPlatformScheduler().runEntity(caster, recordTask);
        } else if (dummy.getLocation() != null && dummy.getLocation().getWorld() != null) {
            plugin.getPlatformScheduler().runLocation(dummy.getLocation(), recordTask);
        }
    }

    public void handlePlayerAttack(Player player, TrainingDummy dummy) {
        handlePlayerAttack(player, dummy, 1.0);
    }

    public void handlePlayerAttack(Player player, TrainingDummy dummy, double damageMultiplier) {
        if (player == null || dummy == null) return;
        if (!player.isOnline() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.getWorld() == null || !player.getWorld().equals(dummy.getLocation().getWorld())) return;
        if (player.getLocation().distanceSquared(dummy.getLocation()) > 36.0) return;

        long now = System.currentTimeMillis();
        UUID uuid = player.getUniqueId();
        Long lastEvent = playerLastEventTime.get(uuid);
        if (lastEvent != null && (now - lastEvent) < 100L) return;
        playerLastEventTime.put(uuid, now);

        Long prevAttackTime = playerLastAttackTime.get(uuid);
        playerLastAttackTime.put(uuid, now);

        plugin.getPlatformScheduler().runEntity(player, () -> {
            PlayerStatCache cache = plugin.getStatManager().getCache(player);
            ItemStack weapon = player.getInventory().getItemInMainHand();

            double attackSpeed = 4.0;
            AttributeInstance speedInst = player.getAttribute(Attribute.ATTACK_SPEED);
            if (speedInst != null) attackSpeed = Math.max(0.1, speedInst.getValue());

            double periodMillis = (1.0 / attackSpeed) * 1000.0;
            float cooldown = 1.0f;
            if (prevAttackTime != null && (now - prevAttackTime) < periodMillis) {
                cooldown = (float) Math.min(1.0, Math.max(0.1, (double) (now - prevAttackTime) / periodMillis));
            }
            try { cooldown = Math.max(cooldown, player.getAttackCooldown()); } catch (Throwable ignored) {}
            if (cooldown >= 0.85f) cooldown = 1.0f;

            double baseAttackPower = 1.0;
            AttributeInstance inst = player.getAttribute(Attribute.ATTACK_DAMAGE);
            if (inst != null) baseAttackPower = Math.max(1.0, inst.getValue());
            double customWeaponDmg = cache.calculateTotal(StatType.ATTACK_DAMAGE, 0.0);
            if (customWeaponDmg > 0.001) baseAttackPower = Math.max(baseAttackPower, 1.0 + customWeaponDmg);

            boolean hasStrengthMod = false, hasWeaknessMod = false;
            if (inst != null) {
                for (AttributeModifier m : inst.getModifiers()) {
                    String k = m.getKey().getKey().toLowerCase(Locale.ROOT);
                    if (k.contains("strength")) hasStrengthMod = true;
                    if (k.contains("weakness")) hasWeaknessMod = true;
                }
            }
            if (!hasStrengthMod) {
                PotionEffect s = player.getPotionEffect(PotionEffectType.STRENGTH);
                if (s != null) baseAttackPower += 3.0 * (s.getAmplifier() + 1);
            }
            if (!hasWeaknessMod) {
                PotionEffect w = player.getPotionEffect(PotionEffectType.WEAKNESS);
                if (w != null) baseAttackPower = Math.max(0.0, baseAttackPower - 4.0 * (w.getAmplifier() + 1));
            }

            float cooldownFactor = (cooldown >= 0.9f) ? 1.0f : (0.2f + cooldown * cooldown * 0.8f);
            double scaledDamage = baseAttackPower * cooldownFactor;

            double enchantBonus = 0.0;
            if (weapon.getType() != Material.AIR) {
                int sharp = weapon.getEnchantmentLevel(Enchantment.SHARPNESS);
                if (sharp > 0) enchantBonus += 0.5 * sharp + 0.5;
                int smite = weapon.getEnchantmentLevel(Enchantment.SMITE);
                if (smite > 0 && isUndead(dummy.getMobTypeName())) enchantBonus += 2.5 * smite;
                int bane = weapon.getEnchantmentLevel(Enchantment.BANE_OF_ARTHROPODS);
                if (bane > 0 && isArthropod(dummy.getMobTypeName())) enchantBonus += 2.5 * bane;
                int imp = weapon.getEnchantmentLevel(Enchantment.IMPALING);
                if (imp > 0 && isAquatic(dummy.getMobTypeName())) enchantBonus += 2.5 * imp;
                Enchantment density = Registry.ENCHANTMENT.get(NamespacedKey.minecraft("density"));
                if (density != null) {
                    int dl = weapon.getEnchantmentLevel(density);
                    if (dl > 0 && player.getFallDistance() > 1.5f) enchantBonus += 0.5 * dl * player.getFallDistance();
                }
            }
            scaledDamage += enchantBonus * cooldown;

            if (weapon.getType().name().equals("MACE") && player.getFallDistance() > 1.5f) {
                float fall = player.getFallDistance();
                scaledDamage += (fall <= 3.0f) ? fall * 3.0 : (fall <= 8.0f ? 9.0 + (fall - 3.0) * 1.5 : 16.5 + (fall - 8.0));
            }

            boolean isVanillaCrit = player.getFallDistance() > 0.0f && !player.isOnGround() && !player.isClimbing()
                    && !player.isInWater() && !player.hasPotionEffect(PotionEffectType.BLINDNESS)
                    && !player.isInsideVehicle() && !player.isSprinting() && cooldown >= 0.85f;
            double critRate = cache.calculateTotal(StatType.CRIT_RATE, 0.0);
            boolean isCrit = isVanillaCrit || (critRate > 0.0 && ThreadLocalRandom.current().nextDouble() * 100.0 < critRate);

            double finalDamage = scaledDamage;
            if (isCrit) {
                double critBonus = cache.calculateTotal(StatType.CRIT_DAMAGE, 50.0);
                finalDamage *= Math.max(1.5, 1.0 + (critBonus / 100.0));
            }
            finalDamage += cache.calculateTotal(StatType.PVE_DAMAGE, 0.0);
            if (damageMultiplier >= 0.0 && Math.abs(damageMultiplier - 1.0) > 0.0001) {
                finalDamage *= damageMultiplier;
            }

            DummyDamageEvent event = new DummyDamageEvent(player, dummy, finalDamage, isCrit, false);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled() || event.getDamage() <= 0.0) return;

            applyDamageToDummy(player, dummy, event.getDamage(), event.isCrit(), dummy.getLocation().clone().add(0, 1.0, 0), false);
        });
    }

    public void applyDamageToDummy(Player player, TrainingDummy dummy, double damage, boolean isCrit, Location hitLoc, boolean isProjectile) {
        dummy.recordHit(player != null ? player.getUniqueId() : null, damage, isCrit);

        Location dLoc = dummy.getLocation();
        if (dLoc.getWorld() != null) {
            Location fxLoc = hitLoc != null ? hitLoc : dLoc.clone().add(0, 1.0, 0);
            if (isCrit) {
                dLoc.getWorld().spawnParticle(Particle.CRIT, fxLoc, 15, 0.3, 0.3, 0.3, 0.1);
                if (player != null) player.playSound(dLoc, Sound.ENTITY_PLAYER_ATTACK_CRIT, 0.9f, 1.15f);
            } else if (isProjectile) {
                dLoc.getWorld().spawnParticle(Particle.CRIT, fxLoc, 6, 0.2, 0.2, 0.2, 0.05);
                if (player != null) player.playSound(dLoc, Sound.ENTITY_ARROW_HIT_PLAYER, 0.9f, 1.0f);
            } else {
                dLoc.getWorld().spawnParticle(Particle.SWEEP_ATTACK, dLoc.clone().add(0, 1.0, 0), 1);
                if (player != null) player.playSound(dLoc, Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.8f, 1.0f);
            }
        }

        // Update real entity hurt animation & TextDisplay hologram
        if (dummy.getLiveEntityUuid() != null) {
            Entity mob = Bukkit.getEntity(dummy.getLiveEntityUuid());
            if (mob != null && mob.isValid()) {
                plugin.getPlatformScheduler().runEntity(mob, () -> {
                    if (mob.isValid() && mob instanceof LivingEntity le) le.playHurtAnimation(0.0f);
                });
            }
        }
        updateLiveHologram(dummy);
    }

    private void updateLiveHologram(TrainingDummy dummy) {
        if (!dummy.isHologramEnabled() || dummy.getLiveHologramUuid() == null) return;
        Entity e = Bukkit.getEntity(dummy.getLiveHologramUuid());
        if (e instanceof TextDisplay td && td.isValid()) {
            plugin.getPlatformScheduler().runEntity(td, () -> {
                if (td.isValid()) td.text(dummy.getHologramText());
            });
        }
    }

    private void startTicker() {
        if (tickerTaskHandle != null) tickerTaskHandle.cancel();
        tickerTaskHandle = plugin.getPlatformScheduler().runGlobalTimerHandle(handle -> {
            if (dummies.isEmpty() || shuttingDownOrReloading) return;

            for (TrainingDummy dummy : dummies.values()) {
                Location dLoc = dummy.getLocation();
                if (dLoc.getWorld() == null) continue;
                int cx = dLoc.getBlockX() >> 4;
                int cz = dLoc.getBlockZ() >> 4;
                if (!dLoc.getWorld().isChunkLoaded(cx, cz)) continue;

                if (dummy.checkSessionExpiration()) {
                    updateLiveHologram(dummy);
                }

                Entity mob = dummy.getLiveEntityUuid() != null ? Bukkit.getEntity(dummy.getLiveEntityUuid()) : null;
                if (mob == null || !mob.isValid()) {
                    scheduleHeal(dummy, "MISSING_ENTITY");
                    continue;
                }

                if (dummy.isLookAtPlayer()) {
                    Player nearest = null;
                    double nearestDistSq = dummy.getLookRange() * dummy.getLookRange();
                    for (Player p : dLoc.getWorld().getPlayers()) {
                        double distSq = p.getLocation().distanceSquared(dLoc);
                        if (distSq <= nearestDistSq) {
                            nearestDistSq = distSq;
                            nearest = p;
                        }
                    }
                    if (nearest != null) {
                        float[] look = calculateLookAt(dLoc, nearest.getEyeLocation());
                        plugin.getPlatformScheduler().runEntity(mob, () -> {
                            if (mob.isValid()) mob.setRotation(look[0], look[1]);
                        });
                    }
                }
            }
        }, 4L, 4L);
    }

    public static float[] calculateLookAt(Location from, Location to) {
        double dx = to.getX() - from.getX();
        double dy = to.getY() - (from.getY() + 1.5);
        double dz = to.getZ() - from.getZ();
        double distXZ = Math.sqrt(dx * dx + dz * dz);
        return new float[]{(float) Math.toDegrees(Math.atan2(-dx, dz)), (float) Math.toDegrees(-Math.atan2(dy, distXZ))};
    }

    public static EntityType resolveEntityType(String name) {
        if (name == null || name.isBlank()) return EntityType.ZOMBIE;
        try {
            EntityType t = EntityType.valueOf(name.trim().toUpperCase(Locale.ROOT));
            if (t.getEntityClass() != null && LivingEntity.class.isAssignableFrom(t.getEntityClass())) {
                return t;
            }
        } catch (IllegalArgumentException ignored) {}
        try {
            String norm = name.trim().toLowerCase(Locale.ROOT);
            EntityType byReg = Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(norm));
            if (byReg != null && byReg.getEntityClass() != null && LivingEntity.class.isAssignableFrom(byReg.getEntityClass())) {
                return byReg;
            }
        } catch (RuntimeException ignored) {}
        return EntityType.ZOMBIE;
    }

    public static boolean isUndead(String type) {
        if (type == null) return false;
        String t = type.toUpperCase();
        return t.contains("ZOMBIE") || t.contains("SKELETON") || t.contains("WITHER")
                || t.contains("DROWNED") || t.contains("STRAY") || t.contains("HUSK")
                || t.contains("PHANTOM") || t.contains("ZOGLIN");
    }

    public static boolean isArthropod(String type) {
        if (type == null) return false;
        String t = type.toUpperCase();
        return t.contains("SPIDER") || t.contains("SILVERFISH") || t.contains("ENDERMITE") || t.contains("BEE");
    }

    public static boolean isAquatic(String type) {
        if (type == null) return false;
        String t = type.toUpperCase();
        return t.contains("GUARDIAN") || t.contains("DROWNED") || t.contains("TURTLE")
                || t.contains("DOLPHIN") || t.contains("FISH") || t.contains("SQUID");
    }

    private void loadDummies() {
        File dir = getDummyDirectory();
        File legacyFile = new File(plugin.getDataFolder(), "dummies.yml");
        if (legacyFile.exists()) migrateLegacyFile(legacyFile, dir);

        File[] files = dir.listFiles((d, name) -> name.endsWith(".yml") || name.endsWith(".yaml"));
        if (files == null || files.length == 0) return;

        for (File file : files) {
            String id = file.getName().replace(".yml", "").replace(".yaml", "");
            try {
                YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
                String worldName = config.getString("location.world");
                World world = worldName != null ? Bukkit.getWorld(worldName) : null;
                if (world == null) {
                    plugin.getLogger().warning("[TrainingDummy] Skipped dummy " + id + ": world '" + worldName + "' not found.");
                    continue;
                }
                Location loc = new Location(world, config.getDouble("location.x"), config.getDouble("location.y"),
                        config.getDouble("location.z"), (float) config.getDouble("location.yaw", 0.0), (float) config.getDouble("location.pitch", 0.0));
                String mobType = config.getString("mob-type", "ZOMBIE");
                TrainingDummy dummy = new TrainingDummy(id, loc, mobType, resolveEntityType(mobType));
                applyGlobalDpsConfig(dummy);

                dummy.setLookAtPlayer(config.getBoolean("settings.look-at-player", true));
                dummy.setLookRange(config.getDouble("settings.look-range", 12.0));
                dummy.setTrackingRange(config.getDouble("settings.tracking-range", 48.0));
                if (config.contains("settings.session-reset-delay-seconds")) {
                    dummy.setSessionResetDelaySeconds(config.getInt("settings.session-reset-delay-seconds", 5));
                }

                dummy.setHologramEnabled(config.getBoolean("hologram.enabled", true));
                dummy.setHologramOffsetY(config.getDouble("hologram.offset-y", 0.0));
                dummy.setBillboardType(config.getString("hologram.billboard", "CENTER"));
                dummy.setHologramShadow(config.getBoolean("hologram.shadow", true));
                dummy.setHologramBackgroundColor(parseColorInt(config.get("hologram.background-color"), 0x40000000));

                List<String> idle = config.getStringList("hologram.idle-lines");
                if (!idle.isEmpty()) dummy.setIdleLines(idle);
                List<String> active = config.getStringList("hologram.active-lines");
                if (!active.isEmpty()) dummy.setActiveLines(active);
                String crit = config.getString("hologram.crit-indicator");
                if (crit != null && !crit.isEmpty()) dummy.setCritIndicator(crit);

                dummies.put(id.toLowerCase(Locale.ROOT), dummy);
            } catch (Exception e) {
                plugin.getLogger().warning("[TrainingDummy] Error loading dummy file " + file.getName() + ": " + e.getMessage());
            }
        }
    }

    private void migrateLegacyFile(File legacyFile, File dummyDir) {
        try {
            YamlConfiguration legacy = YamlConfiguration.loadConfiguration(legacyFile);
            ConfigurationSection sec = legacy.getConfigurationSection("dummies");
            if (sec != null) {
                for (String id : sec.getKeys(false)) {
                    ConfigurationSection dSec = sec.getConfigurationSection(id);
                    if (dSec == null) continue;
                    File target = new File(dummyDir, id + ".yml");
                    if (!target.exists()) {
                        YamlConfiguration newConfig = new YamlConfiguration();
                        newConfig.set("mob-type", dSec.getString("mob-type", "ZOMBIE"));
                        newConfig.set("location.world", dSec.getString("world", "world"));
                        newConfig.set("location.x", dSec.getDouble("x"));
                        newConfig.set("location.y", dSec.getDouble("y"));
                        newConfig.set("location.z", dSec.getDouble("z"));
                        newConfig.set("location.yaw", dSec.getDouble("yaw", 0.0));
                        newConfig.set("location.pitch", dSec.getDouble("pitch", 0.0));
                        newConfig.set("settings.look-at-player", true);
                        newConfig.set("settings.look-range", 12.0);
                        newConfig.set("settings.tracking-range", 48.0);
                        newConfig.set("settings.session-reset-delay-seconds", 5);
                        newConfig.set("hologram.enabled", true);
                        newConfig.set("hologram.offset-y", 0.0);
                        newConfig.set("hologram.billboard", "CENTER");
                        newConfig.set("hologram.shadow", true);
                        newConfig.set("hologram.background-color", "#40000000");
                        newConfig.set("hologram.idle-lines", TrainingDummy.getDefaultIdleLines());
                        newConfig.set("hologram.active-lines", TrainingDummy.getDefaultActiveLines());
                        newConfig.set("hologram.crit-indicator", " <gold>★CRIT!</gold>");
                        newConfig.save(target);
                    }
                }
            }
            legacyFile.renameTo(new File(plugin.getDataFolder(), "dummies.yml.bak"));
        } catch (Exception e) {
            plugin.getLogger().warning("[TrainingDummy] Could not migrate legacy dummies.yml: " + e.getMessage());
        }
    }

    public void saveDummyToFile(TrainingDummy dummy) {
        if (dummy == null) return;
        File file = new File(getDummyDirectory(), dummy.getId() + ".yml");
        YamlConfiguration config = new YamlConfiguration();
        config.set("mob-type", dummy.getMobTypeName());
        config.set("location.world", dummy.getLocation().getWorld() != null ? dummy.getLocation().getWorld().getName() : "world");
        config.set("location.x", dummy.getLocation().getX());
        config.set("location.y", dummy.getLocation().getY());
        config.set("location.z", dummy.getLocation().getZ());
        config.set("location.yaw", (double) dummy.getLocation().getYaw());
        config.set("location.pitch", (double) dummy.getLocation().getPitch());
        config.set("settings.look-at-player", dummy.isLookAtPlayer());
        config.set("settings.look-range", dummy.getLookRange());
        config.set("settings.tracking-range", dummy.getTrackingRange());
        config.set("settings.session-reset-delay-seconds", dummy.getSessionResetDelaySeconds());
        config.set("hologram.enabled", dummy.isHologramEnabled());
        config.set("hologram.offset-y", dummy.getHologramOffsetY());
        config.set("hologram.billboard", dummy.getBillboardType());
        config.set("hologram.shadow", dummy.isHologramShadow());
        config.set("hologram.background-color", String.format("#%08X", dummy.getHologramBackgroundColor()));
        config.set("hologram.idle-lines", dummy.getIdleLines());
        config.set("hologram.active-lines", dummy.getActiveLines());
        config.set("hologram.crit-indicator", dummy.getCritIndicator());
        try { config.save(file); } catch (IOException e) {
            plugin.getLogger().warning("[TrainingDummy] Could not save dummy file " + file.getName() + ": " + e.getMessage());
        }
    }

    private void deleteDummyFile(String id) {
        File file = new File(getDummyDirectory(), id + ".yml");
        if (file.exists()) file.delete();
    }

    public static int parseColorInt(Object val, int defaultColor) {
        if (val == null) return defaultColor;
        if (val instanceof Number num) return num.intValue();
        String str = val.toString().trim();
        if (str.startsWith("#") || str.startsWith("0x") || str.startsWith("0X")) {
            str = str.startsWith("#") ? str.substring(1) : str.substring(2);
            try {
                if (str.length() == 8) return (int) Long.parseLong(str, 16);
                if (str.length() == 6) return (int) (0xFF000000L | Long.parseLong(str, 16));
            } catch (NumberFormatException ignored) {}
        }
        try { return Integer.parseInt(str); } catch (NumberFormatException ignored) { return defaultColor; }
    }

    public void handlePlayerQuit(UUID playerUuid) {
        if (playerUuid == null) return;
        playerLastEventTime.remove(playerUuid);
        playerLastAttackTime.remove(playerUuid);
        for (TrainingDummy dummy : dummies.values()) {
            dummy.removePlayerSession(playerUuid);
        }
    }

    public void cleanup() {
        shuttingDownOrReloading = true;
        if (tickerTaskHandle != null) { tickerTaskHandle.cancel(); tickerTaskHandle = null; }
        if (projectileTickerTaskHandle != null) { projectileTickerTaskHandle.cancel(); projectileTickerTaskHandle = null; }
        for (TrainingDummy dummy : dummies.values()) {
            dummy.clearSessions();
            removeLiveEntities(dummy);
        }
        dummies.clear();
        spawningLocationKeys.clear();
        intentionalRemovals.clear();
        playerLastEventTime.clear();
        playerLastAttackTime.clear();
        activeProjectiles.clear();
    }
}
