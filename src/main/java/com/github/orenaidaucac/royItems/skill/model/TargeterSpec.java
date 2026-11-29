package com.github.orenaidaucac.royItems.skill.model;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Compiled targeter specification (@Targeter{...}) including filtering, sorting, limiting, and fallback.
 */
public record TargeterSpec(
        String type,
        Map<String, String> params,
        Set<String> targetFilters,
        Set<String> ignoreFilters,
        SortMode sort,
        int skipTargetsUpToIndex,
        int limit,
        TargeterSpec fallback,
        List<ConditionSpec> targetConditions,
        double xOffset,
        double yOffset,
        double zOffset,
        float yawOffset,
        float pitchOffset
) {
    public enum SortMode {
        NONE,
        RANDOM,
        NEAREST,
        FURTHEST,
        HIGHEST_HEALTH,
        LOWEST_HEALTH;

        public static SortMode fromString(String raw) {
            if (raw == null || raw.isBlank()) return NONE;
            try {
                return valueOf(raw.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                return NONE;
            }
        }
    }

    public static final TargeterSpec DEFAULT_TARGET = new TargeterSpec(
            "target", Map.of(), Set.of(), Set.of(), SortMode.NONE, 0, 0, null, List.of(),
            0, 0, 0, 0, 0
    );
}
