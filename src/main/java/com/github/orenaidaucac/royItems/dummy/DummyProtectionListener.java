package com.github.orenaidaucac.royItems.dummy;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.skill.runtime.SkillDamageHelper;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.metadata.FixedMetadataValue;

import java.util.UUID;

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

        // 1. Custom Skill direct / AoE / repeat / delayed / aura / dot damage via SkillDamageHelper
        SkillDamageHelper.ActiveSkillHit activeSkillHit = SkillDamageHelper.consumeActiveSkillHit(entity.getUniqueId());
        if (activeSkillHit != null) {
            Player caster = resolveAttackerPlayer(event);
            dummyManager.handleSkillDamage(caster, dummy, event.getDamage());
            return;
        }

        // 1b. MythicMobs damage already routed via MythicDamageEvent
        if (com.github.orenaidaucac.royItems.integration.MythicMobsHook.consumeRecentDummyHit(entity.getUniqueId())) {
            return;
        }

        if (event instanceof EntityDamageByEntityEvent ede) {
            Entity damager = ede.getDamager();
            if (damager instanceof Player player) {
                if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION) {
                    dummyManager.handleSkillDamage(player, dummy, event.getDamage());
                } else {
                    Double modMult = SkillDamageHelper.consumeModifiedEventMultiplier(event);
                    dummyManager.handlePlayerAttack(player, dummy, modMult != null ? modMult : 1.0);
                }
            } else if (damager instanceof LightningStrike strike) {
                UUID casterId = SkillDamageHelper.getSkillEntityCaster(plugin, strike);
                Player caster = casterId != null ? Bukkit.getPlayer(casterId) : null;
                dummyManager.handleSkillDamage(caster, dummy, event.getDamage());
            } else if (damager instanceof Projectile proj && proj.getShooter() instanceof Player shooter) {
                if (proj instanceof AbstractArrow || proj instanceof Trident) {
                    dummyManager.handleProjectileDamage(shooter, dummy, proj, shooter.getInventory().getItemInMainHand());
                } else if (!proj.hasMetadata("roy_dummy_hit_registered")) {
                    proj.setMetadata("roy_dummy_hit_registered", new FixedMetadataValue(plugin, true));
                    double dmg = event.getDamage() > 0.0 ? event.getDamage() : 8.0;
                    dummyManager.handleSkillDamage(shooter, dummy, dmg);
                }
                try {
                    proj.remove();
                } catch (Throwable ignored) {}
            }
        }
    }

    private Player resolveAttackerPlayer(EntityDamageEvent event) {
        if (event instanceof EntityDamageByEntityEvent ede) {
            if (ede.getDamager() instanceof Player p) return p;
            if (ede.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
            if (ede.getDamager() instanceof LightningStrike strike) {
                UUID casterId = SkillDamageHelper.getSkillEntityCaster(plugin, strike);
                if (casterId != null) return Bukkit.getPlayer(casterId);
            }
        }
        return null;
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        dummyManager.handlePlayerQuit(event.getPlayer().getUniqueId());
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
