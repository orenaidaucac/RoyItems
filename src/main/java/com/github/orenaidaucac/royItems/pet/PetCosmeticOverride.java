package com.github.orenaidaucac.royItems.pet;

import org.bukkit.configuration.ConfigurationSection;

/**
 * Optional per-PET cosmetic appearance overrides defined under {@code cosmetic:} in {@code item/PET.yml}.
 */
public class PetCosmeticOverride {

    private String material;
    private int customModelData = 0;
    private String itemModel = "";
    private String skullTexture = "";
    private double baseScale = 1.0;
    private String animation = "";
    private Boolean glow = null;
    private String title = "";
    private String particle = "";

    public static PetCosmeticOverride fromConfig(ConfigurationSection sec) {
        if (sec == null) return null;
        PetCosmeticOverride ov = new PetCosmeticOverride();
        ov.material = sec.getString("material", "");
        ov.customModelData = sec.getInt("custom-model-data", 0);
        ov.itemModel = sec.getString("item-model", "");
        ov.skullTexture = sec.getString("skull-texture", "");
        ov.baseScale = Math.max(0.1, Math.min(5.0, sec.getDouble("base-scale", 1.0)));
        ov.animation = sec.getString("animation", "");
        if (sec.contains("glow")) {
            ov.glow = sec.getBoolean("glow");
        }
        ov.title = sec.getString("title", "");
        ov.particle = sec.getString("particle", "");
        return ov;
    }

    public String getMaterial() { return material; }
    public int getCustomModelData() { return customModelData; }
    public String getItemModel() { return itemModel; }
    public String getSkullTexture() { return skullTexture; }
    public double getBaseScale() { return baseScale; }
    public String getAnimation() { return animation; }
    public Boolean getGlow() { return glow; }
    public String getTitle() { return title; }
    public String getParticle() { return particle; }
}
