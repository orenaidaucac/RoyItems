package com.github.orenaidaucac.royItems.socket;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;

/**
 * Configuration holder for {@code gui/remove-gems-gui.yml}.
 * Allows server admins to fully customize layout, icons, lore, navigation, and sounds.
 */
public class GemRemovalGuiConfig {

    public static class NavigationItem {
        private final int slot;
        private final Material material;
        private final String name;
        private final List<String> lore;
        private final int customModelData;

        public NavigationItem(int slot, Material material, String name, List<String> lore, int customModelData) {
            this.slot = slot;
            this.material = material != null ? material : Material.ARROW;
            this.name = name != null ? name : "";
            this.lore = lore != null ? new ArrayList<>(lore) : new ArrayList<>();
            this.customModelData = customModelData;
        }

        public int getSlot() { return slot; }
        public Material getMaterial() { return material; }
        public String getName() { return name; }
        public List<String> getLore() { return lore; }
        public int getCustomModelData() { return customModelData; }
    }

    public static class DecorationItem {
        private final Material material;
        private final String name;
        private final List<String> lore;
        private final List<Integer> slots;
        private final int customModelData;

        public DecorationItem(Material material, String name, List<String> lore, List<Integer> slots, int customModelData) {
            this.material = material != null ? material : Material.GRAY_STAINED_GLASS_PANE;
            this.name = name != null ? name : " ";
            this.lore = lore != null ? new ArrayList<>(lore) : new ArrayList<>();
            this.slots = slots != null ? new ArrayList<>(slots) : new ArrayList<>();
            this.customModelData = customModelData;
        }

        public Material getMaterial() { return material; }
        public String getName() { return name; }
        public List<String> getLore() { return lore; }
        public List<Integer> getSlots() { return slots; }
        public int getCustomModelData() { return customModelData; }
    }

    public static class SoundConfig {
        private final String soundName;
        private final float volume;
        private final float pitch;

        public SoundConfig(String soundName, float volume, float pitch) {
            this.soundName = soundName;
            this.volume = volume;
            this.pitch = pitch;
        }

        public String getSoundName() { return soundName; }
        public float getVolume() { return volume; }
        public float getPitch() { return pitch; }
    }

    private String title = "<gradient:#FFD166:#06D6A0>&lGem Stone Removal</gradient>";
    private int rows = 5;
    private int targetSlot = 4;
    private boolean targetKeepOriginalMeta = true;
    private String targetPreviewName = "<gold>Target: %item_name%";
    private List<String> targetAppendLore = List.of(
            "",
            "&7Click a slotted Gem Stone below to remove it."
    );

    private List<Integer> gemSlots = new ArrayList<>(List.of(
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34
    ));

    private boolean useGemItem = true;
    private Material fallbackMaterial = Material.EMERALD;
    private int iconCustomModelData = 0;
    private String iconName = "";
    private List<String> iconLore = List.of(
            "",
            "&7Socket: &f#%socket_index%",
            "&7Success Chance: <green>%chance%%</green>",
            "&e▸ Click to remove this Gem Stone!"
    );
    private List<String> protectedLore = List.of(
            "",
            "&7Socket: &f#%socket_index%",
            "&c🔒 Protected Default Gem (Cannot be removed)"
    );

    private NavigationItem previousPage = new NavigationItem(
            38, Material.ARROW, "<yellow>&l« Previous Page</yellow>",
            List.of("&7Click to view previous gems."), 0);
    private NavigationItem nextPage = new NavigationItem(
            42, Material.ARROW, "<yellow>&lNext Page »</yellow>",
            List.of("&7Click to view more gems."), 0);
    private NavigationItem closeButton = new NavigationItem(
            40, Material.BARRIER, "<red>&lCancel Removal</red>",
            List.of("&7Click to cancel and exit.", "&7No items will be consumed."), 0);

    private List<DecorationItem> decorations = new ArrayList<>();

    private SoundConfig openSound = new SoundConfig("ITEM_ARMOR_EQUIP_DIAMOND", 0.7f, 1.2f);
    private SoundConfig successSound = new SoundConfig("BLOCK_GRINDSTONE_USE", 0.9f, 1.2f);
    private SoundConfig failSound = new SoundConfig("BLOCK_ANVIL_BREAK", 0.8f, 1.0f);
    private SoundConfig protectedSound = new SoundConfig("ENTITY_VILLAGER_NO", 0.8f, 1.0f);

