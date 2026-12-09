package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.skill.model.SkillConfig;
import org.bukkit.Bukkit;

/**
 * Adaptive TPS/MSPT quality controller with hysteresis to prevent rapid tier oscillation.
 * Only cosmetic/audio mechanics are scaled; gameplay mechanics remain 100% unaffected.
 */
public final class AdaptiveSkillQualityController {

    public enum QualityTier {
        FULL,
        REDUCED,
        MINIMAL
    }

    private volatile QualityTier currentTier = QualityTier.FULL;
    private volatile long lastDowngradeCandidateMs = 0L;
    private volatile long lastUpgradeCandidateMs = 0L;
    private volatile double lastMeasuredTps = 20.0;
    private volatile double lastMeasuredMspt = 0.0;

    public QualityTier getCurrentTier() {
        return currentTier;
    }

    public double getLastMeasuredTps() {
        return lastMeasuredTps;
    }

    public double getLastMeasuredMspt() {
        return lastMeasuredMspt;
    }

    public double getParticleScale(SkillConfig cfg) {
        if (cfg == null) return 1.0;
        if (!cfg.adaptiveQuality().enabled()) return cfg.particleQuality().getScale();
        return switch (currentTier) {
            case FULL -> cfg.particleQuality().getScale();
            case REDUCED -> Math.min(cfg.particleQuality().getScale(), cfg.adaptiveQuality().reducedParticleScale());
            case MINIMAL -> Math.min(cfg.particleQuality().getScale(), cfg.adaptiveQuality().minimalParticleScale());
        };
    }

    public void sampleServerLoad(SkillConfig cfg) {
        if (cfg == null || !cfg.adaptiveQuality().enabled()) {
            currentTier = QualityTier.FULL;
            return;
        }
        double tps = 20.0;
        double mspt = 0.0;
        try {
            double[] recentTps = Bukkit.getTPS();
            if (recentTps != null && recentTps.length > 0) {
                tps = Math.min(20.0, recentTps[0]);
            }
        } catch (Throwable ignored) {}
        try {
            mspt = Bukkit.getAverageTickTime();
        } catch (Throwable ignored) {}
        evaluateSample(tps, mspt, System.currentTimeMillis(), cfg.adaptiveQuality());
    }

    /**
     * Pure deterministic state transition with hysteresis (package-accessible & unit-testable).
     */
    public synchronized QualityTier evaluateSample(
            double tps,
            double mspt,
            long nowMs,
            SkillConfig.AdaptiveQualityConfig aq
    ) {
        this.lastMeasuredTps = tps;
        this.lastMeasuredMspt = mspt;
        if (aq == null || !aq.enabled()) {
            currentTier = QualityTier.FULL;
            lastDowngradeCandidateMs = 0L;
            lastUpgradeCandidateMs = 0L;
            return currentTier;
        }

        QualityTier target;
        if (tps < aq.minimalTps() || (mspt > 0 && mspt > aq.minimalMspt())) {
            target = QualityTier.MINIMAL;
        } else if (tps < aq.reducedTps() || (mspt > 0 && mspt > aq.reducedMspt())) {
            target = QualityTier.REDUCED;
        } else {
            target = QualityTier.FULL;
        }

        if (target.ordinal() > currentTier.ordinal()) {
            lastUpgradeCandidateMs = 0L;
            if (lastDowngradeCandidateMs == 0L) {
                lastDowngradeCandidateMs = nowMs;
            }
            if (nowMs - lastDowngradeCandidateMs >= aq.downgradeHoldSeconds() * 1000L) {
                currentTier = target;
                lastDowngradeCandidateMs = 0L;
            }
        } else if (target.ordinal() < currentTier.ordinal()) {
            lastDowngradeCandidateMs = 0L;
            // Require clean headroom before upgrading (avoid flapping right on the boundary)
            boolean clearHeadroom = tps >= Math.min(20.0, aq.reducedTps() + 0.7)
                    && (mspt <= 0 || mspt <= Math.max(10.0, aq.reducedMspt() - 7.0));
            if (!clearHeadroom && currentTier == QualityTier.REDUCED) {
                lastUpgradeCandidateMs = 0L;
                return currentTier;
            }
            if (lastUpgradeCandidateMs == 0L) {
                lastUpgradeCandidateMs = nowMs;
            }
            if (nowMs - lastUpgradeCandidateMs >= aq.upgradeHoldSeconds() * 1000L) {
                // Step up one tier at a time for stability
                currentTier = currentTier == QualityTier.MINIMAL ? QualityTier.REDUCED : QualityTier.FULL;
                lastUpgradeCandidateMs = 0L;
            }
        } else {
            lastDowngradeCandidateMs = 0L;
            lastUpgradeCandidateMs = 0L;
        }
        return currentTier;
    }

    public void reset() {
        currentTier = QualityTier.FULL;
        lastDowngradeCandidateMs = 0L;
        lastUpgradeCandidateMs = 0L;
    }
}
