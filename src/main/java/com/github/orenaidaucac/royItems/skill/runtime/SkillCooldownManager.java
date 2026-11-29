package com.github.orenaidaucac.royItems.skill.runtime;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks per-player skill-level and effect-level cooldowns, plus global skill cooldowns.
 * Cleaned on player quit, reload, and plugin shutdown.
 */
public final class SkillCooldownManager {

    private final Map<UUID, Map<String, Long>> skillCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Long>> effectCooldowns = new ConcurrentHashMap<>();
    private final Map<String, Long> globalCooldowns = new ConcurrentHashMap<>();

    public boolean isSkillOnCooldown(UUID playerId, String skillId) {
        if (skillId == null || skillId.isBlank()) return false;
        String key = skillId.toLowerCase();
        Long globalEnd = globalCooldowns.get(key);
        long now = System.currentTimeMillis();
        if (globalEnd != null && globalEnd > now) return true;
        if (playerId == null) return false;
        Map<String, Long> map = skillCooldowns.get(playerId);
        if (map == null) return false;
        Long end = map.get(key);
        if (end == null) return false;
        if (end <= now) {
            map.remove(key);
            return false;
        }
        return true;
    }

    public void setSkillCooldown(UUID playerId, String skillId, double seconds) {
        if (playerId == null || skillId == null || seconds <= 0.0) return;
        long end = System.currentTimeMillis() + Math.round(seconds * 1000.0);
        skillCooldowns.computeIfAbsent(playerId, k -> new ConcurrentHashMap<>())
                .put(skillId.toLowerCase(), end);
    }

    public void setGlobalCooldown(String skillId, double seconds) {
        if (skillId == null || seconds <= 0.0) return;
        globalCooldowns.put(skillId.toLowerCase(), System.currentTimeMillis() + Math.round(seconds * 1000.0));
    }

    public boolean isEffectOnCooldown(UUID playerId, String effectKey) {
        if (playerId == null || effectKey == null) return false;
        Map<String, Long> map = effectCooldowns.get(playerId);
        if (map == null) return false;
        Long end = map.get(effectKey);
        if (end == null) return false;
        if (end <= System.currentTimeMillis()) {
            map.remove(effectKey);
            return false;
        }
        return true;
    }

    public void setEffectCooldown(UUID playerId, String effectKey, double seconds) {
        if (playerId == null || effectKey == null || seconds <= 0.0) return;
        long end = System.currentTimeMillis() + Math.round(seconds * 1000.0);
        effectCooldowns.computeIfAbsent(playerId, k -> new ConcurrentHashMap<>())
                .put(effectKey, end);
    }

    public void clearPlayer(UUID playerId) {
        if (playerId != null) {
            skillCooldowns.remove(playerId);
            effectCooldowns.remove(playerId);
        }
    }

    public void clearAll() {
        skillCooldowns.clear();
        effectCooldowns.clear();
        globalCooldowns.clear();
    }
}
