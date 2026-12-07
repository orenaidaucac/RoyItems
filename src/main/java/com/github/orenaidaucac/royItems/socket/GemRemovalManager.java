package com.github.orenaidaucac.royItems.socket;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.message.MessageManager;
import com.github.orenaidaucac.royItems.core.text.TextUtility;
import com.github.orenaidaucac.royItems.item.*;
import com.github.orenaidaucac.royItems.lore.DynamicLoreEngine;
import com.github.orenaidaucac.royItems.stat.StatManager;
import com.github.orenaidaucac.royItems.statsinv.StatsInventoryManager;
import dev.triumphteam.gui.guis.Gui;
import dev.triumphteam.gui.guis.GuiItem;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Manages TriumphGUI selection and safe drag-and-drop removal of {@code GEM_STONE}s
 * using {@code CONSUMABLE} items configured with {@code remove-gems:}.
 * All GUI layout, icons, texts, navigation, and sounds are loaded from
 * {@code gui/remove-gems-gui.yml}.
 */
public class GemRemovalManager {

    public record SlottedGemEntry(int socketIndex, String rawEntry, ItemDefinition gemDef, boolean protectedDefault) {}

    private final RoyItems plugin;
    private final ItemRegistry registry;
    private final ItemPDCManager pdcManager;
    private final ItemBuilder itemBuilder;
    private final DynamicLoreEngine loreEngine;
    private final MessageManager messageManager;
    private final StatManager statManager;

    private final GemRemovalGuiConfig guiConfig = new GemRemovalGuiConfig();
    private final Map<UUID, Gui> openGuis = new ConcurrentHashMap<>();

    public GemRemovalManager(RoyItems plugin,
                             ItemRegistry registry,
                             ItemPDCManager pdcManager,
                             ItemBuilder itemBuilder,
                             DynamicLoreEngine loreEngine,
                             MessageManager messageManager,
                             StatManager statManager) {
        this.plugin = plugin;
        this.registry = registry;
        this.pdcManager = pdcManager;
        this.itemBuilder = itemBuilder;
        this.loreEngine = loreEngine;
        this.messageManager = messageManager;
        this.statManager = statManager;
        loadConfig();
    }

    public void loadConfig() {
        if (plugin == null) return;
        File file = new File(plugin.getDataFolder(), "gui/remove-gems-gui.yml");
        if (!file.exists()) {
            try {
                plugin.saveResource("gui/remove-gems-gui.yml", false);
            } catch (IllegalArgumentException ignored) {}
        }
        if (file.exists()) {
            guiConfig.load(YamlConfiguration.loadConfiguration(file));
        }
    }

    public GemRemovalGuiConfig getGuiConfig() {
        return guiConfig;
    }

    public boolean isGlobalProtectDefaultGems() {
        return plugin != null && plugin.getConfig().getBoolean("gem-removal.protect-default-gems", true);
    }

    public List<SlottedGemEntry> inspectSlottedGems(ItemStack targetItem, GemRemovalConfig config) {
        if (targetItem == null || !pdcManager.isRoyItem(targetItem)) return Collections.emptyList();
        ItemType type = pdcManager.getType(targetItem);
        String id = pdcManager.getId(targetItem);
        ItemDefinition targetDef = registry.get(type, id);
        if (targetDef == null) return Collections.emptyList();

        String socketsRaw = pdcManager.getSocketsData(targetItem);
        List<String> slotted = ItemBuilder.deserializeSockets(socketsRaw);
        if (slotted.isEmpty()) return Collections.emptyList();

        boolean protectDefaults = config.getProtectDefaultGems() != null
                ? config.getProtectDefaultGems()
                : isGlobalProtectDefaultGems();

        List<SlottedGemEntry> entries = new ArrayList<>();
        for (int i = 0; i < slotted.size(); i++) {
            String raw = slotted.get(i);
            if (raw == null || raw.isBlank()) continue;

            ItemDefinition gemDef = resolveGemDefinition(raw);
            String gemId = gemDef != null ? gemDef.getId() : raw;
            String gemTypeId = gemDef != null ? gemDef.getGemId() : null;
            if (!config.isGemAllowed(gemId, gemTypeId)) continue;

            boolean isProtected = false;
            if (protectDefaults && targetDef.getGemSockets() != null && i < targetDef.getGemSockets().size()) {
                String defSocket = targetDef.getGemSockets().get(i);
                if (defSocket != null && (defSocket.equalsIgnoreCase(raw)
                        || (gemDef != null && defSocket.equalsIgnoreCase(gemDef.getId())))
                        && registry.get(ItemType.GEM_STONE, defSocket) != null) {
                    isProtected = true;
                }
            }
            entries.add(new SlottedGemEntry(i, raw, gemDef, isProtected));
        }
        return entries;
    }

