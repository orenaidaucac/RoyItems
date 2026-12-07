package com.github.orenaidaucac.royItems.statsinv;

import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.stat.StatModifier;
import com.github.orenaidaucac.royItems.stat.StatType;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;

import java.util.*;

/**
 * Configuration model for a single {@code stats-inventories/<id>.yml} virtual accessory bag.
 */
public class StatsInventoryDefinition {

    public enum UnlockType {
        NONE,
        PERMISSION,
        VAULT,
        PLAYERPOINTS,
        EXCELLENTECONOMY,
        EXP,
        ITEM
    }

    public static class SlotUnlockConfig {
        private UnlockType type = UnlockType.NONE;
        private String permission = "";
        private double cost = 0.0;
        private String currencyId = "";
        private String itemType = "";
        private String itemId = "";
        private int itemAmount = 1;
        private GuiIconConfig lockedIcon;

        public UnlockType getType() { return type; }
        public void setType(UnlockType type) { this.type = type; }
        public String getPermission() { return permission; }
        public void setPermission(String permission) { this.permission = permission; }
        public double getCost() { return cost; }
        public void setCost(double cost) { this.cost = cost; }
        public String getCurrencyId() { return currencyId; }
        public void setCurrencyId(String currencyId) { this.currencyId = currencyId; }
        public String getItemType() { return itemType; }
        public void setItemType(String itemType) { this.itemType = itemType; }
        public String getItemId() { return itemId; }
        public void setItemId(String itemId) { this.itemId = itemId; }
        public int getItemAmount() { return itemAmount; }
        public void setItemAmount(int itemAmount) { this.itemAmount = itemAmount; }
        public GuiIconConfig getLockedIcon() { return lockedIcon; }
        public void setLockedIcon(GuiIconConfig lockedIcon) { this.lockedIcon = lockedIcon; }
    }

    public static class SlotConfig {
        private int slot;
        private Set<ItemType> allowedTypes = EnumSet.of(ItemType.TALISMAN, ItemType.PET);
        private Set<String> allowedIds = new LinkedHashSet<>();
        private int maxAmount = 1;
        private SlotUnlockConfig unlock = new SlotUnlockConfig();

        public int getSlot() { return slot; }
        public void setSlot(int slot) { this.slot = slot; }
        public Set<ItemType> getAllowedTypes() { return allowedTypes; }
        public void setAllowedTypes(Set<ItemType> allowedTypes) { this.allowedTypes = allowedTypes; }
        public Set<String> getAllowedIds() { return allowedIds; }
        public void setAllowedIds(Set<String> allowedIds) { this.allowedIds = allowedIds; }
        public int getMaxAmount() { return maxAmount; }
        public void setMaxAmount(int maxAmount) { this.maxAmount = maxAmount; }
        public SlotUnlockConfig getUnlock() { return unlock; }
        public void setUnlock(SlotUnlockConfig unlock) { this.unlock = unlock; }
    }

    public static class GuiIconConfig {
        private Material material = Material.GRAY_STAINED_GLASS_PANE;
        private String name = " ";
        private List<String> lore = new ArrayList<>();
        private boolean glow = false;
        private int customModelData = 0;
        private String itemModel = "";
        private boolean playerHead = false;

        public Material getMaterial() { return material; }
        public void setMaterial(Material material) { this.material = material; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public List<String> getLore() { return lore; }
        public void setLore(List<String> lore) { this.lore = lore; }
        public boolean isGlow() { return glow; }
        public void setGlow(boolean glow) { this.glow = glow; }
        public int getCustomModelData() { return customModelData; }
        public void setCustomModelData(int customModelData) { this.customModelData = customModelData; }
        public String getItemModel() { return itemModel; }
        public void setItemModel(String itemModel) { this.itemModel = itemModel; }
        public boolean isPlayerHead() { return playerHead; }
        public void setPlayerHead(boolean playerHead) { this.playerHead = playerHead; }
    }

    public static class ResonanceBonus {
        private String id;
        private String displayName;
        private Set<String> requiredIds = new LinkedHashSet<>();
        private int requiredCount = 2;
        private Map<StatType, StatModifier> stats = new LinkedHashMap<>();

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }
        public Set<String> getRequiredIds() { return requiredIds; }
        public void setRequiredIds(Set<String> requiredIds) { this.requiredIds = requiredIds; }
        public int getRequiredCount() { return requiredCount; }
        public void setRequiredCount(int requiredCount) { this.requiredCount = requiredCount; }
        public Map<StatType, StatModifier> getStats() { return stats; }
        public void setStats(Map<StatType, StatModifier> stats) { this.stats = stats; }
    }

    public static class SoundEffect {
        private Sound sound;
        private float volume = 1.0f;
        private float pitch = 1.0f;

        public Sound getSound() { return sound; }
        public void setSound(Sound sound) { this.sound = sound; }
        public float getVolume() { return volume; }
        public void setVolume(float volume) { this.volume = volume; }
        public float getPitch() { return pitch; }
        public void setPitch(float pitch) { this.pitch = pitch; }
    }

    private String id;
    private String relativePath;
    private String title = "&8Accessory Bag (#used#/#max#)";
    private int rows = 5;
    private String permission = "royitems.statsinv.use";
    private List<String> aliases = new ArrayList<>();

