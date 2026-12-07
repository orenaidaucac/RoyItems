package com.github.orenaidaucac.royItems.mechanics;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.message.MessageManager;
import com.github.orenaidaucac.royItems.core.platform.PlatformScheduler;
import com.github.orenaidaucac.royItems.core.text.TextUtility;
import com.github.orenaidaucac.royItems.item.ItemPDCManager;
import com.github.orenaidaucac.royItems.stat.StatManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Manages item expiration based on absolute UTC epoch timestamps stored in PDC,
 * providing a single canonical expiration check and comprehensive anti-exploit enforcement
 * across inventories, containers, shulker boxes, bundles, hoppers, drops, and equipment.
 */
public class ExpirationManager implements Listener {

    private static final int MAX_CONTAINER_DEPTH = 8;

    private final RoyItems plugin;
    private final ItemPDCManager pdcManager;
    private final PlatformScheduler scheduler;
    private final MessageManager messageManager;
    private final StatManager statManager;
    private PlatformScheduler.TaskHandle taskHandle;

    public ExpirationManager(ItemPDCManager pdcManager, PlatformScheduler scheduler) {
        this(null, pdcManager, scheduler, null, null);
    }

    public ExpirationManager(RoyItems plugin, ItemPDCManager pdcManager, PlatformScheduler scheduler,
                             MessageManager messageManager, StatManager statManager) {
        this.plugin = plugin;
        this.pdcManager = pdcManager;
        this.scheduler = scheduler;
        this.messageManager = messageManager;
        this.statManager = statManager;
    }

    // --- Canonical Expiration Helpers ---

    public static boolean hasBypass(Player player) {
        return player != null && (player.isOp() || player.hasPermission("royitems.item.expired.bypass"));
    }

    public static boolean isExpired(ItemPDCManager pdc, ItemStack item) {
        return isExpired(pdc, item, System.currentTimeMillis());
    }

    public static boolean isExpired(ItemPDCManager pdc, ItemStack item, long now) {
        if (pdc == null || item == null || item.getType() == Material.AIR || !pdc.isRoyItem(item)) return false;
        long expireTime = pdc.getExpireTime(item);
        return expireTime > 0L && now >= expireTime;
    }

    public static boolean isExpired(ItemPDCManager pdc, ItemMeta meta) {
        return isExpired(pdc, meta, System.currentTimeMillis());
    }

    public static boolean isExpired(ItemPDCManager pdc, ItemMeta meta, long now) {
        if (pdc == null || meta == null || !pdc.isRoyItem(meta)) return false;
        long expireTime = pdc.getExpireTime(meta);
        return expireTime > 0L && now >= expireTime;
    }

    public boolean isExpired(ItemStack item, long now) {
        return isExpired(this.pdcManager, item, now);
    }

    public boolean isExpired(ItemStack item) {
        return isExpired(this.pdcManager, item, System.currentTimeMillis());
    }

    public boolean hasDifferentExpiration(ItemStack a, ItemStack b) {
        if (pdcManager == null || a == null || b == null || a.getType().isAir() || b.getType().isAir()) return false;
        if (!pdcManager.isRoyItem(a) || !pdcManager.isRoyItem(b)) return false;
        long ea = pdcManager.getExpireTime(a);
        long eb = pdcManager.getExpireTime(b);
        return (ea > 0L || eb > 0L) && ea != eb;
    }

    // --- Lifecycle & Task Management ---

    public void startTask() {
        cleanup();
        long intervalSec = 20L;
        if (plugin != null && plugin.getConfig() != null) {
            intervalSec = Math.max(1L, plugin.getConfig().getLong("performance.expiration-check-interval", 20L));
        }
        long periodTicks = intervalSec * 20L;
        taskHandle = scheduler.runGlobalTimerHandle(handle -> {
            long now = System.currentTimeMillis();
            for (Player player : Bukkit.getOnlinePlayers()) {
                scheduler.runEntity(player, () -> checkPlayerInventory(player, now));
            }
        }, Math.min(200L, periodTicks), periodTicks);
    }

