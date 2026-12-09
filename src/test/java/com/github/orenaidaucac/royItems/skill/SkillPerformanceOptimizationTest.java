package com.github.orenaidaucac.royItems.skill;

import com.github.orenaidaucac.royItems.skill.model.SkillConfig;
import com.github.orenaidaucac.royItems.skill.runtime.AdaptiveSkillQualityController;
import com.github.orenaidaucac.royItems.skill.runtime.SkillExecutor;
import com.github.orenaidaucac.royItems.skill.runtime.SkillGeometryCache;
import com.github.orenaidaucac.royItems.skill.runtime.SkillPerformanceMetrics;
import com.github.orenaidaucac.royItems.skill.runtime.SkillTickCache;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SkillPerformanceOptimizationTest {

    @Test
    void adaptiveQualityHysteresisPreventsFlappingAndStepsSmoothly() {
        AdaptiveSkillQualityController qc = new AdaptiveSkillQualityController();
        SkillConfig.AdaptiveQualityConfig aq = SkillConfig.AdaptiveQualityConfig.defaults();

        assertEquals(AdaptiveSkillQualityController.QualityTier.FULL, qc.getCurrentTier());

        // Single brief dip (< 3s hold) must NOT downgrade
        assertEquals(AdaptiveSkillQualityController.QualityTier.FULL, qc.evaluateSample(17.5, 45.0, 1_000L, aq));
        assertEquals(AdaptiveSkillQualityController.QualityTier.FULL, qc.evaluateSample(17.5, 45.0, 3_500L, aq));

        // Sustained dip >= 3s downgrades FULL -> REDUCED
        assertEquals(AdaptiveSkillQualityController.QualityTier.REDUCED, qc.evaluateSample(17.5, 45.0, 4_100L, aq));

        // Severe dip >= 3s downgrades REDUCED -> MINIMAL
        assertEquals(AdaptiveSkillQualityController.QualityTier.REDUCED, qc.evaluateSample(15.0, 60.0, 5_000L, aq));
        assertEquals(AdaptiveSkillQualityController.QualityTier.MINIMAL, qc.evaluateSample(15.0, 60.0, 8_100L, aq));

        // Recovery steps up one tier at a time after upgradeHoldSeconds (10s)
        assertEquals(AdaptiveSkillQualityController.QualityTier.MINIMAL, qc.evaluateSample(20.0, 20.0, 10_000L, aq));
        assertEquals(AdaptiveSkillQualityController.QualityTier.REDUCED, qc.evaluateSample(20.0, 20.0, 20_100L, aq));

        // Boundary TPS (18.6, < 19.2 headroom) does not prematurely promote REDUCED -> FULL
        assertEquals(AdaptiveSkillQualityController.QualityTier.REDUCED, qc.evaluateSample(18.6, 40.0, 35_000L, aq));

        // Clear headroom held >= 10s promotes REDUCED -> FULL
        assertEquals(AdaptiveSkillQualityController.QualityTier.REDUCED, qc.evaluateSample(19.8, 25.0, 36_000L, aq));
        assertEquals(AdaptiveSkillQualityController.QualityTier.FULL, qc.evaluateSample(19.8, 25.0, 46_100L, aq));
    }

    @Test
    void geometryCacheMatchesExactMathAndReusesArrays() {
        SkillGeometryCache.clear();
        double[] ring1 = SkillGeometryCache.getUnitRing(16);
        double[] ring2 = SkillGeometryCache.getUnitRing(16);
        assertSame(ring1, ring2);
        assertEquals(16 * 3, ring1.length);
        assertEquals(1.0, ring1[0], 1e-9);
        assertEquals(0.0, ring1[1], 1e-9);
        assertEquals(0.0, ring1[2], 1e-9);
        // Quarter turn (index 4 out of 16) -> (0, 0, 1)
        assertEquals(0.0, ring1[4 * 3], 1e-9);
        assertEquals(1.0, ring1[4 * 3 + 2], 1e-9);

        double[] sphere = SkillGeometryCache.getUnitSphere(20);
        assertEquals(20 * 3, sphere.length);
        for (int i = 0; i < 20; i++) {
            double x = sphere[i * 3];
            double y = sphere[i * 3 + 1];
            double z = sphere[i * 3 + 2];
            assertEquals(1.0, x * x + y * y + z * z, 1e-6);
        }

        double[] helix = SkillGeometryCache.getUnitHelix(12);
        assertEquals(12 * 3, helix.length);
        assertEquals(0.0, helix[1], 1e-9);
        assertTrue(helix[(11 * 3) + 1] > 0.9);
    }

    @Test
    void viewerParticleBudgetAndVisualThrottleRespectCaps() {
        SkillTickCache cache = new SkillTickCache();
        UUID viewer = UUID.randomUUID();

        assertEquals(150, cache.consumeViewerParticleBudget(viewer, 150, 240));
        assertEquals(90, cache.consumeViewerParticleBudget(viewer, 120, 240));
        assertEquals(0, cache.consumeViewerParticleBudget(viewer, 50, 240));

        assertTrue(cache.allowVisualForSkill(viewer, "ember_strike", 150L));
        assertFalse(cache.allowVisualForSkill(viewer, "ember_strike", 150L));
        assertTrue(cache.allowVisualForSkill(viewer, "frost_nova", 150L));

        cache.evictPlayer(viewer);
        assertTrue(cache.allowVisualForSkill(viewer, "ember_strike", 150L));
    }

    @Test
    void gameplayEssentialMechanicsAreNeverClassifiedAsCosmetic() {
        String[] essentials = {
                "damage", "percentdamage", "basedamage", "modifydamage",
                "heal", "potion", "mythicmobskills", "teleport", "velocity", "cancelevent"
        };
        for (String m : essentials) {
            assertFalse(SkillExecutor.isCosmeticMechanic(m), m + " must never be throttled as cosmetic");
        }
        String[] cosmetics = {
                "particle", "particlering", "particlesphere", "particleline",
                "particletornado", "sound", "fakeexplosion", "title", "actionbar"
        };
        for (String m : cosmetics) {
            assertTrue(SkillExecutor.isCosmeticMechanic(m), m + " should be classified as cosmetic");
        }
    }

    @Test
    void legacyConfigWithoutNewKeysLoadsWithSafeDefaults() {
        YamlConfiguration legacy = new YamlConfiguration();
        legacy.set("custom-skills.enabled", true);
        legacy.set("custom-skills.particles.quality", "MEDIUM");

        SkillConfig cfg = SkillConfig.fromConfig(legacy);
        assertTrue(cfg.enabled());
        assertEquals(SkillConfig.ParticleQuality.MEDIUM, cfg.particleQuality());
        assertTrue(cfg.adaptiveQuality().enabled());
        assertEquals(0L, cfg.minTriggerIntervalMs());
        assertEquals(150L, cfg.visualThrottleMs());
        assertEquals(240, cfg.viewerParticleBudgetPerTick());
        assertTrue(cfg.lod().enabled());
        assertTrue(cfg.soundDedup().enabled());
        assertTrue(cfg.cache().reorderPureConditions());
        assertTrue(cfg.heavySkillWarnings());
    }

    @Test
    void metricsTrackExecutionsAndTopSkillsAccurately() {
        SkillPerformanceMetrics metrics = new SkillPerformanceMetrics();
        for (int i = 0; i < 10; i++) metrics.recordSkillExecution("fireball");
        for (int i = 0; i < 3; i++) metrics.recordSkillExecution("dash");
        metrics.recordParticlesDispatched(120);
        metrics.recordParticlesCulled(40);
        metrics.recordSoundDeduped();

        assertEquals(13, metrics.getSkillExecutions());
        assertEquals(120, metrics.getParticlesDispatched());
        assertEquals(40, metrics.getParticlesCulledOrBudgeted());
        assertEquals(1, metrics.getSoundsDeduped());
        assertEquals("fireball", metrics.getTopSkills(5).get(0).skillId());
        assertEquals(10, metrics.getTopSkills(5).get(0).count());
    }

    @Test
    void benchmarkGeometryAndBudgetThroughput60Players100Ticks() {
        final int players = 60;
        final int ticks = 100;
        final int points = 20;

        // Legacy: compute cos/sin/sqrt for 20 sphere points per player per tick
        long t0 = System.nanoTime();
        double legacySink = 0.0;
        double golden = Math.PI * (3.0 - Math.sqrt(5.0));
        for (int tick = 0; tick < ticks; tick++) {
            for (int p = 0; p < players; p++) {
                for (int i = 0; i < points; i++) {
                    double y = 1.0 - (i / (double) (points - 1)) * 2.0;
                    double rad = Math.sqrt(Math.max(0.0, 1.0 - y * y));
                    double th = golden * i;
                    legacySink += Math.cos(th) * rad * 3.0 + y * 3.0 + Math.sin(th) * rad * 3.0;
                }
            }
        }
        long legacyNs = System.nanoTime() - t0;

        // Optimized: precomputed table lookup
        SkillGeometryCache.getUnitSphere(points);
        long t1 = System.nanoTime();
        double optSink = 0.0;
        for (int tick = 0; tick < ticks; tick++) {
            for (int p = 0; p < players; p++) {
                double[] table = SkillGeometryCache.getUnitSphere(points);
                for (int i = 0; i < points; i++) {
                    int b = i * 3;
                    optSink += table[b] * 3.0 + table[b + 1] * 3.0 + table[b + 2] * 3.0;
                }
            }
        }
        long optNs = System.nanoTime() - t1;

        assertEquals(legacySink, optSink, 1e-6);
        System.out.printf("[Benchmark 60p x 100t sphere(20)] legacy=%.3f ms, precomputed=%.3f ms%n",
                legacyNs / 1_000_000.0, optNs / 1_000_000.0);
    }
}