    public void load(FileConfiguration config) {
        if (config == null) return;
        this.title = config.getString("title", this.title);
        this.rows = Math.max(2, Math.min(6, config.getInt("rows", 5)));
        this.targetSlot = config.getInt("target-item-slot", 4);

        ConfigurationSection tpSec = config.getConfigurationSection("target-preview");
        if (tpSec != null) {
            this.targetKeepOriginalMeta = tpSec.getBoolean("keep-original-meta", true);
            this.targetPreviewName = tpSec.getString("name", this.targetPreviewName);
            if (tpSec.isList("append-lore")) {
                this.targetAppendLore = new ArrayList<>(tpSec.getStringList("append-lore"));
            }
        }

        if (config.isList("gem-slots")) {
            List<Integer> loadedSlots = config.getIntegerList("gem-slots");
            if (!loadedSlots.isEmpty()) {
                this.gemSlots = new ArrayList<>(loadedSlots);
            }
        }

        ConfigurationSection iconSec = config.getConfigurationSection("gem-icon");
        if (iconSec != null) {
            this.useGemItem = iconSec.getBoolean("use-gem-item", true);
            Material mat = Material.matchMaterial(iconSec.getString("fallback-material", "EMERALD"));
            if (mat != null) this.fallbackMaterial = mat;
            this.iconCustomModelData = iconSec.getInt("custom-model-data", 0);
            this.iconName = iconSec.getString("name", "");
            if (iconSec.isList("lore")) {
                this.iconLore = new ArrayList<>(iconSec.getStringList("lore"));
            }
            if (iconSec.isList("protected-lore")) {
                this.protectedLore = new ArrayList<>(iconSec.getStringList("protected-lore"));
            }
        }

        ConfigurationSection navSec = config.getConfigurationSection("navigation");
        if (navSec != null) {
            this.previousPage = parseNav(navSec.getConfigurationSection("previous-page"), this.previousPage);
            this.nextPage = parseNav(navSec.getConfigurationSection("next-page"), this.nextPage);
            this.closeButton = parseNav(navSec.getConfigurationSection("close"), this.closeButton);
        }

        this.decorations.clear();
        ConfigurationSection decoSec = config.getConfigurationSection("decorations");
        if (decoSec != null) {
            for (String key : decoSec.getKeys(false)) {
                ConfigurationSection entry = decoSec.getConfigurationSection(key);
                if (entry == null) continue;
                Material mat = Material.matchMaterial(entry.getString("material", "GRAY_STAINED_GLASS_PANE"));
                String name = entry.getString("name", " ");
                List<String> lore = entry.getStringList("lore");
                List<Integer> slots = entry.getIntegerList("slots");
                int cmd = entry.getInt("custom-model-data", 0);
                this.decorations.add(new DecorationItem(mat, name, lore, slots, cmd));
            }
        }

        this.openSound = parseSound(config.getConfigurationSection("sounds.open"), this.openSound);
        this.successSound = parseSound(config.getConfigurationSection("sounds.success"), this.successSound);
        this.failSound = parseSound(config.getConfigurationSection("sounds.fail"), this.failSound);
        this.protectedSound = parseSound(config.getConfigurationSection("sounds.protected"), this.protectedSound);
    }

    private NavigationItem parseNav(ConfigurationSection sec, NavigationItem def) {
        if (sec == null) return def;
        int slot = sec.getInt("slot", def.getSlot());
        Material mat = Material.matchMaterial(sec.getString("material", def.getMaterial().name()));
        String name = sec.getString("name", def.getName());
        List<String> lore = sec.isList("lore") ? sec.getStringList("lore") : def.getLore();
        int cmd = sec.getInt("custom-model-data", def.getCustomModelData());
        return new NavigationItem(slot, mat != null ? mat : def.getMaterial(), name, lore, cmd);
    }

    private SoundConfig parseSound(ConfigurationSection sec, SoundConfig def) {
        if (sec == null) return def;
        String raw = sec.getString("sound", "");
        if (raw == null || raw.isBlank()) return null;
        float vol = (float) sec.getDouble("volume", 1.0);
        float pitch = (float) sec.getDouble("pitch", 1.0);
        return new SoundConfig(raw.trim(), vol, pitch);
    }

    public String getTitle() { return title; }
    public int getRows() { return rows; }
    public int getTargetSlot() { return targetSlot; }
    public boolean isTargetKeepOriginalMeta() { return targetKeepOriginalMeta; }
    public String getTargetPreviewName() { return targetPreviewName; }
    public List<String> getTargetAppendLore() { return targetAppendLore; }
    public List<Integer> getGemSlots() { return gemSlots; }
    public boolean isUseGemItem() { return useGemItem; }
    public Material getFallbackMaterial() { return fallbackMaterial; }
    public int getIconCustomModelData() { return iconCustomModelData; }
    public String getIconName() { return iconName; }
    public List<String> getIconLore() { return iconLore; }
    public List<String> getProtectedLore() { return protectedLore; }
    public NavigationItem getPreviousPage() { return previousPage; }
    public NavigationItem getNextPage() { return nextPage; }
    public NavigationItem getCloseButton() { return closeButton; }
    public List<DecorationItem> getDecorations() { return decorations; }
    public SoundConfig getOpenSound() { return openSound; }
    public SoundConfig getSuccessSound() { return successSound; }
    public SoundConfig getFailSound() { return failSound; }
    public SoundConfig getProtectedSound() { return protectedSound; }
}
