package com.github.orenaidaucac.royItems.pet;

import com.github.orenaidaucac.royItems.core.message.MessageManager;
import com.github.orenaidaucac.royItems.core.text.TextUtility;
import com.github.orenaidaucac.royItems.item.ItemDefinition;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.pet.PetCosmeticConfig.AnimationDefinition;
import dev.triumphteam.gui.guis.Gui;
import dev.triumphteam.gui.guis.GuiItem;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

/**
 * TriumphGUI customization menu for Cosmetic PETs (scale, animations, visibility toggles,
 * shoulder side, performance mode, visible PET priority, and skins).
 */
public class PetCustomizationGui {

    private final CosmeticPetManager manager;
    private final Player player;

    public PetCustomizationGui(CosmeticPetManager manager, Player player) {
        this.manager = manager;
        this.player = player;
    }

    public void open() {
        MessageManager msg = manager.getPlugin().getMessageManager();
        PetCosmeticConfig cfg = manager.getConfig();
        PlayerPetSettings settings = manager.getSettings(player.getUniqueId());

        Gui gui = Gui.gui()
                .title(TextUtility.formatGui(msg.getRawMessage("pet-gui-title", "&8✦ &6Cosmetic PET Settings")))
                .rows(5)
                .disableAllInteractions()
                .create();

        // Border glass
        ItemStack border = buildSimpleItem(Material.BLACK_STAINED_GLASS_PANE, " ", Collections.emptyList());
        GuiItem borderItem = new GuiItem(border, e -> e.setCancelled(true));
        for (int i = 0; i < 45; i++) {
            if (i < 9 || i >= 36 || i % 9 == 0 || i % 9 == 8) {
                gui.setItem(i, borderItem);
            }
        }

        // Row 2: Scale controls (-step, current/reset, +step)
        gui.setItem(10, new GuiItem(buildSimpleItem(
                Material.RED_CONCRETE,
                msg.getRawMessage("pet-gui-scale-decrease", "&c- Shrink PET"),
                List.of("&7Current: &e" + settings.getScale() + "x", "&7Step: &f-" + cfg.getScaleStep())),
                e -> {
                    e.setCancelled(true);
                    settings.setScale(settings.getScale() - cfg.getScaleStep(), cfg);
                    manager.saveSettingsAsync(settings);
                    player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 0.9f);
                    open();
                }));

