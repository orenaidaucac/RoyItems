package com.github.orenaidaucac.royItems.socket;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Configuration model for Gem Stone removal on CONSUMABLE items.
 * Configured per item definition under {@code remove-gems:}:
 * <pre>
 * remove-gems:
 *   enabled: true
 *   chance: 100
 *   return-gem: true
 *   protect-default-gems: true
 *   item-whitelist: []
 *   gem-whitelist: []
 * </pre>
 */
public class GemRemovalConfig {

    private boolean enabled = false;
    private double chance = 100.0;
    private boolean returnGem = true;
    private Boolean protectDefaultGems = null;
    private List<String> itemWhitelist = new ArrayList<>();
    private List<String> gemWhitelist = new ArrayList<>();

    public GemRemovalConfig() {}

    public static GemRemovalConfig fromConfig(ConfigurationSection sec) {
        if (sec == null) return null;
        GemRemovalConfig cfg = new GemRemovalConfig();
        cfg.enabled = sec.getBoolean("enabled", false);
        cfg.chance = Math.max(0.0, Math.min(100.0, sec.getDouble("chance", 100.0)));
        cfg.returnGem = sec.getBoolean("return-gem", true);
        if (sec.contains("protect-default-gems")) {
            cfg.protectDefaultGems = sec.getBoolean("protect-default-gems");
        }
        cfg.setItemWhitelist(sec.getStringList("item-whitelist"));
        cfg.setGemWhitelist(sec.getStringList("gem-whitelist"));
        return cfg;
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public double getChance() { return chance; }
    public void setChance(double chance) { this.chance = Math.max(0.0, Math.min(100.0, chance)); }

    public boolean isReturnGem() { return returnGem; }
    public void setReturnGem(boolean returnGem) { this.returnGem = returnGem; }

    public Boolean getProtectDefaultGems() { return protectDefaultGems; }
    public void setProtectDefaultGems(Boolean protectDefaultGems) { this.protectDefaultGems = protectDefaultGems; }

    public List<String> getItemWhitelist() {
        return Collections.unmodifiableList(itemWhitelist);
    }

    public void setItemWhitelist(List<String> list) {
        this.itemWhitelist = new ArrayList<>();
        if (list == null) return;
        for (String entry : list) {
            if (entry != null && !entry.isBlank()) {
                this.itemWhitelist.add(entry.trim().toUpperCase(Locale.ROOT));
            }
        }
    }

    public List<String> getGemWhitelist() {
        return Collections.unmodifiableList(gemWhitelist);
    }

    public void setGemWhitelist(List<String> list) {
        this.gemWhitelist = new ArrayList<>();
        if (list == null) return;
        for (String entry : list) {
            if (entry != null && !entry.isBlank()) {
                this.gemWhitelist.add(entry.trim().toLowerCase(Locale.ROOT));
            }
        }
    }

    public boolean isItemAllowed(String materialName, String royItemType, String royItemId) {
        if (itemWhitelist.isEmpty()) return true;
        if (royItemType != null && royItemId != null) {
            String fullKey = (royItemType + ":" + royItemId).toUpperCase(Locale.ROOT);
            String prefixed = "ROYITEM:" + fullKey;
            if (itemWhitelist.contains(fullKey) || itemWhitelist.contains(prefixed)) return true;
        }
        return materialName != null && itemWhitelist.contains(materialName.toUpperCase(Locale.ROOT));
    }

    public boolean isGemAllowed(String gemId, String gemTypeId) {
        if (gemWhitelist.isEmpty()) return true;
        if (gemId != null && gemWhitelist.contains(gemId.toLowerCase(Locale.ROOT))) return true;
        return gemTypeId != null && gemWhitelist.contains(gemTypeId.toLowerCase(Locale.ROOT));
    }
}