    public void reload() {
        startTask();
    }

    public void cleanup() {
        if (taskHandle != null) {
            taskHandle.cancel();
            taskHandle = null;
        }
    }

    // --- Inventory & Nested Container Sanitization ---

    public void checkPlayerInventory(Player player, long now) {
        if (player == null || !player.isValid() || hasBypass(player)) return;

        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getContents();
        boolean modified = false;

        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() == Material.AIR) continue;
            if (isExpired(item, now)) {
                contents[i] = null;
                modified = true;
                notifyExpired(player, item);
            } else if (sanitizeNestedContainer(item, now, 0)) {
                modified = true;
                notifyExpired(player, item);
            }
        }

        if (modified) {
            inv.setContents(contents);
        }

        ItemStack cursor = player.getItemOnCursor();
        if (cursor != null && !cursor.getType().isAir()) {
            if (isExpired(cursor, now)) {
                player.setItemOnCursor(null);
                modified = true;
                notifyExpired(player, cursor);
            } else if (sanitizeNestedContainer(cursor, now, 0)) {
                player.setItemOnCursor(cursor);
                modified = true;
                notifyExpired(player, cursor);
            }
        }

        // Also sanitize virtual stats-inventories
        if (plugin != null && plugin.getStatsInventoryManager() != null) {
            for (var entry : plugin.getStatsInventoryManager().getCachedPlayerBags(player.getUniqueId()).entrySet()) {
                var bagData = entry.getValue();
                boolean bagModified = false;
                for (Integer slot : new ArrayList<>(bagData.getItems().keySet())) {
                    ItemStack vItem = bagData.getItem(slot);
                    if (vItem != null && isExpired(vItem, now)) {
                        bagData.setItem(slot, null);
                        bagModified = true;
                        notifyExpired(player, vItem);
                    }
                }
                if (bagModified) {
                    plugin.getStatsInventoryManager().saveInventoryAsync(bagData);
                    modified = true;
                }
            }
        }

        if (modified) {
            refreshPlayerState(player);
        }
    }

    public boolean sanitizeInventory(Inventory inv, long now, Player notifyPlayer) {
        if (inv == null) return false;
        ItemStack[] contents = inv.getContents();
        boolean modified = false;
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() == Material.AIR) continue;
            if (isExpired(item, now)) {
                contents[i] = null;
                modified = true;
                if (notifyPlayer != null) notifyExpired(notifyPlayer, item);
            } else if (sanitizeNestedContainer(item, now, 0)) {
                modified = true;
                if (notifyPlayer != null) notifyExpired(notifyPlayer, item);
            }
        }
        if (modified) {
            inv.setContents(contents);
        }
        return modified;
    }

    public boolean containsOrHasNestedExpired(ItemStack item, long now) {
        if (item == null || item.getType() == Material.AIR) return false;
        if (isExpired(item, now)) return true;
        return checkNestedExpired(item, now, 0);
    }

    private boolean checkNestedExpired(ItemStack item, long now, int depth) {
        if (depth >= MAX_CONTAINER_DEPTH || item == null || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof BundleMeta bundle) {
            for (ItemStack inner : bundle.getItems()) {
                if (inner != null && !inner.getType().isAir()) {
                    if (isExpired(inner, now) || checkNestedExpired(inner, now, depth + 1)) return true;
                }
            }
        }
        if (meta instanceof BlockStateMeta bsm && bsm.getBlockState() instanceof InventoryHolder holder) {
            for (ItemStack inner : holder.getInventory().getContents()) {
                if (inner != null && !inner.getType().isAir()) {
                    if (isExpired(inner, now) || checkNestedExpired(inner, now, depth + 1)) return true;
                }
            }
        }
        return false;
    }

    private boolean sanitizeNestedContainer(ItemStack containerItem, long now, int depth) {
        if (depth >= MAX_CONTAINER_DEPTH || containerItem == null || !containerItem.hasItemMeta()) return false;
        ItemMeta meta = containerItem.getItemMeta();
        boolean changed = false;

        if (meta instanceof BundleMeta bundle) {
            List<ItemStack> kept = new ArrayList<>();
            boolean bundleChanged = false;
            for (ItemStack inner : bundle.getItems()) {
                if (inner == null || inner.getType() == Material.AIR) continue;
                if (isExpired(inner, now)) {
                    bundleChanged = true;
                } else {
                    if (sanitizeNestedContainer(inner, now, depth + 1)) {
                        bundleChanged = true;
                    }
                    kept.add(inner);
                }
            }
            if (bundleChanged) {
                bundle.setItems(kept);
                containerItem.setItemMeta(bundle);
                changed = true;
            }
        }

        if (meta instanceof BlockStateMeta bsm && bsm.getBlockState() instanceof InventoryHolder holder) {
            Inventory inv = holder.getInventory();
            ItemStack[] innerContents = inv.getContents();
            boolean shulkerChanged = false;
            for (int i = 0; i < innerContents.length; i++) {
                ItemStack inner = innerContents[i];
                if (inner == null || inner.getType() == Material.AIR) continue;
                if (isExpired(inner, now)) {
                    innerContents[i] = null;
                    shulkerChanged = true;
                } else if (sanitizeNestedContainer(inner, now, depth + 1)) {
                    shulkerChanged = true;
                }
            }
            if (shulkerChanged && holder instanceof org.bukkit.block.BlockState bs) {
                inv.setContents(innerContents);
                bsm.setBlockState(bs);
                containerItem.setItemMeta(bsm);
                changed = true;
            }
        }

        return changed;
    }

    private void refreshPlayerState(Player player) {
        if (player == null || !player.isOnline()) return;
        if (statManager != null) {
            statManager.recalculate(player);
        }
        if (plugin != null && plugin.getSkillManager() != null) {
            plugin.getSkillManager().rebuildPlayerIndex(player);
        }
    }

    private void notifyExpired(Player player, ItemStack item) {
        if (player == null || !player.isOnline()) return;
        Location loc = player.getLocation().add(0, 1, 0);
        if (loc.getWorld() != null) {
            player.getWorld().spawnParticle(Particle.SMOKE, loc, 20, 0.3, 0.3, 0.3, 0.05);
            player.playSound(loc, Sound.BLOCK_FIRE_EXTINGUISH, 0.7f, 1.0f);
        }
        if (messageManager != null) {
            messageManager.send(player, "item-expired", "&cAn item in your inventory has expired and dissolved into dust!");
        } else {
            player.sendMessage(TextUtility.formatMessage("&cAn item in your inventory has expired and dissolved into dust!"));
        }
    }

    // --- Event Listeners (Anti-Exploit Checkpoints) ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        long now = System.currentTimeMillis();
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();

        // Block merging two stacks with different expiration timestamps
        if (current != null && cursor != null && hasDifferentExpiration(current, cursor)) {
            event.setCancelled(true);
            return;
        }

        if (hasBypass(player)) return;

        boolean removed = false;
        if (current != null && !current.getType().isAir()) {
            if (isExpired(current, now)) {
                event.setCurrentItem(null);
                event.setCancelled(true);
                notifyExpired(player, current);
                removed = true;
            } else if (sanitizeNestedContainer(current, now, 0)) {
                event.setCurrentItem(current);
                notifyExpired(player, current);
                removed = true;
            }
        }

        if (cursor != null && !cursor.getType().isAir()) {
            if (isExpired(cursor, now)) {
                event.getView().setCursor(null);
                event.setCancelled(true);
                notifyExpired(player, cursor);
                removed = true;
            } else if (sanitizeNestedContainer(cursor, now, 0)) {
                event.getView().setCursor(cursor);
                notifyExpired(player, cursor);
                removed = true;
            }
        }

        if (event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0) {
            ItemStack hotbar = player.getInventory().getItem(event.getHotbarButton());
            if (hotbar != null && !hotbar.getType().isAir()) {
                if (isExpired(hotbar, now)) {
                    player.getInventory().setItem(event.getHotbarButton(), null);
                    event.setCancelled(true);
                    notifyExpired(player, hotbar);
                    removed = true;
                } else if (sanitizeNestedContainer(hotbar, now, 0)) {
                    player.getInventory().setItem(event.getHotbarButton(), hotbar);
                    notifyExpired(player, hotbar);
                    removed = true;
                }
            }
        } else if (event.getClick() == ClickType.SWAP_OFFHAND) {
            ItemStack offhand = player.getInventory().getItemInOffHand();
            if (offhand != null && !offhand.getType().isAir()) {
                if (isExpired(offhand, now)) {
                    player.getInventory().setItemInOffHand(null);
                    event.setCancelled(true);
                    notifyExpired(player, offhand);
                    removed = true;
                } else if (sanitizeNestedContainer(offhand, now, 0)) {
                    player.getInventory().setItemInOffHand(offhand);
                    notifyExpired(player, offhand);
                    removed = true;
                }
            }
        }

        if (removed) {
            scheduler.runEntity(player, () -> refreshPlayerState(player));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        long now = System.currentTimeMillis();

        ItemStack oldCursor = event.getOldCursor();
        for (Map.Entry<Integer, ItemStack> entry : event.getNewItems().entrySet()) {
            ItemStack existing = event.getView().getItem(entry.getKey());
            if (existing != null && oldCursor != null && hasDifferentExpiration(existing, oldCursor)) {
                event.setCancelled(true);
                return;
            }
        }

        if (hasBypass(player)) return;

        if (oldCursor != null && !oldCursor.getType().isAir()) {
            if (isExpired(oldCursor, now)) {
                event.setCancelled(true);
                event.setCursor(null);
                notifyExpired(player, oldCursor);
                scheduler.runEntity(player, () -> refreshPlayerState(player));
            } else if (sanitizeNestedContainer(oldCursor, now, 0)) {
                notifyExpired(player, oldCursor);
                scheduler.runEntity(player, () -> refreshPlayerState(player));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player) || hasBypass(player)) return;
        long now = System.currentTimeMillis();
        sanitizeInventory(event.getInventory(), now, player);
        checkPlayerInventory(player, now);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player) || hasBypass(player)) return;
        long now = System.currentTimeMillis();
        sanitizeInventory(event.getInventory(), now, player);
        checkPlayerInventory(player, now);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryMove(InventoryMoveItemEvent event) {
        long now = System.currentTimeMillis();
        ItemStack item = event.getItem();
        if (isExpired(item, now)) {
            event.setCancelled(true);
            Inventory src = event.getSource();
            scheduler.runGlobal(() -> sanitizeInventory(src, now, null));
        } else if (checkNestedExpired(item, now, 0)) {
            sanitizeNestedContainer(item, now, 0);
            event.setItem(item);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        long now = System.currentTimeMillis();
        Item ground = event.getItem();
        ItemStack stack = ground.getItemStack();
        if (isExpired(stack, now)) {
            event.setCancelled(true);
            ground.remove();
        } else if (sanitizeNestedContainer(stack, now, 0)) {
            ground.setItemStack(stack);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockDispense(BlockDispenseEvent event) {
        if (containsOrHasNestedExpired(event.getItem(), System.currentTimeMillis())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFurnaceSmelt(FurnaceSmeltEvent event) {
        if (isExpired(event.getSource())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFurnaceBurn(FurnaceBurnEvent event) {
        if (isExpired(event.getFuel())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBrew(BrewEvent event) {
        if (isExpired(event.getContents().getIngredient())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        if (hasBypass(player)) return;

        ItemStack item = player.getInventory().getItem(event.getNewSlot());
        long now = System.currentTimeMillis();
        if (item != null && !item.getType().isAir()) {
            if (isExpired(item, now)) {
                player.getInventory().setItem(event.getNewSlot(), null);
                notifyExpired(player, item);
                scheduler.runEntity(player, () -> refreshPlayerState(player));
            } else if (sanitizeNestedContainer(item, now, 0)) {
                player.getInventory().setItem(event.getNewSlot(), item);
                notifyExpired(player, item);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (hasBypass(player)) return;
        long now = System.currentTimeMillis();
        boolean removed = false;

        ItemStack main = event.getMainHandItem();
        if (main != null && !main.getType().isAir()) {
            if (isExpired(main, now)) {
                event.setMainHandItem(null);
                notifyExpired(player, main);
                removed = true;
            } else if (sanitizeNestedContainer(main, now, 0)) {
                event.setMainHandItem(main);
                notifyExpired(player, main);
                removed = true;
            }
        }

        ItemStack off = event.getOffHandItem();
        if (off != null && !off.getType().isAir()) {
            if (isExpired(off, now)) {
                event.setOffHandItem(null);
                notifyExpired(player, off);
                removed = true;
            } else if (sanitizeNestedContainer(off, now, 0)) {
                event.setOffHandItem(off);
                notifyExpired(player, off);
                removed = true;
            }
        }

        if (removed) {
            scheduler.runEntity(player, () -> refreshPlayerState(player));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (hasBypass(player)) return;
        long now = System.currentTimeMillis();
        Item drop = event.getItemDrop();
        ItemStack stack = drop.getItemStack();
        if (isExpired(stack, now)) {
            drop.remove();
            notifyExpired(player, stack);
            scheduler.runEntity(player, () -> refreshPlayerState(player));
        } else if (sanitizeNestedContainer(stack, now, 0)) {
            drop.setItemStack(stack);
            notifyExpired(player, stack);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player) || hasBypass(player)) return;
        long now = System.currentTimeMillis();
        Item ground = event.getItem();
        ItemStack stack = ground.getItemStack();
        if (isExpired(stack, now)) {
            event.setCancelled(true);
            ground.remove();
            notifyExpired(player, stack);
            scheduler.runEntity(player, () -> refreshPlayerState(player));
        } else if (sanitizeNestedContainer(stack, now, 0)) {
            ground.setItemStack(stack);
            notifyExpired(player, stack);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onItemMerge(ItemMergeEvent event) {
        long now = System.currentTimeMillis();
        Item entity = event.getEntity();
        Item target = event.getTarget();
        ItemStack s1 = entity.getItemStack();
        ItemStack s2 = target.getItemStack();

        if (isExpired(s1, now)) {
            event.setCancelled(true);
            entity.remove();
            return;
        }
        if (isExpired(s2, now)) {
            event.setCancelled(true);
            target.remove();
            return;
        }
        if (hasDifferentExpiration(s1, s2)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof ItemFrame)) return;
        Player player = event.getPlayer();
        ItemStack hand = player.getInventory().getItem(event.getHand());
        if (containsOrHasNestedExpired(hand, System.currentTimeMillis())) {
            event.setCancelled(true);
            if (!hasBypass(player)) {
                player.getInventory().setItem(event.getHand(), null);
                notifyExpired(player, hand);
                scheduler.runEntity(player, () -> refreshPlayerState(player));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStandManipulate(PlayerArmorStandManipulateEvent event) {
        Player player = event.getPlayer();
        ItemStack playerItem = event.getPlayerItem();
        if (containsOrHasNestedExpired(playerItem, System.currentTimeMillis())) {
            event.setCancelled(true);
            if (!hasBypass(player)) {
                checkPlayerInventory(player, System.currentTimeMillis());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (hasBypass(player)) return;
        long now = System.currentTimeMillis();
        event.getDrops().removeIf(drop -> {
            if (drop == null || drop.getType() == Material.AIR) return false;
            if (isExpired(drop, now)) return true;
            sanitizeNestedContainer(drop, now, 0);
            return false;
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        scheduler.runEntity(player, () -> checkPlayerInventory(player, System.currentTimeMillis()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        scheduler.runEntity(player, () -> checkPlayerInventory(player, System.currentTimeMillis()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        scheduler.runEntity(player, () -> checkPlayerInventory(player, System.currentTimeMillis()));
    }
}