    public ItemDefinition resolveGemDefinition(String rawEntry) {
        return GemSocketManager.resolveGemDefinition(registry, rawEntry);
    }

    public void openRemovalGui(Player player,
                               int targetSlot,
                               ItemStack targetSnapshot,
                               ItemStack consumableSnapshot,
                               GemRemovalConfig config) {
        openRemovalGui(player, targetSlot, targetSnapshot, consumableSnapshot, config, 1);
    }

    public void openRemovalGui(Player player,
                               int targetSlot,
                               ItemStack targetSnapshot,
                               ItemStack consumableSnapshot,
                               GemRemovalConfig config,
                               int page) {
        List<SlottedGemEntry> entries = inspectSlottedGems(targetSnapshot, config);
        if (entries.isEmpty()) {
            messageManager.send(player, "gem-removal-no-gems");
            return;
        }

        String targetId = pdcManager.getId(targetSnapshot);
        ItemType targetType = pdcManager.getType(targetSnapshot);
        ItemDefinition targetDef = (targetType != null && targetId != null) ? registry.get(targetType, targetId) : null;
        String targetName = targetDef != null && targetDef.getName() != null
                ? targetDef.getName()
                : (targetId != null ? targetId : targetSnapshot.getType().name());

        String rawTitle = replaceCommonPlaceholders(guiConfig.getTitle(), player, targetId, targetName, config);

        int size = guiConfig.getRows() * 9;
        Gui gui = Gui.gui()
                .title(TextUtility.formatGui(rawTitle))
                .rows(guiConfig.getRows())
                .disableAllInteractions()
                .create();

        // 1. Decorations
        for (GemRemovalGuiConfig.DecorationItem dec : guiConfig.getDecorations()) {
            ItemStack item = buildConfiguredItem(
                    dec.getMaterial(), dec.getCustomModelData(),
                    replaceCommonPlaceholders(dec.getName(), player, targetId, targetName, config),
                    replaceListPlaceholders(dec.getLore(), player, targetId, targetName, config));
            GuiItem guiItem = new GuiItem(item, e -> e.setCancelled(true));
            for (int slot : dec.getSlots()) {
                if (slot >= 0 && slot < size) {
                    gui.setItem(slot, guiItem);
                }
            }
        }

        // 2. Target preview
        int previewSlot = guiConfig.getTargetSlot();
        if (previewSlot >= 0 && previewSlot < size) {
            ItemStack preview = targetSnapshot.clone();
            ItemMeta pMeta = preview.getItemMeta();
            if (pMeta != null) {
                if (!guiConfig.isTargetKeepOriginalMeta()) {
                    pMeta.displayName(TextUtility.formatGui(
                            replaceCommonPlaceholders(guiConfig.getTargetPreviewName(), player, targetId, targetName, config)));
                    pMeta.lore(TextUtility.formatGuiLore(
                            replaceListPlaceholders(guiConfig.getTargetAppendLore(), player, targetId, targetName, config)));
                } else if (!guiConfig.getTargetAppendLore().isEmpty()) {
                    List<Component> lore = pMeta.hasLore() && pMeta.lore() != null
                            ? new ArrayList<>(Objects.requireNonNull(pMeta.lore()))
                            : new ArrayList<>();
                    lore.addAll(TextUtility.formatGuiLore(
                            replaceListPlaceholders(guiConfig.getTargetAppendLore(), player, targetId, targetName, config)));
                    pMeta.lore(lore);
                }
                preview.setItemMeta(pMeta);
            }
            gui.setItem(previewSlot, new GuiItem(preview, e -> e.setCancelled(true)));
        }

        // 3. Gem entries (paginated)
        List<Integer> gemSlots = guiConfig.getGemSlots();
        int perPage = Math.max(1, gemSlots.size());
        int totalPages = Math.max(1, (int) Math.ceil((double) entries.size() / perPage));
        int currentPage = Math.max(1, Math.min(page, totalPages));
        int start = (currentPage - 1) * perPage;
        int end = Math.min(entries.size(), start + perPage);

        for (int i = start; i < end; i++) {
            int guiSlot = gemSlots.get(i - start);
            if (guiSlot >= 0 && guiSlot < size) {
                gui.setItem(guiSlot, buildGemChoiceItem(
                        player, targetSlot, targetSnapshot, consumableSnapshot, config,
                        entries.get(i), targetId, targetName));
            }
        }

        // 4. Navigation
        GemRemovalGuiConfig.NavigationItem prev = guiConfig.getPreviousPage();
        if (currentPage > 1 && prev != null && prev.getSlot() >= 0 && prev.getSlot() < size) {
            ItemStack item = buildConfiguredItem(prev.getMaterial(), prev.getCustomModelData(),
                    replaceCommonPlaceholders(prev.getName(), player, targetId, targetName, config),
                    replaceListPlaceholders(prev.getLore(), player, targetId, targetName, config));
            gui.setItem(prev.getSlot(), new GuiItem(item, e -> {
                e.setCancelled(true);
                openRemovalGui(player, targetSlot, targetSnapshot, consumableSnapshot, config, currentPage - 1);
            }));
        }

        GemRemovalGuiConfig.NavigationItem next = guiConfig.getNextPage();
        if (currentPage < totalPages && next != null && next.getSlot() >= 0 && next.getSlot() < size) {
            ItemStack item = buildConfiguredItem(next.getMaterial(), next.getCustomModelData(),
                    replaceCommonPlaceholders(next.getName(), player, targetId, targetName, config),
                    replaceListPlaceholders(next.getLore(), player, targetId, targetName, config));
            gui.setItem(next.getSlot(), new GuiItem(item, e -> {
                e.setCancelled(true);
                openRemovalGui(player, targetSlot, targetSnapshot, consumableSnapshot, config, currentPage + 1);
            }));
        }

        GemRemovalGuiConfig.NavigationItem close = guiConfig.getCloseButton();
        if (close != null && close.getSlot() >= 0 && close.getSlot() < size) {
            ItemStack item = buildConfiguredItem(close.getMaterial(), close.getCustomModelData(),
                    replaceCommonPlaceholders(close.getName(), player, targetId, targetName, config),
                    replaceListPlaceholders(close.getLore(), player, targetId, targetName, config));
            gui.setItem(close.getSlot(), new GuiItem(item, e -> {
                e.setCancelled(true);
                player.closeInventory();
            }));
        }

        gui.setCloseGuiAction(e -> openGuis.remove(player.getUniqueId()));
        openGuis.put(player.getUniqueId(), gui);
        gui.open(player);
        playSound(player, guiConfig.getOpenSound());
    }

