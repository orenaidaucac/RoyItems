package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.skill.model.SkillConfig;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Thread-safe, Folia-safe short-lived runtime caches and budgets:
 * <ul>
 *   <li>Per-tick spatial targeter query cache (partitioned by thread ID for Folia region isolation)</li>
 *   <li>Per-tick pure condition result cache</li>
 *   <li>Per-viewer per-tick particle budget</li>
 *   <li>Spatial/window sound deduplication</li>
 *   <li>Per-(player, skill) visual micro-throttle</li>
 * </ul>
 */
public final class SkillTickCache {

    private static final long TICK_NANOS = 50_000_000L;

    private record SpatialKey(long threadId, UUID worldId, int cx, int cy, int cz, int radiusTenths, String type) {}
    private record SpatialEntry(long tickBucket, List<Entity> entities) {}

    private record CondKey(long threadId, UUID casterId, UUID subjectId, int specHash) {}
    private record CondEntry(long tickBucket, boolean result) {}

    private record SoundKey(UUID worldId, int gx, int gy, int gz, String soundName) {}
    private static final class SoundWindow {
        long startBucket;
        int count;
    }

    private static final class ViewerBudget {
        long tickBucket;
        final AtomicInteger used = new AtomicInteger(0);
    }

    private final ConcurrentHashMap<SpatialKey, SpatialEntry> spatialCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<CondKey, CondEntry> conditionCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, ViewerBudget> viewerBudgets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<SoundKey, SoundWindow> soundWindows = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> lastVisualCastMs = new ConcurrentHashMap<>();

    private volatile long lastPruneMs = 0L;

    public long currentTickBucket() {
        return System.nanoTime() / TICK_NANOS;
    }

    public List<Entity> getCachedSpatial(Location origin, double radius, String type, int ttlTicks) {
        if (ttlTicks <= 0 || origin == null || origin.getWorld() == null) return null;
        long nowBucket = currentTickBucket();
        SpatialKey key = spatialKey(origin, radius, type);
        SpatialEntry entry = spatialCache.get(key);
        if (entry != null && (nowBucket - entry.tickBucket()) < ttlTicks) {
            for (Entity e : entry.entities()) {
                if (e != null && !e.isValid()) {
                    spatialCache.remove(key);
                    return null;
                }
            }
            return entry.entities();
        }
        return null;
    }

    public void putCachedSpatial(Location origin, double radius, String type, List<Entity> entities, int ttlTicks) {
        if (ttlTicks <= 0 || origin == null || origin.getWorld() == null || entities == null) return;
        maybePrune();
        spatialCache.put(spatialKey(origin, radius, type), new SpatialEntry(currentTickBucket(), List.copyOf(entities)));
    }

    public Boolean getCachedCondition(UUID casterId, UUID subjectId, int specHash, int ttlTicks) {
        if (ttlTicks <= 0 || subjectId == null) return null;
        CondKey key = new CondKey(Thread.currentThread().getId(), casterId, subjectId, specHash);
        CondEntry entry = conditionCache.get(key);
        if (entry != null && (currentTickBucket() - entry.tickBucket()) < ttlTicks) {
            return entry.result();
        }
        return null;
    }

    public void putCachedCondition(UUID casterId, UUID subjectId, int specHash, boolean result, int ttlTicks) {
        if (ttlTicks <= 0 || subjectId == null) return;
        maybePrune();
        conditionCache.put(
                new CondKey(Thread.currentThread().getId(), casterId, subjectId, specHash),
                new CondEntry(currentTickBucket(), result)
        );
    }

    /**
     * Attempts to consume {@code requested} particles from {@code viewerId}'s per-tick budget.
     * Returns the allowed count (0 .. requested).
     */
    public int consumeViewerParticleBudget(UUID viewerId, int requested, int maxPerTick) {
        if (viewerId == null || requested <= 0) return 0;
        if (maxPerTick <= 0) return requested;
        long bucket = currentTickBucket();
        ViewerBudget vb = viewerBudgets.computeIfAbsent(viewerId, k -> new ViewerBudget());
        synchronized (vb) {
            if (vb.tickBucket != bucket) {
                vb.tickBucket = bucket;
                vb.used.set(0);
            }
            int remaining = maxPerTick - vb.used.get();
            if (remaining <= 0) return 0;
            int grant = Math.min(requested, remaining);
            vb.used.addAndGet(grant);
            return grant;
        }
    }

    /**
     * Returns {@code true} if the sound should play, or {@code false} if deduplicated within the spatial/time window.
     */
    public boolean allowSound(Location loc, Sound sound, SkillConfig.SoundDedupConfig cfg) {
        if (cfg == null || !cfg.enabled() || loc == null || loc.getWorld() == null || sound == null) return true;
        int grid = Math.max(1, cfg.gridSize());
        SoundKey key = new SoundKey(
                loc.getWorld().getUID(),
                Math.floorDiv(loc.getBlockX(), grid),
                Math.floorDiv(loc.getBlockY(), grid),
                Math.floorDiv(loc.getBlockZ(), grid),
                resolveSoundKey(sound)
        );
        long bucket = currentTickBucket();
        SoundWindow win = soundWindows.computeIfAbsent(key, k -> new SoundWindow());
        synchronized (win) {
            if (bucket - win.startBucket >= cfg.windowTicks()) {
                win.startBucket = bucket;
                win.count = 1;
                return true;
            }
            if (win.count < cfg.maxPerWindow()) {
                win.count++;
                return true;
            }
            return false;
        }
    }

    /**
     * Returns {@code true} if cosmetic visuals/audio for {@code (playerId, skillId)} are allowed right now.
     */
    public boolean allowVisualForSkill(UUID playerId, String skillId, long throttleMs) {
        if (throttleMs <= 0 || playerId == null || skillId == null) return true;
        long now = System.currentTimeMillis();
        String key = playerId + ":" + skillId;
        Long prev = lastVisualCastMs.get(key);
        if (prev != null && (now - prev) < throttleMs) {
            return false;
        }
        lastVisualCastMs.put(key, now);
        return true;
    }

    public void evictPlayer(UUID playerId) {
        if (playerId == null) return;
        viewerBudgets.remove(playerId);
        String prefix = playerId + ":";
        lastVisualCastMs.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public void clearAll() {
        spatialCache.clear();
        conditionCache.clear();
        viewerBudgets.clear();
        soundWindows.clear();
        lastVisualCastMs.clear();
    }

    private SpatialKey spatialKey(Location origin, double radius, String type) {
        return new SpatialKey(
                Thread.currentThread().getId(),
                origin.getWorld().getUID(),
                Math.floorDiv(origin.getBlockX(), 2),
                Math.floorDiv(origin.getBlockY(), 2),
                Math.floorDiv(origin.getBlockZ(), 2),
                (int) Math.round(radius * 10.0),
                type
        );
    }

    private void maybePrune() {
        long now = System.currentTimeMillis();
        if (now - lastPruneMs < 5000L) return;
        lastPruneMs = now;
        long bucket = currentTickBucket();
        spatialCache.entrySet().removeIf(e -> (bucket - e.getValue().tickBucket()) > 20L);
        conditionCache.entrySet().removeIf(e -> (bucket - e.getValue().tickBucket()) > 20L);
        soundWindows.entrySet().removeIf(e -> (bucket - e.getValue().startBucket) > 100L);
    }

    private static String resolveSoundKey(Sound sound) {
        try {
            org.bukkit.NamespacedKey key = org.bukkit.Registry.SOUNDS.getKey(sound);
            if (key != null) return key.toString();
        } catch (Throwable ignored) {}
        return String.valueOf(sound);
    }
}
