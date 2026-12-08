package com.github.orenaidaucac.royItems.pet;

import com.github.orenaidaucac.royItems.core.config.RecursiveYamlScanner;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Loads global {@code cosmetic-pets:} settings from {@code config.yml},
 * built-in parameters for the 10 standard animations, and custom animations
 * scanned recursively from {@code plugins/RoyItems/pet-animations/}.
 */
public class PetCosmeticConfig {

    public enum BuiltInAnimation {
        SHOULDER_FLOAT("Shoulder Float", "Floats gently beside your shoulder and tilts with your view."),
        HALO_SPIN("Halo Spin", "Orbits slowly above your head like a radiant halo."),
        ORBIT("Orbit", "Circles smoothly around you at shoulder/hip height."),
        LOYAL_TRAIL("Loyal Trail", "Follows smoothly behind you with natural lag and facing."),
        SPIRAL("Spiral", "Spirals gracefully up and down around you."),
        FIGURE_EIGHT("Figure Eight", "Glides along an infinity figure-8 path around you."),
        WING_FORMATION("Wing Formation", "Positions on both sides of your back like fluttering wings."),
        FLUTTER("Flutter", "Darts and bobs smoothly like a butterfly near your shoulder."),
        HOP_COMPANION("Hop Companion", "Hops energetically as you move and breathes softly when idle."),
        CONVOY_CHAIN("Convoy Chain", "Lines up multiple pets behind you like a trailing convoy.");

        private final String displayName;
        private final String description;

        BuiltInAnimation(String displayName, String description) {
            this.displayName = displayName;
            this.description = description;
        }

        public String getDisplayName() { return displayName; }
        public String getDescription() { return description; }
    }

    public static class AnimationDefinition {
        private final String id;
        private final BuiltInAnimation builtIn;
        private final String displayName;
        private final String description;
        private final String permission;
        private final double speed;
        private final double radius;
        private final double height;
        private final double bobAmplitude;
        private final double followDistance;
        private final double lagFactor;
        private final double hopHeight;
        private final double spacing;
        private final String particle;
        private final String sound;

        public AnimationDefinition(String id, BuiltInAnimation builtIn, String displayName, String description,
                                   String permission, double speed, double radius, double height,
                                   double bobAmplitude, double followDistance, double lagFactor,
                                   double hopHeight, double spacing, String particle, String sound) {
            this.id = id.toUpperCase(Locale.ROOT);
            this.builtIn = builtIn;
            this.displayName = displayName;
            this.description = description;
            this.permission = permission;
            this.speed = speed;
            this.radius = radius;
            this.height = height;
            this.bobAmplitude = bobAmplitude;
            this.followDistance = followDistance;
            this.lagFactor = lagFactor;
            this.hopHeight = hopHeight;
            this.spacing = spacing;
            this.particle = particle;
            this.sound = sound;
        }

        public String getId() { return id; }
        public BuiltInAnimation getBuiltIn() { return builtIn; }
        public String getDisplayName() { return displayName; }
        public String getDescription() { return description; }
        public String getPermission() { return permission; }
        public double getSpeed() { return speed; }
        public double getRadius() { return radius; }
        public double getHeight() { return height; }
        public double getBobAmplitude() { return bobAmplitude; }
        public double getFollowDistance() { return followDistance; }
        public double getLagFactor() { return lagFactor; }
        public double getHopHeight() { return hopHeight; }
        public double getSpacing() { return spacing; }
        public String getParticle() { return particle; }
        public String getSound() { return sound; }
    }

    private boolean enabled = true;
    private int maxVisiblePets = 3;
    private double viewDistance = 32.0;
    private int activeUpdateIntervalTicks = 1;
    private int idleUpdateIntervalTicks = 4;
    private int maxUpdatesPerTick = 120;
    private int interpolationDurationTicks = 2;

    private double scaleMin = 0.5;
    private double scaleMax = 1.5;
    private double scaleDefault = 1.0;
    private double scaleStep = 0.1;

    private String defaultAnimation = "SHOULDER_FLOAT";
    private boolean allowPlayerAnimationChoice = true;
    private boolean requireAnimationPermission = false;

