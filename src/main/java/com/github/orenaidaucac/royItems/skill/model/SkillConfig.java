package com.github.orenaidaucac.royItems.skill.model;

import org.bukkit.configuration.file.FileConfiguration;

/**
 * Runtime safety, TPS/FPS limits, and Tier 3 feature toggles for Custom Skills.
 */
public record SkillConfig(
        boolean enabled,
        int maxScanDepth,
        int maxRecursionDepth,
        int maxTargetsPerTargeter,
        int maxRepeat,
        int minRepeatIntervalTicks,
        int maxActiveTasksPerPlayer,
        int maxProjectileSteps,
        int maxParticlesPerEffect,
        double particleViewDistance,
        ParticleQuality particleQuality,
        boolean enableCommandMechanic,
        boolean enableWorldModificationMechanics
) {
    public enum ParticleQuality {
        HIGH(1.0),
        MEDIUM(0.6),
        LOW(0.3);

        private final double scale;

        ParticleQuality(double scale) {
            this.scale = scale;
        }

        public double getScale() { return scale; }

        public static ParticleQuality fromString(String raw) {
            if (raw == null || raw.isBlank()) return HIGH;
            try {
                return valueOf(raw.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                return HIGH;
            }
        }
    }

    public static SkillConfig defaults() {
        return new SkillConfig(true, 10, 4, 16, 20, 2, 10, 60, 60, 32.0, ParticleQuality.HIGH, false, false);
    }

    public static SkillConfig fromConfig(FileConfiguration cfg) {
        if (cfg == null) return defaults();
        return new SkillConfig(
                cfg.getBoolean("custom-skills.enabled", true),
                Math.max(1, Math.min(64, cfg.getInt("custom-skills.max-scan-depth", 10))),
                Math.max(1, Math.min(16, cfg.getInt("custom-skills.limits.max-recursion-depth", 4))),
                Math.max(1, Math.min(128, cfg.getInt("custom-skills.limits.max-targets-per-targeter", 16))),
                Math.max(0, Math.min(100, cfg.getInt("custom-skills.limits.max-repeat", 20))),
                Math.max(1, Math.min(100, cfg.getInt("custom-skills.limits.min-repeat-interval-ticks", 2))),
                Math.max(1, Math.min(64, cfg.getInt("custom-skills.limits.max-active-tasks-per-player", 10))),
                Math.max(5, Math.min(200, cfg.getInt("custom-skills.limits.max-projectile-steps", 60))),
                Math.max(5, Math.min(500, cfg.getInt("custom-skills.particles.max-per-effect", 60))),
                Math.max(4.0, Math.min(128.0, cfg.getDouble("custom-skills.particles.view-distance", 32.0))),
                ParticleQuality.fromString(cfg.getString("custom-skills.particles.quality", "HIGH")),
                cfg.getBoolean("custom-skills.dangerous-mechanics.command", false),
                cfg.getBoolean("custom-skills.dangerous-mechanics.world-modification", false)
        );
    }
}