    private int maxTotalItems = -1;
    private Map<ItemType, Integer> maxPerType = new EnumMap<>(ItemType.class);
    private boolean allowDuplicateId = false;
    private int defaultMaxAmountPerSlot = 1;

    private Boolean dropOnDeathOverride = null;
    private Integer combatCooldownOverride = null;
    private Long swapCooldownOverride = null;
    private Set<String> disabledWorlds = new LinkedHashSet<>();

    private final Map<Integer, SlotConfig> itemSlots = new LinkedHashMap<>();
    private final Map<Integer, GuiIconConfig> decorativeIcons = new LinkedHashMap<>();
    private final Map<Integer, GuiIconConfig> infoSlots = new LinkedHashMap<>();
    private final Map<Integer, GuiIconConfig> statsSummarySlots = new LinkedHashMap<>();
    private final Map<Integer, GuiIconConfig> setBonusSlots = new LinkedHashMap<>();

    private final Map<StatType, Double> statCaps = new EnumMap<>(StatType.class);
    private final List<ResonanceBonus> resonanceBonuses = new ArrayList<>();

    private SoundEffect placeSound;
    private SoundEffect takeSound;
    private SoundEffect rejectSound;
    private SoundEffect unlockSound;
    private Particle placeParticle;
    private Particle rejectParticle;

    public int getSize() { return Math.max(1, Math.min(6, rows)) * 9; }
    public int getEffectiveMaxTotal() { return maxTotalItems > 0 ? Math.min(maxTotalItems, itemSlots.size()) : itemSlots.size(); }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getRelativePath() { return relativePath; }
    public void setRelativePath(String relativePath) { this.relativePath = relativePath; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public int getRows() { return rows; }
    public void setRows(int rows) { this.rows = rows; }
    public String getPermission() { return permission; }
    public void setPermission(String permission) { this.permission = permission; }
    public List<String> getAliases() { return aliases; }
    public void setAliases(List<String> aliases) { this.aliases = aliases; }
    public int getMaxTotalItems() { return maxTotalItems; }
    public void setMaxTotalItems(int maxTotalItems) { this.maxTotalItems = maxTotalItems; }
    public Map<ItemType, Integer> getMaxPerType() { return maxPerType; }
    public void setMaxPerType(Map<ItemType, Integer> maxPerType) { this.maxPerType = maxPerType; }
    public boolean isAllowDuplicateId() { return allowDuplicateId; }
    public void setAllowDuplicateId(boolean allowDuplicateId) { this.allowDuplicateId = allowDuplicateId; }
    public int getDefaultMaxAmountPerSlot() { return defaultMaxAmountPerSlot; }
    public void setDefaultMaxAmountPerSlot(int defaultMaxAmountPerSlot) { this.defaultMaxAmountPerSlot = defaultMaxAmountPerSlot; }
    public Boolean getDropOnDeathOverride() { return dropOnDeathOverride; }
    public void setDropOnDeathOverride(Boolean dropOnDeathOverride) { this.dropOnDeathOverride = dropOnDeathOverride; }
    public Integer getCombatCooldownOverride() { return combatCooldownOverride; }
    public void setCombatCooldownOverride(Integer combatCooldownOverride) { this.combatCooldownOverride = combatCooldownOverride; }
    public Long getSwapCooldownOverride() { return swapCooldownOverride; }
    public void setSwapCooldownOverride(Long swapCooldownOverride) { this.swapCooldownOverride = swapCooldownOverride; }
    public Set<String> getDisabledWorlds() { return disabledWorlds; }
    public void setDisabledWorlds(Set<String> disabledWorlds) { this.disabledWorlds = disabledWorlds; }
    public Map<Integer, SlotConfig> getItemSlots() { return itemSlots; }
    public Map<Integer, GuiIconConfig> getDecorativeIcons() { return decorativeIcons; }
    public Map<Integer, GuiIconConfig> getInfoSlots() { return infoSlots; }
    public Map<Integer, GuiIconConfig> getStatsSummarySlots() { return statsSummarySlots; }
    public Map<Integer, GuiIconConfig> getSetBonusSlots() { return setBonusSlots; }
    public Map<StatType, Double> getStatCaps() { return statCaps; }
    public List<ResonanceBonus> getResonanceBonuses() { return resonanceBonuses; }
    public SoundEffect getPlaceSound() { return placeSound; }
    public void setPlaceSound(SoundEffect placeSound) { this.placeSound = placeSound; }
    public SoundEffect getTakeSound() { return takeSound; }
    public void setTakeSound(SoundEffect takeSound) { this.takeSound = takeSound; }
    public SoundEffect getRejectSound() { return rejectSound; }
    public void setRejectSound(SoundEffect rejectSound) { this.rejectSound = rejectSound; }
    public SoundEffect getUnlockSound() { return unlockSound; }
    public void setUnlockSound(SoundEffect unlockSound) { this.unlockSound = unlockSound; }
    public Particle getPlaceParticle() { return placeParticle; }
    public void setPlaceParticle(Particle placeParticle) { this.placeParticle = placeParticle; }
    public Particle getRejectParticle() { return rejectParticle; }
    public void setRejectParticle(Particle rejectParticle) { this.rejectParticle = rejectParticle; }
}
