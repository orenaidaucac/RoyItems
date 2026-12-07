package com.github.orenaidaucac.royItems.statsinv;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Handles GUI interaction anti-dupe protection, combat tagging, join/quit cache lifecycle,
 * and configurable drop-on-death rules for virtual stats inventories.
 */
public class StatsInventoryListener implements Listener {

    private final StatsInventoryManager manager;

    public StatsInventoryListener(StatsInventoryManager manager) {
        this.manager = manager;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        manager.loadPlayerAsync(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        manager.handlePlayerQuit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (holder instanceof StatsInventoryGui gui) {
            gui.handleClick(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (holder instanceof StatsInventoryGui gui) {
            gui.handleDrag(event);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        InventoryHolder holder = event.getInventory().getHolder();
        if (holder instanceof StatsInventoryGui gui) {
            gui.handleClose(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCombatDamage(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim) {
            manager.tagCombat(victim.getUniqueId());
        }
        Entity damager = event.getDamager();
        if (damager instanceof Player attacker) {
            manager.tagCombat(attacker.getUniqueId());
        } else if (damager instanceof Projectile proj && proj.getShooter() instanceof Player shooter) {
            manager.tagCombat(shooter.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        Map<String, StatsInventoryData> bags = manager.getCachedPlayerBags(player.getUniqueId());
        if (bags.isEmpty()) return;

        boolean droppedAny = false;
        for (Map.Entry<String, StatsInventoryData> entry : bags.entrySet()) {
            StatsInventoryDefinition def = manager.getConfigManager().getDefinition(entry.getKey());
            if (def == null || !manager.isDropOnDeath(def)) continue;

            StatsInventoryData data = entry.getValue();
            if (data.getItems().isEmpty()) continue;

            List<Integer> slots = new ArrayList<>(data.getItems().keySet());
            for (int slot : slots) {
                ItemStack item = data.getItem(slot);
                if (item != null && !item.getType().isAir()) {
                    event.getDrops().add(item.clone());
                    data.setItem(slot, null);
                    droppedAny = true;
                }
            }
            if (droppedAny) {
                manager.saveInventoryAsync(data);
                manager.audit(player, player.getUniqueId(), def.getId(), "DROP_ON_DEATH", -1, "Cleared bag on death");
            }
        }
        if (droppedAny) {
            manager.recalculateOwner(player.getUniqueId());
        }
    }
}