    private boolean hideInSpectator = true;
    private boolean hideWhenInvisible = true;
    private boolean hideInCombatByDefault = false;
    private int combatHideSeconds = 5;
    private final Set<String> disabledWorlds = new LinkedHashSet<>();

    private boolean rarityAuraEnabled = true;
    private boolean nameTagEnabledByDefault = true;
    private String nameTagFormat = "#tier_color##name#";
    private int idleEmoteAfterTicks = 100;
    private int showcaseDurationTicks = 80;
    private int showcaseCooldownSeconds = 15;

    private double autoThrottleTps = 18.5;
    private int autoThrottleMaxViewers = 30;
    private final List<String> commandAliases = new ArrayList<>(List.of("pet", "pets"));

    private final Map<String, AnimationDefinition> animations = new LinkedHashMap<>();

    public void load(FileConfiguration config, Path dataDir, Logger logger, Supplier<InputStream> sampleAnimSupplier) {
        animations.clear();
        disabledWorlds.clear();

        if (config != null) {
            ConfigurationSection sec = config.getConfigurationSection("cosmetic-pets");
            if (sec != null) {
                this.enabled = sec.getBoolean("enabled", true);
                this.maxVisiblePets = Math.max(0, sec.getInt("max-visible-pets", 3));
                this.viewDistance = Math.max(8.0, sec.getDouble("view-distance", 32.0));
                this.activeUpdateIntervalTicks = Math.max(1, sec.getInt("performance.active-update-interval-ticks", 1));
                this.idleUpdateIntervalTicks = Math.max(1, sec.getInt("performance.idle-update-interval-ticks", 4));
                this.maxUpdatesPerTick = Math.max(10, sec.getInt("performance.max-updates-per-tick", 120));
                this.interpolationDurationTicks = Math.max(1, Math.min(10, sec.getInt("performance.interpolation-duration-ticks", 2)));
                this.autoThrottleTps = sec.getDouble("performance.auto-throttle-tps", 18.5);
                this.autoThrottleMaxViewers = Math.max(5, sec.getInt("performance.auto-throttle-max-viewers", 30));

                this.scaleMin = Math.max(0.1, sec.getDouble("scale.min", 0.5));
                this.scaleMax = Math.max(this.scaleMin, sec.getDouble("scale.max", 1.5));
                this.scaleDefault = clampScale(sec.getDouble("scale.default", 1.0));
                this.scaleStep = Math.max(0.05, sec.getDouble("scale.step", 0.1));

                this.defaultAnimation = sec.getString("default-animation", "SHOULDER_FLOAT").trim().toUpperCase(Locale.ROOT);
                this.allowPlayerAnimationChoice = sec.getBoolean("allow-player-animation-choice", true);
                this.requireAnimationPermission = sec.getBoolean("require-animation-permission", false);

                this.hideInSpectator = sec.getBoolean("visibility.hide-in-spectator", true);
                this.hideWhenInvisible = sec.getBoolean("visibility.hide-when-invisible", true);
                this.hideInCombatByDefault = sec.getBoolean("visibility.hide-in-combat-default", false);
                this.combatHideSeconds = Math.max(1, sec.getInt("visibility.combat-hide-seconds", 5));
                for (String w : sec.getStringList("disabled-worlds")) {
                    if (w != null && !w.isBlank()) {
                        this.disabledWorlds.add(w.trim().toLowerCase(Locale.ROOT));
                    }
                }

                this.rarityAuraEnabled = sec.getBoolean("effects.rarity-aura", true);
                this.nameTagEnabledByDefault = sec.getBoolean("effects.nametag-default", true);
                this.nameTagFormat = sec.getString("effects.nametag-format", "#tier_color##name#");
                this.idleEmoteAfterTicks = Math.max(20, sec.getInt("effects.idle-emote-after-ticks", 100));
                this.showcaseDurationTicks = Math.max(20, sec.getInt("effects.showcase-duration-ticks", 80));
                this.showcaseCooldownSeconds = Math.max(1, sec.getInt("effects.showcase-cooldown-seconds", 15));

                if (sec.isList("command-aliases")) {
                    this.commandAliases.clear();
                    for (String a : sec.getStringList("command-aliases")) {
                        if (a != null && !a.isBlank()) {
                            this.commandAliases.add(a.trim().toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
        }

        registerBuiltInAnimations(config);
        loadCustomAnimations(dataDir, logger, sampleAnimSupplier);
    }

    private void registerBuiltInAnimations(FileConfiguration config) {
        ConfigurationSection animSec = config != null ? config.getConfigurationSection("cosmetic-pets.animations") : null;
        for (BuiltInAnimation builtIn : BuiltInAnimation.values()) {
            ConfigurationSection s = animSec != null ? animSec.getConfigurationSection(builtIn.name()) : null;
            double defSpeed = switch (builtIn) {
                case SHOULDER_FLOAT -> 1.0;
                case HALO_SPIN -> 1.2;
                case ORBIT -> 1.4;
                case LOYAL_TRAIL -> 1.0;
                case SPIRAL -> 1.5;
                case FIGURE_EIGHT -> 1.2;
                case WING_FORMATION -> 1.3;
                case FLUTTER -> 1.6;
                case HOP_COMPANION -> 2.2;
                case CONVOY_CHAIN -> 1.0;
            };
            double defRadius = switch (builtIn) {
                case HALO_SPIN -> 0.55;
                case ORBIT -> 1.25;
                case SPIRAL -> 1.10;
                case FIGURE_EIGHT -> 1.35;
                case WING_FORMATION -> 0.95;
                case FLUTTER -> 0.90;
                default -> 0.75;
            };
            double defHeight = switch (builtIn) {
                case HALO_SPIN -> 2.35;
                case SHOULDER_FLOAT, FLUTTER -> 1.55;
                case ORBIT, CONVOY_CHAIN -> 1.15;
                default -> 1.30;
            };
            animations.put(builtIn.name(), new AnimationDefinition(
                    builtIn.name(),
                    builtIn,
                    s != null ? s.getString("display-name", builtIn.getDisplayName()) : builtIn.getDisplayName(),
                    s != null ? s.getString("description", builtIn.getDescription()) : builtIn.getDescription(),
                    "royitems.pet.animation." + builtIn.name().toLowerCase(Locale.ROOT),
                    s != null ? s.getDouble("speed", defSpeed) : defSpeed,
                    s != null ? s.getDouble("radius", defRadius) : defRadius,
                    s != null ? s.getDouble("height", defHeight) : defHeight,
                    s != null ? s.getDouble("bob-amplitude", 0.08) : 0.08,
                    s != null ? s.getDouble("follow-distance", 1.25) : 1.25,
                    s != null ? s.getDouble("lag-factor", 0.22) : 0.22,
                    s != null ? s.getDouble("hop-height", 0.45) : 0.45,
                    s != null ? s.getDouble("spacing", 0.85) : 0.85,
                    s != null ? s.getString("particle", "") : "",
                    s != null ? s.getString("sound", "") : ""
            ));
        }
    }

    private void loadCustomAnimations(Path dataDir, Logger logger, Supplier<InputStream> sampleAnimSupplier) {
        if (dataDir == null) return;
        Path animDir = dataDir.resolve("pet-animations");
        boolean existed = Files.exists(animDir);
        RecursiveYamlScanner.ScanResult scan = RecursiveYamlScanner.scan(
                animDir, RecursiveYamlScanner.DEFAULT_MAX_DEPTH, logger);
        if ((!existed || scan.files().isEmpty()) && sampleAnimSupplier != null) {
            Path sample = animDir.resolve("_example-animation.yml");
            if (!Files.exists(sample)) {
                try (InputStream in = sampleAnimSupplier.get()) {
                    if (in != null) {
                        Files.createDirectories(animDir);
                        Files.copy(in, sample);
                    }
                } catch (IOException ignored) {}
            }
            scan = RecursiveYamlScanner.scan(animDir, RecursiveYamlScanner.DEFAULT_MAX_DEPTH, logger);
        }

        for (RecursiveYamlScanner.ScannedFile file : scan.files()) {
            if ("_example-animation.yml".equalsIgnoreCase(file.path().getFileName().toString())) continue;
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.path().toFile());
            String id = yaml.getString("id", file.baseName()).trim().toUpperCase(Locale.ROOT);
            if (id.isEmpty()) continue;
            String baseStr = yaml.getString("base-pattern", "ORBIT").trim().toUpperCase(Locale.ROOT);
            BuiltInAnimation base;
            try {
                base = BuiltInAnimation.valueOf(baseStr);
            } catch (IllegalArgumentException e) {
                base = BuiltInAnimation.ORBIT;
            }
            animations.put(id, new AnimationDefinition(
                    id,
                    base,
                    yaml.getString("display-name", id),
                    yaml.getString("description", "Custom PET animation"),
                    yaml.getString("permission", "royitems.pet.animation." + id.toLowerCase(Locale.ROOT)),
                    yaml.getDouble("speed", 1.2),
                    yaml.getDouble("radius", 1.15),
                    yaml.getDouble("height", 1.35),
                    yaml.getDouble("bob-amplitude", 0.1),
                    yaml.getDouble("follow-distance", 1.25),
                    yaml.getDouble("lag-factor", 0.22),
                    yaml.getDouble("hop-height", 0.45),
                    yaml.getDouble("spacing", 0.85),
                    yaml.getString("particle", ""),
                    yaml.getString("sound", "")
            ));
        }
    }

    public double clampScale(double value) {
        double clamped = Math.max(scaleMin, Math.min(scaleMax, value));
        return Math.round(clamped * 100.0) / 100.0;
    }

    public AnimationDefinition getAnimationOrDefault(String id) {
        if (id != null && !id.isBlank()) {
            AnimationDefinition found = animations.get(id.trim().toUpperCase(Locale.ROOT));
            if (found != null) return found;
        }
        AnimationDefinition def = animations.get(defaultAnimation);
        return def != null ? def : animations.values().iterator().next();
    }

    public boolean isEnabled() { return enabled; }
    public int getMaxVisiblePets() { return maxVisiblePets; }
    public double getViewDistance() { return viewDistance; }
    public int getActiveUpdateIntervalTicks() { return activeUpdateIntervalTicks; }
    public int getIdleUpdateIntervalTicks() { return idleUpdateIntervalTicks; }
    public int getMaxUpdatesPerTick() { return maxUpdatesPerTick; }
    public int getInterpolationDurationTicks() { return interpolationDurationTicks; }
    public double getScaleMin() { return scaleMin; }
    public double getScaleMax() { return scaleMax; }
    public double getScaleDefault() { return scaleDefault; }
    public double getScaleStep() { return scaleStep; }
    public String getDefaultAnimation() { return defaultAnimation; }
    public boolean isAllowPlayerAnimationChoice() { return allowPlayerAnimationChoice; }
    public boolean isRequireAnimationPermission() { return requireAnimationPermission; }
    public boolean isHideInSpectator() { return hideInSpectator; }
    public boolean isHideWhenInvisible() { return hideWhenInvisible; }
    public boolean isHideInCombatByDefault() { return hideInCombatByDefault; }
    public int getCombatHideSeconds() { return combatHideSeconds; }
    public Set<String> getDisabledWorlds() { return Collections.unmodifiableSet(disabledWorlds); }
    public boolean isRarityAuraEnabled() { return rarityAuraEnabled; }
    public boolean isNameTagEnabledByDefault() { return nameTagEnabledByDefault; }
    public String getNameTagFormat() { return nameTagFormat; }
    public int getIdleEmoteAfterTicks() { return idleEmoteAfterTicks; }
    public int getShowcaseDurationTicks() { return showcaseDurationTicks; }
    public int getShowcaseCooldownSeconds() { return showcaseCooldownSeconds; }
    public double getAutoThrottleTps() { return autoThrottleTps; }
    public int getAutoThrottleMaxViewers() { return autoThrottleMaxViewers; }
    public List<String> getCommandAliases() { return Collections.unmodifiableList(commandAliases); }
    public Map<String, AnimationDefinition> getAnimations() { return Collections.unmodifiableMap(animations); }
}