    private GuiItem buildGemChoiceItem(Player player,
                                       int targetSlot,
                                       ItemStack targetSnapshot,
                                       ItemStack consumableSnapshot,
                                       GemRemovalConfig config,
                                       SlottedGemEntry entry,
                                       String targetId,
                                       String targetName) {
        ItemStack icon;
        if (guiConfig.isUseGemItem() && entry.gemDef() != null) {
            icon = itemBuilder.build(entry.gemDef(), 1);
        } else {
            icon = new ItemStack(guiConfig.getFallbackMaterial());
        }

        String gemDisplayName = entry.gemDef() != null && entry.gemDef().getName() != null
                ? entry.gemDef().getName()
                : entry.rawEntry();
        String gemId = entry.gemDef() != null ? entry.gemDef().getId() : entry.rawEntry();
        String chanceStr = StatsInventoryManager.formatNumber(config.getChance());
        String socketIdxStr = String.valueOf(entry.socketIndex() + 1);

        ItemMeta meta = icon.getItemMeta();
        if (meta != null) {
            if ((guiConfig.getIconName() != null && !guiConfig.getIconName().isEmpty()) || entry.gemDef() == null || !guiConfig.isUseGemItem()) {
                String template = (guiConfig.getIconName() != null && !guiConfig.getIconName().isEmpty())
                        ? guiConfig.getIconName()
                        : "&b" + gemDisplayName;
                String formattedName = replaceGemPlaceholders(
                        template, player, targetId, targetName, gemDisplayName, gemId, socketIdxStr, chanceStr);
                meta.displayName(TextUtility.formatGui(formattedName));
            }
            if (guiConfig.getIconCustomModelData() > 0 && (!guiConfig.isUseGemItem() || entry.gemDef() == null)) {
                meta.setCustomModelData(guiConfig.getIconCustomModelData());
            }

            List<Component> lore = meta.hasLore() && meta.lore() != null
                    ? new ArrayList<>(Objects.requireNonNull(meta.lore()))
                    : new ArrayList<>();
            List<String> extraLines = entry.protectedDefault() ? guiConfig.getProtectedLore() : guiConfig.getIconLore();
            for (String line : extraLines) {
                lore.add(TextUtility.formatGui(replaceGemPlaceholders(
                        line, player, targetId, targetName, gemDisplayName, gemId, socketIdxStr, chanceStr)));
            }
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            icon.setItemMeta(meta);
        }

        return new GuiItem(icon, event -> {
            event.setCancelled(true);
            if (entry.protectedDefault()) {
                messageManager.send(player, "gem-removal-protected");
                playSound(player, guiConfig.getProtectedSound());
                return;
            }
            player.closeInventory();
            executeGemRemoval(player, targetSlot, targetSnapshot, consumableSnapshot, config, entry);
        });
    }

