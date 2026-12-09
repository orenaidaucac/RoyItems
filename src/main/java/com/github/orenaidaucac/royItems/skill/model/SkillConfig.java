package com.github.orenaidaucac.royItems.skill.model;

import org.bukkit.configuration.file.FileConfiguration;

/**
 * Runtime safety, adaptive TPS/MSPT throttling, budgets, and Tier 3 feature toggles for Custom Skills.
 */
public record SkillConfig(
        boolean enabled,
        int maxScanDepth,
        int maxRecursionDepth,
        int maxTargetsPerTargeter,
        int maxRepeat,
        int minRepeatIntervalTicks,
        int maxActiveTasksPerPlayer,
        int maxActiveTasksGlobal,
        int maxProjectileSteps,
        long minTriggerIntervalMs,
        long visualThrottleMs,
        int maxParticlesPerEffect,
        double particleViewDistance,
        ParticleQuality particleQuality,
        int viewerParticleBudgetPerTick,
        LodConfig lod,
        boolean playerToggleAlias,
        AdaptiveQualityConfig adaptiveQuality,
        SoundDedupConfig soundDedup,
        CacheConfig cache,
        boolean heavySkillWarnings,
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

    public record AdaptiveQualityConfig(
            boolean enabled,
            double reducedTps,
            double minimalTps,
            double reducedMspt,
            double minimalMspt,
            int downgradeHoldSeconds,
            int upgradeHoldSeconds,
            double reducedParticleScale,
            double minimalParticleScale
    ) {
        public static AdaptiveQualityConfig defaults() {
            return new AdaptiveQualityConfig(true, 18.5, 16.5, 42.0, 55.0, 3, 10, 0.5, 0.2);
        }
    }

    public record LodConfig(
            boolean enabled,
            double nearDistance,
            double midDistance,
            double midScale,
            double farScale
    ) {
        public static LodConfig defaults() {
            return new LodConfig(true, 12.0, 24.0, 0.5, 0.25);
        }
    }

    public record SoundDedupConfig(
            boolean enabled,
            int windowTicks,
            int gridSize,
            int maxPerWindow
    ) {
        public static SoundDedupConfig defaults() {
            return new SoundDedupConfig(true, 4, 8, 2);
        }
    }

    public record CacheConfig(
            int targetQueryTtlTicks,
            int conditionTtlTicks,
            boolean reorderPureConditions
    ) {
        public static CacheConfig defaults() {
            return new CacheConfig(1, 1, true);
        }
    }

    /** Backwards-compatible constructor preserving legacy 13-argument signature. */
    public SkillConfig(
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
        this(
                enabled, maxScanDepth, maxRecursionDepth, maxTargetsPerTargeter,
                maxRepeat, minRepeatIntervalTicks, maxActiveTasksPerPlayer, 400,
                maxProjectileSteps, 0L, 150L,
                maxParticlesPerEffect, particleViewDistance, particleQuality,
                240, LodConfig.defaults(), true,
                AdaptiveQualityConfig.defaults(), SoundDedupConfig.defaults(), CacheConfig.defaults(),
                true, enableCommandMechanic, enableWorldModificationMechanics
        );
    }

    public static SkillConfig defaults() {
        return new SkillConfig(true, 10, 4, 16, 20, 2, 10, 60, 60, 32.0, ParticleQuality.HIGH, false, false);
    }

    public static SkillConfig fromConfig(FileConfiguration cfg) {
        if (cfg == null) return defaults();

        double reducedTps = clampDouble(cfg.getDouble("custom-skills.adaptive-quality.reduced-tps", 18.5), 5.0, 20.0);
        double minimalTps = clampDouble(cfg.getDouble("custom-skills.adaptive-quality.minimal-tps", 16.5), 1.0, reducedTps);
        double reducedMspt = clampDouble(cfg.getDouble("custom-skills.adaptive-quality.reduced-mspt", 42.0), 10.0, 200.0);
        double minimalMspt = clampDouble(cfg.getDouble("custom-skills.adaptive-quality.minimal-mspt", 55.0), reducedMspt, 500.0);

        AdaptiveQualityConfig aq = new AdaptiveQualityConfig(
                cfg.getBoolean("custom-skills.adaptive-quality.enabled", true),
                reducedTps,
                minimalTps,
                reducedMspt,
                minimalMspt,
                Math.max(1, Math.min(60, cfg.getInt("custom-skills.adaptive-quality.downgrade-hold-seconds", 3))),
                Math.max(2, Math.min(120, cfg.getInt("custom-skills.adaptive-quality.upgrade-hold-seconds", 10))),
                clampDouble(cfg.getDouble("custom-skills.adaptive-quality.reduced-particle-scale", 0.5), 0.1, 1.0),
                clampDouble(cfg.getDouble("custom-skills.adaptive-quality.minimal-particle-scale", 0.2), 0.05, 1.0)
        );

        double nearDist = clampDouble(cfg.getDouble("custom-skills.particles.lod.near-distance", 12.0), 2.0, 64.0);
        double midDist = clampDouble(cfg.getDouble("custom-skills.particles.lod.mid-distance", 24.0), nearDist, 128.0);
        LodConfig lod = new LodConfig(
                cfg.getBoolean("custom-skills.particles.lod.enabled", true),
                nearDist,
                midDist,
                clampDouble(cfg.getDouble("custom-skills.particles.lod.mid-scale", 0.5), 0.1, 1.0),
                clampDouble(cfg.getDouble("custom-skills.particles.lod.far-scale", 0.25), 0.0, 1.0)
        );

        SoundDedupConfig soundDedup = new SoundDedupConfig(
                cfg.getBoolean("custom-skills.sound-dedup.enabled", true),
                Math.max(1, Math.min(40, cfg.getInt("custom-skills.sound-dedup.window-ticks", 4))),
                Math.max(1, Math.min(64, cfg.getInt("custom-skills.sound-dedup.grid-size", 8))),
                Math.max(1, Math.min(16, cfg.getInt("custom-skills.sound-dedup.max-per-window", 2)))
        );

        CacheConfig cache = new CacheConfig(
                Math.max(0, Math.min(10, cfg.getInt("custom-skills.cache.target-query-ttl-ticks", 1))),
                Math.max(0, Math.min(10, cfg.getInt("custom-skills.cache.condition-ttl-ticks", 1))),
                cfg.getBoolean("custom-skills.cache.reorder-pure-conditions", true)
        );

        return new SkillConfig(
                cfg.getBoolean("custom-skills.enabled", true),
                Math.max(1, Math.min(64, cfg.getInt("custom-skills.max-scan-depth", 10))),
                Math.max(1, Math.min(16, cfg.getInt("custom-skills.limits.max-recursion-depth", 4))),
                Math.max(1, Math.min(128, cfg.getInt("custom-skills.limits.max-targets-per-targeter", 16))),
                Math.max(0, Math.min(100, cfg.getInt("custom-skills.limits.max-repeat", 20))),
                Math.max(1, Math.min(100, cfg.getInt("custom-skills.limits.min-repeat-interval-ticks", 2))),
                Math.max(1, Math.min(64, cfg.getInt("custom-skills.limits.max-active-tasks-per-player", 10))),
                Math.max(10, Math.min(5000, cfg.getInt("custom-skills.limits.max-active-tasks-global", 400))),
                Math.max(5, Math.min(200, cfg.getInt("custom-skills.limits.max-projectile-steps", 60))),
                Math.max(0L, Math.min(5000L, cfg.getLong("custom-skills.limits.min-trigger-interval-ms", 0L))),
                Math.max(0L, Math.min(5000L, cfg.getLong("custom-skills.limits.visual-throttle-ms", 150L))),
                Math.max(5, Math.min(500, cfg.getInt("custom-skills.particles.max-per-effect", 60))),
                Math.max(4.0, Math.min(128.0, cfg.getDouble("custom-skills.particles.view-distance", 32.0))),
                ParticleQuality.fromString(cfg.getString("custom-skills.particles.quality", "HIGH")),
                Math.max(20, Math.min(5000, cfg.getInt("custom-skills.particles.viewer-budget-per-tick", 240))),
                lod,
                cfg.getBoolean("custom-skills.particles.player-toggle-alias", true),
                aq,
                soundDedup,
                cache,
                cfg.getBoolean("custom-skills.heavy-skill-warnings", true),
                cfg.getBoolean("custom-skills.dangerous-mechanics.command", false),
                cfg.getBoolean("custom-skills.dangerous-mechanics.world-modification", false)
        );
    }

    private static double clampDouble(double val, double min, double max) {
        return Math.max(min, Math.min(max, val));
    }
}
