package com.github.orenaidaucac.royItems.pet;

import java.util.*;

/**
 * Per-player cosmetic PET preferences (scale, animation, visibility, priority, skins).
 */
public class PlayerPetSettings {

    public enum ShoulderSide {
        RIGHT, LEFT
    }

    private final UUID playerUuid;
    private double scale;
    private String animation;
    private boolean showOwnPets = true;
    private boolean showOthersPets = true;
    private boolean showPetNames = true;
    private ShoulderSide shoulderSide = ShoulderSide.RIGHT;
    private boolean hideInCombat = false;
    private boolean performanceMode = false;
    private final List<String> selectedPetIds = new ArrayList<>();
    private final Map<String, String> petSkins = new LinkedHashMap<>();

    public PlayerPetSettings(UUID playerUuid, PetCosmeticConfig cfg) {
        this.playerUuid = playerUuid;
        this.scale = cfg != null ? cfg.getScaleDefault() : 1.0;
        this.animation = cfg != null ? cfg.getDefaultAnimation() : "SHOULDER_FLOAT";
        if (cfg != null) {
            this.showPetNames = cfg.isNameTagEnabledByDefault();
            this.hideInCombat = cfg.isHideInCombatByDefault();
        }
    }

    public UUID getPlayerUuid() { return playerUuid; }
    public double getScale() { return scale; }
    public void setScale(double scale, PetCosmeticConfig cfg) {
        this.scale = cfg != null ? cfg.clampScale(scale) : scale;
    }
    public String getAnimation() { return animation; }
    public void setAnimation(String animation) { this.animation = animation != null ? animation.toUpperCase(Locale.ROOT) : "SHOULDER_FLOAT"; }
    public boolean isShowOwnPets() { return showOwnPets; }
    public void setShowOwnPets(boolean showOwnPets) { this.showOwnPets = showOwnPets; }
    public boolean isShowOthersPets() { return showOthersPets; }
    public void setShowOthersPets(boolean showOthersPets) { this.showOthersPets = showOthersPets; }
    public boolean isShowPetNames() { return showPetNames; }
    public void setShowPetNames(boolean showPetNames) { this.showPetNames = showPetNames; }
    public ShoulderSide getShoulderSide() { return shoulderSide; }
    public void setShoulderSide(ShoulderSide shoulderSide) { this.shoulderSide = shoulderSide != null ? shoulderSide : ShoulderSide.RIGHT; }
    public boolean isHideInCombat() { return hideInCombat; }
    public void setHideInCombat(boolean hideInCombat) { this.hideInCombat = hideInCombat; }
    public boolean isPerformanceMode() { return performanceMode; }
    public void setPerformanceMode(boolean performanceMode) { this.performanceMode = performanceMode; }
    public List<String> getSelectedPetIds() { return selectedPetIds; }
    public Map<String, String> getPetSkins() { return petSkins; }

    public void clampToConfig(PetCosmeticConfig cfg) {
        if (cfg == null) return;
        this.scale = cfg.clampScale(this.scale);
        if (this.animation == null || !cfg.getAnimations().containsKey(this.animation)) {
            this.animation = cfg.getDefaultAnimation();
        }
    }
}
