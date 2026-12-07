package com.github.orenaidaucac.royItems.statsinv;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.text.TextUtility;
import com.github.orenaidaucac.royItems.item.ItemPDCManager;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.stat.StatModifier;
import com.github.orenaidaucac.royItems.stat.StatType;
import com.github.orenaidaucac.royItems.statsinv.StatsInventoryDefinition.*;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared virtual inventory GUI session per {@code (ownerUuid, invId)}.
 * Multiple viewers (owner + admin) share the exact same backing inventory and
 * refresh atomically on any change to eliminate race/duplication exploits.
 */
public class StatsInventoryGui implements InventoryHolder {

    private final StatsInventoryManager manager;
    private final StatsInventoryDefinition def;
    private final StatsInventoryData data;
    private final Runnable onEmptyCallback;
    private final Inventory inventory;
    private final Set<UUID> viewers = ConcurrentHashMap.newKeySet();

    public StatsInventoryGui(StatsInventoryManager manager,
                             StatsInventoryDefinition def,
                             StatsInventoryData data,
                             Runnable onEmptyCallback) {
        this.manager = manager;
        this.def = def;
        this.data = data;
        this.onEmptyCallback = onEmptyCallback;
        this.inventory = Bukkit.createInventory(this, def.getSize(), formatTitle(null));
        renderAll(null);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public StatsInventoryDefinition getDefinition() {
        return def;
    }

    public StatsInventoryData getData() {
        return data;
    }

    public void openFor(Player viewer) {
        if (viewer == null || !viewer.isOnline()) return;
        viewers.add(viewer.getUniqueId());
        renderAll(viewer);
        viewer.openInventory(inventory);
    }

    public void handleClose(Player viewer) {
        if (viewer == null) return;
        viewers.remove(viewer.getUniqueId());
        if (viewers.isEmpty() && onEmptyCallback != null) {
            onEmptyCallback.run();
        }
    }

    public void closeViewer(Player viewer) {
        if (viewer == null) return;
        viewers.remove(viewer.getUniqueId());
        if (viewer.getOpenInventory().getTopInventory().getHolder() == this) {
            viewer.closeInventory();
        }
    }

    public void closeAllViewers() {
        for (UUID id : new ArrayList<>(viewers)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) {
                p.closeInventory();
            }
        }
        viewers.clear();
    }

    public void renderAll(Player contextViewer) {
        Player p = contextViewer;
        if (p == null) {
            for (UUID id : viewers) {
                Player candidate = Bukkit.getPlayer(id);
                if (candidate != null && candidate.isOnline()) {
                    p = candidate;
                    break;
                }
            }
        }

        inventory.clear();

        for (Map.Entry<Integer, GuiIconConfig> entry : def.getDecorativeIcons().entrySet()) {
            inventory.setItem(entry.getKey(), buildIconItem(entry.getValue(), p, null));
        }

        for (Map.Entry<Integer, SlotConfig> entry : def.getItemSlots().entrySet()) {
            int slot = entry.getKey();
            SlotConfig slotCfg = entry.getValue();
            if (!manager.isSlotUnlockedFor(p, def, data, slotCfg)) {
                inventory.setItem(slot, buildLockedSlotItem(slotCfg, p));
            } else {
                ItemStack stored = data.getItem(slot);
                if (stored != null && !stored.getType().isAir()) {
                    inventory.setItem(slot, decorateItemPreviewIfExpired(stored));
                }
            }
        }

        for (Map.Entry<Integer, GuiIconConfig> entry : def.getInfoSlots().entrySet()) {
            inventory.setItem(entry.getKey(), buildIconItem(entry.getValue(), p, "INFO"));
        }
        for (Map.Entry<Integer, GuiIconConfig> entry : def.getStatsSummarySlots().entrySet()) {
            inventory.setItem(entry.getKey(), buildIconItem(entry.getValue(), p, "STATS"));
        }
        for (Map.Entry<Integer, GuiIconConfig> entry : def.getSetBonusSlots().entrySet()) {
            inventory.setItem(entry.getKey(), buildIconItem(entry.getValue(), p, "RESONANCE"));
        }
    }