    public boolean executeGemRemoval(Player player,
                                     int targetSlot,
                                     ItemStack targetSnapshot,
                                     ItemStack consumableSnapshot,
                                     GemRemovalConfig config,
                                     SlottedGemEntry entry) {
        ItemStack liveTarget = player.getInventory().getItem(targetSlot);
        if (liveTarget == null || liveTarget.getType().isAir() || !liveTarget.isSimilar(targetSnapshot)) {
            messageManager.send(player, "gem-removal-item-moved");
            return false;
        }

        if (!consumeOneMatchingConsumable(player, consumableSnapshot)) {
            messageManager.send(player, "gem-removal-consumable-missing");
            return false;
        }

        boolean success = config.getChance() >= 100.0
                || ThreadLocalRandom.current().nextDouble(100.0) < config.getChance();
        if (!success) {
            messageManager.send(player, "gem-removal-failed");
            playSound(player, guiConfig.getFailSound());
            return false;
        }

        List<String> slotted = ItemBuilder.deserializeSockets(pdcManager.getSocketsData(liveTarget));
        if (entry.socketIndex() < 0 || entry.socketIndex() >= slotted.size()
                || !slotted.get(entry.socketIndex()).equals(entry.rawEntry())) {
            messageManager.send(player, "gem-removal-item-moved");
            return false;
        }

        slotted.set(entry.socketIndex(), "");
        pdcManager.updateSockets(liveTarget, String.join(";;", slotted));

        ItemType targetType = pdcManager.getType(liveTarget);
        String targetId = pdcManager.getId(liveTarget);
        ItemDefinition targetDef = registry.get(targetType, targetId);
        ItemMeta meta = liveTarget.getItemMeta();
        if (meta != null && targetDef != null) {
            long expire = pdcManager.getExpireTime(meta);
            boolean isBonusActive = "active".equalsIgnoreCase(pdcManager.getSetState(meta));
            Map<Enchantment, Integer> activeEnchants = loreEngine.getEffectiveEnchantments(meta, targetDef);
            List<String> newLore = loreEngine.buildLore(targetDef, slotted, expire, activeEnchants, isBonusActive, player);
            List<Component> formattedLore = TextUtility.formatLore(newLore);
            String existingManaged = pdcManager.getManagedLoreData(meta);
            if (existingManaged != null && meta.hasLore()) {
                meta.lore(loreEngine.mergeCustomLore(meta.lore(), formattedLore, targetDef, activeEnchants, existingManaged, false));
            } else {
                meta.lore(formattedLore);
            }
            pdcManager.setManagedLoreData(meta, DynamicLoreEngine.serializeManagedLoreLines(formattedLore));
            liveTarget.setItemMeta(meta);
            player.getInventory().setItem(targetSlot, liveTarget);
        } else {
            player.getInventory().setItem(targetSlot, liveTarget);
        }

        String gemDisplayName = entry.gemDef() != null && entry.gemDef().getName() != null
                ? entry.gemDef().getName()
                : entry.rawEntry();

        if (config.isReturnGem() && entry.gemDef() != null) {
            ItemStack gemStack = itemBuilder.build(entry.gemDef(), 1);
            Map<Integer, ItemStack> leftover = player.getInventory().addItem(gemStack);
            for (ItemStack drop : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }

        if (statManager != null) {
            statManager.recalculate(player);
        }
        playSound(player, guiConfig.getSuccessSound());
        messageManager.send(player, "gem-removal-success", Map.of("%gem%", gemDisplayName));
        return true;
    }

    private ItemStack buildConfiguredItem(Material mat, int cmd, String name, List<String> lore) {
        ItemStack item = new ItemStack(mat != null ? mat : Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (name != null) meta.displayName(TextUtility.formatGui(name));
            if (lore != null && !lore.isEmpty()) meta.lore(TextUtility.formatGuiLore(lore));
            if (cmd > 0) meta.setCustomModelData(cmd);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
        }
        return item;
    }

    private String replaceCommonPlaceholders(String text,
                                             Player player,
                                             String itemId,
                                             String itemName,
                                             GemRemovalConfig config) {
        if (text == null) return "";
        String out = text
                .replace("%item%", itemId != null ? itemId : "")
                .replace("%item_name%", itemName != null ? itemName : "")
                .replace("%chance%", StatsInventoryManager.formatNumber(config.getChance()));
        if (player != null && plugin != null && plugin.getIntegrationManager() != null
                && plugin.getIntegrationManager().hasPlaceholderAPI()) {
            out = PlaceholderAPI.setPlaceholders(player, out);
        }
        return out;
    }

    private List<String> replaceListPlaceholders(List<String> lines,
                                                 Player player,
                                                 String itemId,
                                                 String itemName,
                                                 GemRemovalConfig config) {
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            out.add(replaceCommonPlaceholders(line, player, itemId, itemName, config));
        }
        return out;
    }

