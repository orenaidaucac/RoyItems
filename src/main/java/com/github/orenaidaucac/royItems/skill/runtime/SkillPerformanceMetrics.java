package com.github.orenaidaucac.royItems.skill.runtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Low-overhead atomic counters for Custom Skills runtime diagnostics (/ri skills stats).
 */
public final class SkillPerformanceMetrics {

    public record SkillHitEntry(String skillId, long count) {}

    private final LongAdder skillExecutions = new LongAdder();
    private final LongAdder particlesDispatched = new LongAdder();
    private final LongAdder particlesCulledOrBudgeted = new LongAdder();
    private final LongAdder soundsDeduped = new LongAdder();
    private final LongAdder visualsThrottled = new LongAdder();
    private final LongAdder targetCacheHits = new LongAdder();
    private final LongAdder targetCacheMisses = new LongAdder();
    private final ConcurrentHashMap<String, LongAdder> perSkillExecutions = new ConcurrentHashMap<>();

    private volatile long startedAtMs = System.currentTimeMillis();

    public void recordSkillExecution(String skillId) {
        skillExecutions.increment();
        if (skillId != null && !skillId.isEmpty()) {
            perSkillExecutions.computeIfAbsent(skillId, k -> new LongAdder()).increment();
        }
    }

    public void recordParticlesDispatched(int count) {
        if (count > 0) particlesDispatched.add(count);
    }

    public void recordParticlesCulled(int count) {
        if (count > 0) particlesCulledOrBudgeted.add(count);
    }

    public void recordSoundDeduped() {
        soundsDeduped.increment();
    }

    public void recordVisualThrottled() {
        visualsThrottled.increment();
    }

    public void recordTargetCacheHit() {
        targetCacheHits.increment();
    }

    public void recordTargetCacheMiss() {
        targetCacheMisses.increment();
    }

    public long getSkillExecutions() { return skillExecutions.sum(); }
    public long getParticlesDispatched() { return particlesDispatched.sum(); }
    public long getParticlesCulledOrBudgeted() { return particlesCulledOrBudgeted.sum(); }
    public long getSoundsDeduped() { return soundsDeduped.sum(); }
    public long getVisualsThrottled() { return visualsThrottled.sum(); }
    public long getTargetCacheHits() { return targetCacheHits.sum(); }
    public long getTargetCacheMisses() { return targetCacheMisses.sum(); }

    public double getExecutionsPerSecond() {
        double elapsedSec = Math.max(1.0, (System.currentTimeMillis() - startedAtMs) / 1000.0);
        return skillExecutions.sum() / elapsedSec;
    }

    public List<SkillHitEntry> getTopSkills(int limit) {
        List<SkillHitEntry> entries = new ArrayList<>(perSkillExecutions.size());
        for (Map.Entry<String, LongAdder> e : perSkillExecutions.entrySet()) {
            entries.add(new SkillHitEntry(e.getKey(), e.getValue().sum()));
        }
        entries.sort(Comparator.comparingLong(SkillHitEntry::count).reversed());
        return entries.size() > limit ? entries.subList(0, limit) : entries;
    }

    public void reset() {
        skillExecutions.reset();
        particlesDispatched.reset();
        particlesCulledOrBudgeted.reset();
        soundsDeduped.reset();
        visualsThrottled.reset();
        targetCacheHits.reset();
        targetCacheMisses.reset();
        perSkillExecutions.clear();
        startedAtMs = System.currentTimeMillis();
    }
}
