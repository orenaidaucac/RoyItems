package com.github.orenaidaucac.royItems.skill.model;

/**
 * MythicMobs condition action executed when a condition evaluates to true/false.
 */
public record ConditionAction(Type type, String argument, double powerMultiplier) {

    public enum Type {
        TRUE,
        FALSE,
        POWER,
        CAST,
        CAST_INSTEAD,
        OR_ELSE_CAST
    }

    public static final ConditionAction DEFAULT_TRUE = new ConditionAction(Type.TRUE, null, 1.0);

    public static ConditionAction parse(String raw) {
        if (raw == null || raw.isBlank()) return DEFAULT_TRUE;
        String s = raw.trim();
        String lower = s.toLowerCase();
        if ("true".equals(lower)) return DEFAULT_TRUE;
        if ("false".equals(lower)) return new ConditionAction(Type.FALSE, null, 1.0);
        if (lower.startsWith("power ")) {
            double mul = Double.parseDouble(s.substring(6).trim());
            return new ConditionAction(Type.POWER, null, mul);
        }
        if (lower.startsWith("castinstead ")) {
            return new ConditionAction(Type.CAST_INSTEAD, s.substring(12).trim(), 1.0);
        }
        if (lower.startsWith("orelsecast ")) {
            return new ConditionAction(Type.OR_ELSE_CAST, s.substring(11).trim(), 1.0);
        }
        if (lower.startsWith("cast ")) {
            return new ConditionAction(Type.CAST, s.substring(5).trim(), 1.0);
        }
        throw new IllegalArgumentException("Unknown condition action: '" + raw + "'");
    }
}
