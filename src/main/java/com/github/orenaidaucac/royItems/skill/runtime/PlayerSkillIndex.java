package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.skill.model.SkillTriggerType;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player pre-indexed active skills grouped by {@link SkillTriggerType}.
 * Rebuilt only on equipment/inventory change, enabling O(1) trigger checks with zero inventory scans per tick.
 * Multiple equipped items granting the same skill ID resolve to the highest level and fire once per trigger.
 */
public final class PlayerSkillIndex {

    public record ActiveSkillEntry(String skillId, int level, int timerIntervalTicks) {}

    private final Map<UUID, EnumMap<SkillTriggerType, Map<String, ActiveSkillEntry>>> index = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Integer>> equippedSkillLevels = new ConcurrentHashMap<>();

    public void updatePlayer(
            UUID playerId,
            EnumMap<SkillTriggerType, Map<String, ActiveSkillEntry>> byTrigger,
            Map<String, Integer> allActiveSkills
    ) {
        if (playerId == null) return;
        if (byTrigger == null || byTrigger.isEmpty()) {
            index.remove(playerId);
        } else {
            index.put(playerId, byTrigger);
        }
        if (allActiveSkills == null || allActiveSkills.isEmpty()) {
            equippedSkillLevels.remove(playerId);
        } else {
            equippedSkillLevels.put(playerId, allActiveSkills);
        }
    }

    public Collection<ActiveSkillEntry> getSkillsForTrigger(UUID playerId, SkillTriggerType trigger) {
        if (playerId == null || trigger == null) return List.of();
        EnumMap<SkillTriggerType, Map<String, ActiveSkillEntry>> map = index.get(playerId);
        if (map == null) return List.of();
        Map<String, ActiveSkillEntry> entries = map.get(trigger);
        return entries != null ? entries.values() : List.of();
    }

    public Map<String, Integer> getActiveSkillLevels(UUID playerId) {
        if (playerId == null) return Map.of();
        return equippedSkillLevels.getOrDefault(playerId, Map.of());
    }

    public boolean hasTrigger(UUID playerId, SkillTriggerType trigger) {
        EnumMap<SkillTriggerType, Map<String, ActiveSkillEntry>> map = index.get(playerId);
        return map != null && map.containsKey(trigger);
    }

    public Set<UUID> getPlayersWithTimer() {
        Set<UUID> out = new HashSet<>();
        for (var entry : index.entrySet()) {
            if (entry.getValue().containsKey(SkillTriggerType.ON_TIMER)) {
                out.add(entry.getKey());
            }
        }
        return out;
    }

    public void removePlayer(UUID playerId) {
        if (playerId != null) {
            index.remove(playerId);
            equippedSkillLevels.remove(playerId);
        }
    }

    public void clearAll() {
        index.clear();
        equippedSkillLevels.clear();
    }
}