    private String replaceGemPlaceholders(String text,
                                          Player player,
                                          String itemId,
                                          String itemName,
                                          String gemName,
                                          String gemId,
                                          String socketIdx,
                                          String chance) {
        if (text == null) return "";
        String out = text
                .replace("%gem%", gemName != null ? gemName : "")
                .replace("%gem_id%", gemId != null ? gemId : "")
                .replace("%socket_index%", socketIdx)
                .replace("%chance%", chance)
                .replace("%item%", itemId != null ? itemId : "")
                .replace("%item_name%", itemName != null ? itemName : "");
        if (player != null && plugin != null && plugin.getIntegrationManager() != null
                && plugin.getIntegrationManager().hasPlaceholderAPI()) {
            out = PlaceholderAPI.setPlaceholders(player, out);
        }
        return out;
    }

    private void playSound(Player player, GemRemovalGuiConfig.SoundConfig soundCfg) {
        if (player == null || soundCfg == null || soundCfg.getSoundName() == null || soundCfg.getSoundName().isBlank()) {
            return;
        }
        String raw = soundCfg.getSoundName().trim();
        try {
            org.bukkit.Sound s = org.bukkit.Sound.valueOf(raw.toUpperCase(Locale.ROOT));
            player.playSound(player.getLocation(), s, soundCfg.getVolume(), soundCfg.getPitch());
        } catch (Throwable ignored) {
            try {
                player.playSound(player.getLocation(), raw.toLowerCase(Locale.ROOT), soundCfg.getVolume(), soundCfg.getPitch());
            } catch (Throwable ignoredAgain) {}
        }
    }

    private boolean consumeOneMatchingConsumable(Player player, ItemStack snapshot) {
        ItemStack cursor = player.getItemOnCursor();
        if (cursor != null && !cursor.getType().isAir() && cursor.isSimilar(snapshot)) {
            if (cursor.getAmount() <= 1) {
                player.setItemOnCursor(null);
            } else {
                cursor.setAmount(cursor.getAmount() - 1);
            }
            return true;
        }
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item != null && !item.getType().isAir() && item.isSimilar(snapshot)) {
                if (item.getAmount() <= 1) {
                    contents[i] = null;
                } else {
                    item.setAmount(item.getAmount() - 1);
                }
                player.getInventory().setContents(contents);
                return true;
            }
        }
        return false;
    }

    public void closeAll() {
        for (UUID uid : new ArrayList<>(openGuis.keySet())) {
            Player p = Bukkit.getPlayer(uid);
            if (p != null && p.isOnline()) {
                p.closeInventory();
            }
        }
        openGuis.clear();
    }
}