    private ItemStack decorateItemPreviewIfExpired(ItemStack stored) {
        RoyItems plugin = manager.getPlugin();
        if (!com.github.orenaidaucac.royItems.mechanics.ExpirationManager.isExpired(manager.getPdcManager(), stored)) {
            return stored.clone();
        }
        ItemStack copy = stored.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta != null) {
            List<Component> lore = meta.hasLore() && meta.lore() != null
                    ? new ArrayList<>(Objects.requireNonNull(meta.lore()))
                    : new ArrayList<>();
            lore.add(Component.empty());
            lore.add(TextUtility.formatGui(plugin.getMessageManager().getRawMessage("statsinv-item-expired-badge", "&c✖ EXPIRED")));
            meta.lore(lore);
            copy.setItemMeta(meta);
        }
        return copy;
    }

    public void handleClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player actor)) {
            event.setCancelled(true);
            return;
        }
        if (manager.isShuttingDownOrReloading()) {
            event.setCancelled(true);
            actor.closeInventory();
            return;
        }

        // Block dangerous inventory-wide actions (collect-to-cursor, creative middle-click, swap-offhand)
        ClickType click = event.getClick();
        if (click == ClickType.CREATIVE
                || click == ClickType.DOUBLE_CLICK
                || event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
            return;
        }

        Inventory clickedInv = event.getClickedInventory();
        if (clickedInv == null) {
            event.setCancelled(true);
            return;
        }

        boolean clickedTop = (clickedInv == inventory);
        if (!clickedTop) {
            // Player clicked their own bottom inventory
            if (event.isShiftClick()) {
                event.setCancelled(true);
                handleShiftClickFromPlayer(actor, event);
            }
            return;
        }

        // Everything in top GUI is handled deterministically and cancelled by default
        event.setCancelled(true);
        int slot = event.getRawSlot();
        SlotConfig slotCfg = def.getItemSlots().get(slot);
        if (slotCfg == null) {
            // Decorative or info slot -> non-interactive
            return;
        }

        if (!manager.checkAndTouchSwapCooldown(actor.getUniqueId(), def)) {
            manager.getPlugin().getMessageManager().send(actor, "statsinv-swap-cooldown");
            return;
        }

        // Locked slot click -> attempt unlock
        if (!manager.isSlotUnlockedFor(actor, def, data, slotCfg)) {
            if (manager.tryUnlockSlot(actor, def, data, slotCfg)) {
                renderAll(actor);
                manager.recalculateOwner(data.getOwnerUuid());
            }
            return;
        }

        // Resolve candidate item (cursor or number-key hotbar swap)
        if (click == ClickType.NUMBER_KEY) {
            handleNumberKeySwap(actor, slot, event.getHotbarButton());
            return;
        }
        if (click == ClickType.SWAP_OFFHAND) {
            ItemStack offhand = actor.getInventory().getItemInOffHand();
            handleDirectSwap(actor, slot, offhand, newItem -> actor.getInventory().setItemInOffHand(newItem));
            return;
        }

        // Shift-click item out of bag into player inventory
        if (event.isShiftClick()) {
            ItemStack existing = data.getItem(slot);
            if (existing == null || existing.getType().isAir()) return;
            Map<Integer, ItemStack> leftover = actor.getInventory().addItem(existing.clone());
            if (!leftover.isEmpty()) {
                manager.getPlugin().getMessageManager().send(actor, "statsinv-player-inv-full");
                manager.playSound(actor, def.getRejectSound());
                return;
            }
            data.setItem(slot, null);
            manager.saveInventoryAsync(data);
            manager.playSound(actor, def.getTakeSound());
            manager.audit(actor, data.getOwnerUuid(), def.getId(), "TAKE", slot, describeItem(existing));
            renderAll(actor);
            manager.recalculateOwner(data.getOwnerUuid());
            return;
        }

        ItemStack cursor = event.getCursor();
        handleDirectSwap(actor, slot, cursor, actor::setItemOnCursor);
    }

    private void handleNumberKeySwap(Player actor, int slot, int hotbarButton) {
        if (hotbarButton < 0 || hotbarButton > 8) return;
        ItemStack hotbarItem = actor.getInventory().getItem(hotbarButton);
        handleDirectSwap(actor, slot, hotbarItem, newItem -> actor.getInventory().setItem(hotbarButton, newItem));
    }

    private void handleDirectSwap(Player actor,
                                  int slot,
                                  ItemStack incoming,
                                  java.util.function.Consumer<ItemStack> returnSlotSetter) {
        ItemStack existing = data.getItem(slot);
        boolean hasIncoming = (incoming != null && !incoming.getType().isAir());
        boolean hasExisting = (existing != null && !existing.getType().isAir());

        if (!hasIncoming && !hasExisting) return;

        if (hasIncoming) {
            String err = manager.validatePlacement(actor, def, data, slot, incoming);
            if (err != null) {
                manager.getPlugin().getMessageManager().send(actor, err);
                manager.playSound(actor, def.getRejectSound());
                manager.playParticle(actor, def.getRejectParticle());
                return;
            }
        }

        ItemStack toStore = hasIncoming ? incoming.clone() : null;
        ItemStack toReturn = hasExisting ? existing.clone() : null;

        data.setItem(slot, toStore);
        returnSlotSetter.accept(toReturn);
        manager.saveInventoryAsync(data);

        if (hasIncoming) {
            manager.playSound(actor, def.getPlaceSound());
            manager.playParticle(actor, def.getPlaceParticle());
            manager.audit(actor, data.getOwnerUuid(), def.getId(), "PLACE", slot, describeItem(toStore));
        } else {
            manager.playSound(actor, def.getTakeSound());
            manager.audit(actor, data.getOwnerUuid(), def.getId(), "TAKE", slot, describeItem(toReturn));
        }

        renderAll(actor);
        manager.recalculateOwner(data.getOwnerUuid());
    }

    private void handleShiftClickFromPlayer(Player actor, InventoryClickEvent event) {
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType().isAir()) return;
        if (!manager.checkAndTouchSwapCooldown(actor.getUniqueId(), def)) {
            manager.getPlugin().getMessageManager().send(actor, "statsinv-swap-cooldown");
            return;
        }

        String lastErr = null;
        for (Map.Entry<Integer, SlotConfig> entry : def.getItemSlots().entrySet()) {
            int slot = entry.getKey();
            if (data.getItem(slot) != null) continue;
            String err = manager.validatePlacement(actor, def, data, slot, clicked);
            if (err == null) {
                data.setItem(slot, clicked.clone());
                event.setCurrentItem(null);
                manager.saveInventoryAsync(data);
                manager.playSound(actor, def.getPlaceSound());
                manager.playParticle(actor, def.getPlaceParticle());
                manager.audit(actor, data.getOwnerUuid(), def.getId(), "SHIFT_PLACE", slot, describeItem(clicked));
                renderAll(actor);
                manager.recalculateOwner(data.getOwnerUuid());
                return;
            }
            lastErr = err;
        }

        if (lastErr != null) {
            manager.getPlugin().getMessageManager().send(actor, lastErr);
            manager.playSound(actor, def.getRejectSound());
            manager.playParticle(actor, def.getRejectParticle());
        }
    }

    public void handleDrag(InventoryDragEvent event) {
        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < inventory.getSize()) {
                event.setCancelled(true);
                return;
            }
        }
    }

    private Component formatTitle(Player viewer) {
        String raw = def.getTitle()
                .replace("#used#", String.valueOf(data.getUsedSlotCount()))
                .replace("#max#", String.valueOf(def.getEffectiveMaxTotal()))
                .replace("#player#", data.getOwnerName() != null ? data.getOwnerName() : "");
        if (viewer != null && manager.getIntegration().hasPlaceholderAPI()) {
            raw = PlaceholderAPI.setPlaceholders(viewer, raw);
        }
        return TextUtility.formatGui(raw);
    }

    private ItemStack buildLockedSlotItem(SlotConfig slotCfg, Player viewer) {
        SlotUnlockConfig unlock = slotCfg.getUnlock();
        GuiIconConfig icon = unlock != null && unlock.getLockedIcon() != null
                ? unlock.getLockedIcon()
                : defaultLockedIcon();
        return buildIconItem(icon, viewer, null, unlock);
    }

    private GuiIconConfig defaultLockedIcon() {
        GuiIconConfig icon = new GuiIconConfig();
        icon.setMaterial(Material.IRON_BARS);
        icon.setName("&c&lLocked Slot");
        return icon;
    }

    private ItemStack buildIconItem(GuiIconConfig cfg, Player viewer, String specialKind) {
        return buildIconItem(cfg, viewer, specialKind, null);
    }

    private ItemStack buildIconItem(GuiIconConfig cfg,
                                    Player viewer,
                                    String specialKind,
                                    SlotUnlockConfig unlock) {
        Material mat = cfg.getMaterial() != null ? cfg.getMaterial() : Material.GRAY_STAINED_GLASS_PANE;
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        if (cfg.isPlayerHead() && meta instanceof SkullMeta skull) {
            OfflinePlayer offline = Bukkit.getOfflinePlayer(data.getOwnerUuid());
            skull.setOwningPlayer(offline);
        }

        String name = applyPlaceholders(cfg.getName(), viewer, unlock);
        if (name != null) {
            meta.displayName(TextUtility.formatGui(name));
        }

        List<String> finalLore = new ArrayList<>();
        for (String line : cfg.getLore()) {
            if ("#stats_summary#".equalsIgnoreCase(line.trim())) {
                finalLore.addAll(buildStatsSummaryLines());
            } else if ("#resonance_summary#".equalsIgnoreCase(line.trim())) {
                finalLore.addAll(buildResonanceSummaryLines());
            } else {
                finalLore.add(applyPlaceholders(line, viewer, unlock));
            }
        }
        if ("INFO".equals(specialKind) && !cfg.getLore().stream().anyMatch(l -> l.contains("#items_status#"))) {
            finalLore.addAll(buildItemStatusLines(viewer));
        }
        if (!finalLore.isEmpty()) {
            meta.lore(TextUtility.formatGuiLore(finalLore));
        }

        if (cfg.isGlow()) {
            meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        }
        if (cfg.getCustomModelData() > 0) {
            meta.setCustomModelData(cfg.getCustomModelData());
        }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        return item;
    }

    private List<String> buildStatsSummaryLines() {
        Map<StatType, StatModifier> contrib = manager.computeBagStatContribution(data.getOwnerUuid(), def);
        if (contrib.isEmpty()) {
            return List.of(manager.getPlugin().getMessageManager().getRawMessage("statsinv-summary-empty", "&7No active stats."));
        }
        List<String> lines = new ArrayList<>();
        for (Map.Entry<StatType, StatModifier> entry : contrib.entrySet()) {
            StatModifier m = entry.getValue();
            if (Math.abs(m.getFlat()) < 0.0001 && Math.abs(m.getPercent()) < 0.0001) continue;
            String val = Math.abs(m.getFlat()) >= 0.0001
                    ? "+" + StatsInventoryManager.formatNumber(m.getFlat())
                    : "+" + StatsInventoryManager.formatNumber(m.getPercent() * 100.0) + "%";
            lines.add("&7• &b" + entry.getKey().getDefaultDisplayName() + ": &a" + val);
        }
        return lines.isEmpty()
                ? List.of(manager.getPlugin().getMessageManager().getRawMessage("statsinv-summary-empty", "&7No active stats."))
                : lines;
    }

    private List<String> buildResonanceSummaryLines() {
        if (def.getResonanceBonuses().isEmpty()) {
            return List.of(manager.getPlugin().getMessageManager().getRawMessage("statsinv-resonance-none", "&7No resonance sets."));
        }
        Set<String> activeIds = new HashSet<>();
        for (ResonanceBonus b : manager.getActiveResonanceBonuses(def, data)) {
            activeIds.add(b.getId());
        }
        List<String> lines = new ArrayList<>();
        for (ResonanceBonus b : def.getResonanceBonuses()) {
            boolean active = activeIds.contains(b.getId());
            lines.add((active ? "&a✔ " : "&7✖ ") + b.getDisplayName()
                    + (active ? " &8(&aActive&8)" : " &8(&cLocked&8)"));
        }
        return lines;
    }

    private List<String> buildItemStatusLines(Player viewer) {
        List<String> lines = new ArrayList<>();
        RoyItems plugin = manager.getPlugin();
        ItemPDCManager pdc = manager.getPdcManager();
        for (Map.Entry<Integer, ItemStack> entry : data.getItems().entrySet()) {
            ItemStack item = entry.getValue();
            if (item == null || item.getType().isAir()) continue;
            String id = pdc.getId(item);
            ItemType type = pdc.getType(item);
            if (id == null) continue;
            boolean expired = com.github.orenaidaucac.royItems.mechanics.ExpirationManager.isExpired(pdc, item);
            boolean meetsReq = true;
            if (viewer != null && plugin.getRequirementChecker() != null && type != null) {
                com.github.orenaidaucac.royItems.item.ItemDefinition itemDef = manager.getRegistry().get(type, id);
                if (itemDef != null) {
                    meetsReq = plugin.getRequirementChecker().canUse(viewer, itemDef);
                }
            }
            String badge = expired
                    ? plugin.getMessageManager().getRawMessage("statsinv-status-expired", "&4[Expired]")
                    : (!meetsReq
                    ? plugin.getMessageManager().getRawMessage("statsinv-status-locked", "&c[Locked]")
                    : plugin.getMessageManager().getRawMessage("statsinv-status-active", "&a[Active]"));
            lines.add("&7• &f" + id + " " + badge);
        }
        return lines;
    }

    private String applyPlaceholders(String input, Player viewer, SlotUnlockConfig unlock) {
        if (input == null) return "";
        String out = input
                .replace("#used#", String.valueOf(data.getUsedSlotCount()))
                .replace("#max#", String.valueOf(def.getEffectiveMaxTotal()))
                .replace("#player#", data.getOwnerName() != null ? data.getOwnerName() : "")
                .replace("#resonance_count#", String.valueOf(manager.getActiveResonanceBonuses(def, data).size()));
        if (unlock != null) {
            out = out.replace("#cost#", StatsInventoryManager.formatNumber(unlock.getCost()))
                    .replace("#currency#", unlock.getCurrencyId() != null && !unlock.getCurrencyId().isBlank()
                            ? unlock.getCurrencyId()
                            : unlock.getType().name());
        }
        if (viewer != null && manager.getIntegration().hasPlaceholderAPI()) {
            out = PlaceholderAPI.setPlaceholders(viewer, out);
        }
        return out;
    }

    private String describeItem(ItemStack item) {
        if (item == null) return "EMPTY";
        String id = manager.getPdcManager().getId(item);
        return (id != null ? id : item.getType().name()) + "x" + item.getAmount();
    }
}
