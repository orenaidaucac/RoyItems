package com.github.orenaidaucac.royItems.socket;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.item.ItemDefinition;
import com.github.orenaidaucac.royItems.item.ItemPDCManager;
import com.github.orenaidaucac.royItems.item.ItemRegistry;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.mechanics.ExpirationManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/**
 * Handles drag-and-drop Gem Stone removal using {@code CONSUMABLE} items
 * configured with {@code remove-gems:}.
 */
public class GemRemovalListener implements Listener {

    private final RoyItems plugin;
    private final GemRemovalManager manager;
    private final ItemPDCManager pdcManager;
    private final ItemRegistry registry;

    public GemRemovalListener(RoyItems plugin,
                              GemRemovalManager manager,
                              ItemPDCManager pdcManager,
                              ItemRegistry registry) {
        this.plugin = plugin;
        this.manager = manager;
        this.pdcManager = pdcManager;
        this.registry = registry;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getClickedInventory() instanceof PlayerInventory)) return;

        ItemStack cursor = event.getCursor();
        ItemStack target = event.getCurrentItem();
        if (cursor == null || cursor.getType().isAir() || target == null || target.getType().isAir()) {
            return;
        }

        if (ExpirationManager.isExpired(pdcManager, cursor)
                || ExpirationManager.isExpired(pdcManager, target)) {
            return;
        }

        if (!pdcManager.isRoyItem(cursor)) return;
        if (pdcManager.getType(cursor) != ItemType.CONSUMABLE) return;

        String consumableId = pdcManager.getId(cursor);
        ItemDefinition consumableDef = registry.get(ItemType.CONSUMABLE, consumableId);
        if (consumableDef == null || !consumableDef.hasRemoveGems()) {
            return;
        }

        GemRemovalConfig config = consumableDef.getRemoveGemsConfig();
        if (config == null || !config.isEnabled()) return;

        if (!pdcManager.isRoyItem(target)) return;
        ItemType targetType = pdcManager.getType(target);
        String targetId = pdcManager.getId(target);
        ItemDefinition targetDef = registry.get(targetType, targetId);

        // Prevent remove-gems items from targeting each other or stacking with identical item
        if (targetDef != null && targetDef.hasRemoveGems()) return;
        if (cursor.isSimilar(target)) return;

        if (!config.isItemAllowed(target.getType().name(), targetType != null ? targetType.name() : null, targetId)) {
            plugin.getMessageManager().send(player, "gem-removal-item-not-allowed");
            event.setCancelled(true);
            return;
        }

        var entries = manager.inspectSlottedGems(target, config);
        if (entries.isEmpty()) {
            plugin.getMessageManager().send(player, "gem-removal-no-gems");
            event.setCancelled(true);
            return;
        }

        event.setCancelled(true);
        int targetSlot = event.getSlot();
        ItemStack targetSnapshot = target.clone();
        ItemStack consumableSnapshot = cursor.clone();

        // Schedule GUI opening cleanly on entity thread
        plugin.getPlatformScheduler().runEntity(player, () -> {
            if (player.isOnline()) {
                manager.openRemovalGui(player, targetSlot, targetSnapshot, consumableSnapshot, config);
            }
        });
    }
}
