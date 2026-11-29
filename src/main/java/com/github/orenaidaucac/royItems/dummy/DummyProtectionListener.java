package com.github.orenaidaucac.royItems.dummy;

import com.github.orenaidaucac.royItems.RoyItems;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;

/**
 * Protects real-entity Training Dummies against all external harm, interactions,
 * spawn blocks (strictly scoped to RoyItems Dummies), and handles chunk lifecycle + self-healing.
 */
public final class DummyProtectionListener implements Listener {

    private final RoyItems plugin;
    private final DummyManager dummyManager;

    public DummyProtectionListener(RoyItems plugin, DummyManager dummyManager) {
        this.plugin = plugin;
        this.dummyManager = dummyManager;
        registerPaperEntityRemoveIfSupported();
    }

    @SuppressWarnings("unchecked")
    private void registerPaperEntityRemoveIfSupported() {
        try {
            Class<? extends Event> removeClass = (Class<? extends Event>) Class.forName("org.bukkit.event.entity.EntityRemoveEvent");
            var getEntity = removeClass.getMethod("getEntity");
            var getCause = removeClass.getMethod("getCause");
            Bukkit.getPluginManager().registerEvent(removeClass, this, EventPriority.MONITOR, (listener, event) -> {
                try {
                    Entity entity = (Entity) getEntity.invoke(event);
                    Object cause = getCause.invoke(event);
                    String causeName = cause != null ? cause.toString() : "UNKNOWN";
                    if (!"UNLOAD".equalsIgnoreCase(causeName)) {
                        dummyManager.onExternalEntityRemoved(entity, causeName);
                    }
                } catch (Throwable ignored) {}
            }, plugin, false);
        } catch (ClassNotFoundException | NoSuchMethodException ignored) {}
    }

    // --- Spawn Bypass (Strictly Scoped to RoyItems Dummy Spawns) ---

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (event.isCancelled() && dummyManager.isSpawningDummyAt(event.getLocation())) {
            event.setCancelled(false);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onEntitySpawn(EntitySpawnEvent event) {
        if (event.isCancelled() && dummyManager.isSpawningDummyAt(event.getLocation())) {
            event.setCancelled(false);
        }
    }

    // --- Damage, Combat & Environmental Protection ---

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onEntityDamage(EntityDamageEvent event) {
        Entity entity = event.getEntity();
        TrainingDummy dummy = dummyManager.getDummyByEntity(entity);
        if (dummy == null) {
            if (dummyManager.isDummyHologram(entity)) {
                event.setCancelled(true);
            }
            return;
        }

        // Never allow real HP loss or death on the server entity
        event.setCancelled(true);

        if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
            Location safeLoc = dummy.getLocation();
            plugin.getPlatformScheduler().runEntity(entity, () -> {
                if (entity.isValid()) {
                    entity.teleportAsync(safeLoc);
                }
            });
            return;
        }

        if (event instanceof EntityDamageByEntityEvent ede) {
            Entity damager = ede.getDamager();
            if (damager instanceof Player player) {
                dummyManager.handlePlayerAttack(player, dummy);
            } else if (damager instanceof Projectile proj && proj.getShooter() instanceof Player shooter) {
                dummyManager.handleProjectileDamage(shooter, dummy, proj, shooter.getInventory().getItemInMainHand());
                try {
                    proj.remove();
                } catch (Throwable ignored) {}
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onEntityDeath(EntityDeathEvent event) {
        TrainingDummy dummy = dummyManager.getDummyByEntity(event.getEntity());
        if (dummy == null) return;
        event.getDrops().clear();
        event.setDroppedExp(0);
        try {
            event.setCancelled(true);
        } catch (Throwable ignored) {}
        dummyManager.scheduleHeal(dummy, "DEATH");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCombust(EntityCombustEvent event) {
        if (dummyManager.isDummyOrHologram(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTarget(EntityTargetEvent event) {
        if (dummyManager.isDummyOrHologram(event.getEntity()) || dummyManager.isDummyOrHologram(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (dummyManager.isDummyOrHologram(event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent event) {
        if (dummyManager.isDummyOrHologram(event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortal(EntityPortalEvent event) {
        if (dummyManager.isDummyOrHologram(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTransform(EntityTransformEvent event) {
        if (dummyManager.isDummyOrHologram(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChangeBlock(EntityChangeBlockEvent event) {
        if (dummyManager.isDummyOrHologram(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickupItem(EntityPickupItemEvent event) {
        if (dummyManager.isDummyOrHologram(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    // --- Chunk Lifecycle & Orphan Cleanup ---

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        dummyManager.handleChunkEntitiesLoad(event.getChunk(), event.getEntities());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesUnload(EntitiesUnloadEvent event) {
        dummyManager.handleChunkEntitiesUnload(event.getEntities());
    }
}
