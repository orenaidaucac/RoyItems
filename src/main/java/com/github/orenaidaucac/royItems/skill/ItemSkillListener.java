package com.github.orenaidaucac.royItems.skill;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.item.ItemDefinition;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.skill.model.SkillDefinition;
import com.github.orenaidaucac.royItems.skill.model.SkillTriggerType;
import com.github.orenaidaucac.royItems.skill.runtime.SkillDamageHelper;
import com.github.orenaidaucac.royItems.skill.runtime.SkillExecutionContext;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDamageAbortEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.Set;

/**
 * Event-driven dispatcher for Custom Skill triggers.
 * Uses {@link PlayerSkillIndex} for O(1) skip when a player has no active skills for an event.
 */
public final class ItemSkillListener implements Listener {

    private final RoyItems plugin;
    private final SkillManager skillManager;

    public ItemSkillListener(RoyItems plugin, SkillManager skillManager) {
        this.plugin = plugin;
        this.skillManager = skillManager;
        registerPaperJumpIfSupported();
    }

    @SuppressWarnings("unchecked")
    private void registerPaperJumpIfSupported() {
        try {
            Class<? extends Event> jumpClass = (Class<? extends Event>) Class.forName("com.destroystokyo.paper.event.player.PlayerJumpEvent");
            Bukkit.getPluginManager().registerEvent(jumpClass, this, EventPriority.MONITOR, (listener, event) -> {
                if (event instanceof PlayerEvent pe) {
                    fire(pe.getPlayer(), SkillTriggerType.ON_JUMP, pe.getPlayer(), pe.getPlayer(), 0.0, event);
                }
            }, plugin, true);
        } catch (ClassNotFoundException ignored) {}
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;
        var activeHit = SkillDamageHelper.peekActiveSkillHit(event.getEntity().getUniqueId());
        if (activeHit != null && plugin.getDummyManager() != null
                && plugin.getDummyManager().getDummyByEntity(event.getEntity()) != null) {
            return;
        }
        int depth = activeHit != null ? activeHit.recursionDepth() : 0;
        depth = Math.max(depth, com.github.orenaidaucac.royItems.integration.MythicMobsHook.getActiveCastDepth(attacker.getUniqueId()));
        fireWithDepth(attacker, SkillTriggerType.ON_ATTACK, event.getEntity(), event.getEntity(), event.getDamage(), event, depth);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamaged(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        Entity damager = (event instanceof EntityDamageByEntityEvent ede) ? ede.getDamager() : victim;
        var activeHit = SkillDamageHelper.peekActiveSkillHit(victim.getUniqueId());
        int depth = activeHit != null ? activeHit.recursionDepth() : 0;
        depth = Math.max(depth, com.github.orenaidaucac.royItems.integration.MythicMobsHook.getActiveCastDepth(victim.getUniqueId()));
        fireWithDepth(victim, SkillTriggerType.ON_DAMAGED, damager, damager, event.getDamage(), event, depth);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer != null) {
            fire(killer, SkillTriggerType.ON_KILL, event.getEntity(), event.getEntity(), 0.0, event);
            if (event.getEntity() instanceof Player) {
                fire(killer, SkillTriggerType.ON_KILL_PLAYER, event.getEntity(), event.getEntity(), 0.0, event);
            }
        }
        if (event.getEntity() instanceof Player dead) {
            fire(dead, SkillTriggerType.ON_DEATH, dead, dead, 0.0, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player p)) return;
        fire(p, SkillTriggerType.ON_SHOOT, event.getProjectile(), event.getProjectile(), 0.0, event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBowHit(ProjectileHitEvent event) {
        if (!(event.getEntity().getShooter() instanceof Player p)) return;
        Entity hit = event.getHitEntity();
        fire(p, SkillTriggerType.ON_BOW_HIT, hit != null ? hit : event.getEntity(), hit, 0.0, event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity().getShooter() instanceof Player p) {
            fire(p, SkillTriggerType.ON_PROJECTILE_THROW, event.getEntity(), event.getEntity(), 0.0, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player p = event.getPlayer();
        Action a = event.getAction();
        if (a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK) {
            fire(p, SkillTriggerType.ON_USE, p, null, 0.0, event);
            fire(p, SkillTriggerType.ON_RIGHT_CLICK, p, null, 0.0, event);
        } else if (a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK) {
            fire(p, SkillTriggerType.ON_SWING, p, null, 0.0, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        fire(event.getPlayer(), SkillTriggerType.ON_INTERACT, event.getRightClicked(), event.getRightClicked(), 0.0, event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        Player p = event.getPlayer();
        // Also support CONSUMABLE items that are not permanently indexed on slots
        ItemStack item = event.getItem();
        if (com.github.orenaidaucac.royItems.mechanics.ExpirationManager.isExpired(plugin.getItemPDCManager(), item)) {
            event.setCancelled(true);
            return;
        }
        if (plugin.getItemPDCManager() != null && plugin.getItemRegistry() != null) {
            String id = plugin.getItemPDCManager().getId(item);
            ItemType type = plugin.getItemPDCManager().getType(item);
            if (id != null && type == ItemType.CONSUMABLE) {
                ItemDefinition def = plugin.getItemRegistry().get(type, id);
                if (def != null && !def.getSkills().isEmpty()) {
                    for (var entry : def.getSkills().entrySet()) {
                        SkillDefinition sk = skillManager.getSkill(entry.getKey());
                        if (sk != null && sk.triggers().stream().anyMatch(tb -> tb.type() == SkillTriggerType.ON_CONSUME)) {
                            skillManager.getExecutor().executeSkill(sk, new SkillExecutionContext(
                                    p, entry.getValue(), p, p, p.getLocation(), 0.0, event, 1.0, 0, Set.of(sk.id().toLowerCase(Locale.ROOT))));
                        }
                    }
                    return;
                }
            }
        }
        fire(p, SkillTriggerType.ON_CONSUME, p, p, 0.0, event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreakItem(PlayerItemBreakEvent event) {
        fire(event.getPlayer(), SkillTriggerType.ON_BREAK, event.getPlayer(), event.getPlayer(), 0.0, event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPotionSplash(PotionSplashEvent event) {
        if (event.getEntity().getShooter() instanceof Player p) {
            fire(p, SkillTriggerType.ON_POTION_SPLASH, event.getEntity(), null, 0.0, event);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent event) {
        fire(event.getPlayer(), event.isSneaking() ? SkillTriggerType.ON_CROUCH : SkillTriggerType.ON_UN_CROUCH,
                event.getPlayer(), event.getPlayer(), 0.0, event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        Player p = event.getPlayer();
        fire(p, SkillTriggerType.ON_PRESS_F, p, p, 0.0, event);
        fire(p, SkillTriggerType.ON_PRESS_F_HAND, p, p, 0.0, event);
        fire(p, SkillTriggerType.ON_PRESS_F_OFFHAND, p, p, 0.0, event);
        scheduleIndexRebuild(p);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        fire(event.getPlayer(), SkillTriggerType.ON_ITEM_DROP, event.getItemDrop(), event.getItemDrop(), 0.0, event);
        scheduleIndexRebuild(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player p)) return;
        fire(p, SkillTriggerType.ON_ITEM_PICKUP, event.getItem(), event.getItem(), 0.0, event);
        if (plugin.getItemPDCManager() != null && plugin.getItemPDCManager().getId(event.getItem().getItemStack()) != null) {
            fire(p, SkillTriggerType.ON_PICKUP, event.getItem(), event.getItem(), 0.0, event);
        }
        scheduleIndexRebuild(p);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStartBreak(BlockDamageEvent event) {
        fire(event.getPlayer(), SkillTriggerType.ON_START_DESTROY_BLOCK, event.getPlayer(), null, 0.0, event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStopBreak(BlockDamageAbortEvent event) {
        fire(event.getPlayer(), SkillTriggerType.ON_STOP_DESTROY_BLOCK, event.getPlayer(), null, 0.0, event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        Player p = event.getPlayer();
        fire(p, SkillTriggerType.ON_FISH, event.getHook(), event.getCaught(), 0.0, event);
        SkillTriggerType sub = switch (event.getState()) {
            case BITE -> SkillTriggerType.ON_FISH_BITE;
            case CAUGHT_FISH -> SkillTriggerType.ON_FISH_CATCH;
            case CAUGHT_ENTITY -> SkillTriggerType.ON_FISH_GRAB;
            case IN_GROUND -> SkillTriggerType.ON_FISH_GROUND;
            case REEL_IN -> SkillTriggerType.ON_FISH_REEL;
            case FAILED_ATTEMPT -> SkillTriggerType.ON_FISH_FAIL;
            default -> null;
        };
        if (sub != null) {
            fire(p, sub, event.getHook(), event.getCaught(), 0.0, event);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        skillManager.rebuildPlayerIndex(p);
        fire(p, SkillTriggerType.ON_JOIN, p, p, 0.0, event);
        fire(p, SkillTriggerType.ON_SPAWN, p, p, 0.0, event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        scheduleIndexRebuild(p);
        fire(p, SkillTriggerType.ON_RESPAWN, p, p, 0.0, event);
        fire(p, SkillTriggerType.ON_SPAWN, p, p, 0.0, event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHeldChange(PlayerItemHeldEvent event) {
        scheduleIndexRebuild(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInvClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player p) scheduleIndexRebuild(p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInvClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player p) skillManager.rebuildPlayerIndex(p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        skillManager.getExecutor().cancelPlayerTasks(p.getUniqueId());
        skillManager.getCooldownManager().clearPlayer(p.getUniqueId());
        skillManager.getVariableStore().clearEntity(p.getUniqueId());
        skillManager.getPlayerIndex().removePlayer(p.getUniqueId());
    }

    private void scheduleIndexRebuild(Player p) {
        if (p != null && p.isOnline() && plugin.isEnabled()) {
            plugin.getPlatformScheduler().runEntityDelayed(p, () -> skillManager.rebuildPlayerIndex(p), 1L);
        }
    }

    private void fire(Player caster, SkillTriggerType trigger, Entity triggerEntity, Entity primaryTarget, double damage, Event event) {
        fireWithDepth(caster, trigger, triggerEntity, primaryTarget, damage, event, 0);
    }

    private void fireWithDepth(Player caster, SkillTriggerType trigger, Entity triggerEntity, Entity primaryTarget, double damage, Event event, int depth) {
        if (caster == null || !caster.isOnline()) return;
        var entries = skillManager.getPlayerIndex().getSkillsForTrigger(caster.getUniqueId(), trigger);
        if (entries.isEmpty()) return;

        for (var entry : entries) {
            SkillDefinition def = skillManager.getSkill(entry.skillId());
            if (def == null) continue;
            SkillExecutionContext ctx = new SkillExecutionContext(
                    caster, entry.level(), triggerEntity, primaryTarget,
                    caster.getLocation(), damage, event, 1.0, depth, Set.of(def.id().toLowerCase(Locale.ROOT)));
            skillManager.getExecutor().executeSkill(def, ctx);
        }
    }
}