        gui.setItem(11, new GuiItem(buildSimpleItem(
                Material.SLIME_BALL,
                msg.getRawMessage("pet-gui-scale-current", "&aPET Scale: &e%scale%x").replace("%scale%", String.valueOf(settings.getScale())),
                List.of("&7Range: &f" + cfg.getScaleMin() + "x - " + cfg.getScaleMax() + "x", "&eClick to reset to default (" + cfg.getScaleDefault() + "x)")),
                e -> {
                    e.setCancelled(true);
                    settings.setScale(cfg.getScaleDefault(), cfg);
                    manager.saveSettingsAsync(settings);
                    player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.1f);
                    open();
                }));

        gui.setItem(12, new GuiItem(buildSimpleItem(
                Material.LIME_CONCRETE,
                msg.getRawMessage("pet-gui-scale-increase", "&a+ Enlarge PET"),
                List.of("&7Current: &e" + settings.getScale() + "x", "&7Step: &f+" + cfg.getScaleStep())),
                e -> {
                    e.setCancelled(true);
                    settings.setScale(settings.getScale() + cfg.getScaleStep(), cfg);
                    manager.saveSettingsAsync(settings);
                    player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
                    open();
                }));

        // Visibility & preference toggles
        gui.setItem(14, new GuiItem(buildSimpleItem(
                settings.isShowOwnPets() ? Material.ENDER_EYE : Material.ENDER_PEARL,
                msg.getRawMessage("pet-gui-toggle-own", "&bShow Own PETs: " + (settings.isShowOwnPets() ? "&aON" : "&cOFF")),
                List.of("&7Toggle visibility of your own cosmetic PETs.")),
                e -> {
                    e.setCancelled(true);
                    settings.setShowOwnPets(!settings.isShowOwnPets());
                    manager.saveSettingsAsync(settings);
                    open();
                }));

        gui.setItem(15, new GuiItem(buildSimpleItem(
                settings.isShowOthersPets() ? Material.PLAYER_HEAD : Material.SKELETON_SKULL,
                msg.getRawMessage("pet-gui-toggle-others", "&bShow Others' PETs: " + (settings.isShowOthersPets() ? "&aON" : "&cOFF")),
                List.of("&7Hide other players' PETs to boost FPS.")),
                e -> {
                    e.setCancelled(true);
                    settings.setShowOthersPets(!settings.isShowOthersPets());
                    manager.saveSettingsAsync(settings);
                    open();
                }));

        gui.setItem(16, new GuiItem(buildSimpleItem(
                settings.isShowPetNames() ? Material.NAME_TAG : Material.PAPER,
                msg.getRawMessage("pet-gui-toggle-names", "&bPET Name Tags: " + (settings.isShowPetNames() ? "&aON" : "&cOFF")),
                List.of("&7Show or hide floating PET names.")),
                e -> {
                    e.setCancelled(true);
                    settings.setShowPetNames(!settings.isShowPetNames());
                    manager.saveSettingsAsync(settings);
                    open();
                }));

        // Row 3: Animations (up to 7 shown cleanly on row 3, and click to cycle or select!)
        int[] animSlots = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30};
        int idx = 0;
        for (AnimationDefinition anim : cfg.getAnimations().values()) {
            if (idx >= animSlots.length) break;
            boolean selected = anim.getId().equalsIgnoreCase(settings.getAnimation());
            boolean allowed = !cfg.isRequireAnimationPermission()
                    || anim.getPermission() == null
                    || player.hasPermission(anim.getPermission())
                    || player.hasPermission("royitems.pet.admin");
            Material iconMat = selected ? Material.NETHER_STAR : (allowed ? Material.FEATHER : Material.BARRIER);
            List<String> lore = new ArrayList<>();
            lore.add("&7" + anim.getDescription());
            lore.add("");
            if (selected) lore.add("&a✔ Currently Selected");
            else if (allowed) lore.add("&e▸ Click to select");
            else lore.add("&c🔒 Requires permission: &f" + anim.getPermission());

            gui.setItem(animSlots[idx], new GuiItem(buildSimpleItem(
                    iconMat, (selected ? "&a&l" : "&f") + anim.getDisplayName(), lore),
                    e -> {
                        e.setCancelled(true);
                        if (!allowed) {
                            msg.send(player, "no-permission");
                            return;
                        }
                        settings.setAnimation(anim.getId());
                        manager.saveSettingsAsync(settings);
                        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
                        open();
                    }));
            idx++;
        }

        // Extra switches on row 4
        gui.setItem(32, new GuiItem(buildSimpleItem(
                Material.COMPASS,
                msg.getRawMessage("pet-gui-shoulder-side", "&eShoulder Side: &f" + settings.getShoulderSide().name()),
                List.of("&7Switch left/right shoulder side.")),
                e -> {
                    e.setCancelled(true);
                    settings.setShoulderSide(settings.getShoulderSide() == PlayerPetSettings.ShoulderSide.RIGHT
                            ? PlayerPetSettings.ShoulderSide.LEFT
                            : PlayerPetSettings.ShoulderSide.RIGHT);
                    manager.saveSettingsAsync(settings);
                    open();
                }));

        gui.setItem(33, new GuiItem(buildSimpleItem(
                settings.isHideInCombat() ? Material.SHIELD : Material.IRON_SWORD,
                msg.getRawMessage("pet-gui-hide-combat", "&eHide in Combat: " + (settings.isHideInCombat() ? "&aON" : "&cOFF")),
                List.of("&7Automatically hide PETs while fighting.")),
                e -> {
                    e.setCancelled(true);
                    settings.setHideInCombat(!settings.isHideInCombat());
                    manager.saveSettingsAsync(settings);
                    open();
                }));

        gui.setItem(34, new GuiItem(buildSimpleItem(
                settings.isPerformanceMode() ? Material.REDSTONE_TORCH : Material.GLOWSTONE_DUST,
                msg.getRawMessage("pet-gui-perf-mode", "&eFPS Performance Mode: " + (settings.isPerformanceMode() ? "&aON" : "&cOFF")),
                List.of("&7Reduces update frequency & disables particles.")),
                e -> {
                    e.setCancelled(true);
                    settings.setPerformanceMode(!settings.isPerformanceMode());
                    manager.saveSettingsAsync(settings);
                    open();
                }));

        // Showcase & Close on bottom row
        gui.setItem(39, new GuiItem(buildSimpleItem(
                Material.FIREWORK_ROCKET,
                msg.getRawMessage("pet-gui-showcase", "&d✦ Showcase PET"),
                List.of("&7Perform a special showcase pose!")),
                e -> {
                    e.setCancelled(true);
                    player.closeInventory();
                    manager.triggerShowcase(player);
                }));

        gui.setItem(40, new GuiItem(buildSimpleItem(
                Material.BARRIER,
                msg.getRawMessage("pet-gui-close", "&cClose"),
                Collections.emptyList()),
                e -> {
                    e.setCancelled(true);
                    player.closeInventory();
                }));

        // Cycle PET Skin shortcut at slot 41 if multiple PET definitions exist
        List<ItemDefinition> allPets = manager.getRegistry().getByType(ItemType.PET);
        if (allPets.size() > 1) {
            gui.setItem(41, new GuiItem(buildSimpleItem(
                    Material.PAINTING,
                    msg.getRawMessage("pet-gui-skin-cycle", "&6✦ Cycle PET Skin"),
                    List.of("&7Apply a cosmetic skin from registered PETs", "&7without changing your PET stats.")),
                    e -> {
                        e.setCancelled(true);
                        List<ItemStack> active = manager.collectVisiblePetItems(player, settings);
                        if (!active.isEmpty()) {
                            String primaryId = manager.getPdcManager().getId(active.get(0)).toLowerCase(Locale.ROOT);
                            String curSkin = settings.getPetSkins().getOrDefault(primaryId, "");
                            int curIdx = -1;
                            for (int i = 0; i < allPets.size(); i++) {
                                if (allPets.get(i).getId().equalsIgnoreCase(curSkin)) {
                                    curIdx = i;
                                    break;
                                }
                            }
                            String nextSkin = allPets.get((curIdx + 1) % allPets.size()).getId();
                            settings.getPetSkins().put(primaryId, nextSkin);
                            manager.saveSettingsAsync(settings);
                            msg.send(player, "pet-skin-set", Map.of("%skin%", nextSkin));
                        }
                        open();
                    }));
        }

        gui.open(player);
    }

    private ItemStack buildSimpleItem(Material mat, String name, List<String> lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (name != null) meta.displayName(TextUtility.formatGui(name));
            if (lore != null && !lore.isEmpty()) {
                List<Component> comps = new ArrayList<>();
                for (String line : lore) {
                    comps.add(TextUtility.formatGui(line));
                }
                meta.lore(comps);
            }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
        }
        return item;
    }
}
