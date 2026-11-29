package com.github.orenaidaucac.royItems.skill.model;

/**
 * MythicMobs-style numeric range parser supporting:
 * {@code 1to10}, {@code 1-5}, {@code >10}, {@code >=10}, {@code <5}, {@code <=5}, {@code =3}, or exact {@code 5}.
 */
public final class NumericRange {

    private enum Mode { EXACT, RANGE, GT, GTE, LT, LTE }

    private final Mode mode;
    private final double min;
    private final double max;

    private NumericRange(Mode mode, double min, double max) {
        this.mode = mode;
        this.min = min;
        this.max = max;
    }

    public static NumericRange parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Empty numeric range");
        }
        String s = raw.trim();
        if (s.startsWith(">=")) {
            return new NumericRange(Mode.GTE, Double.parseDouble(s.substring(2).trim()), 0);
        }
        if (s.startsWith("<=")) {
            return new NumericRange(Mode.LTE, Double.parseDouble(s.substring(2).trim()), 0);
        }
        if (s.startsWith(">")) {
            return new NumericRange(Mode.GT, Double.parseDouble(s.substring(1).trim()), 0);
        }
        if (s.startsWith("<")) {
            return new NumericRange(Mode.LT, Double.parseDouble(s.substring(1).trim()), 0);
        }
        if (s.startsWith("=")) {
            return new NumericRange(Mode.EXACT, Double.parseDouble(s.substring(1).trim()), 0);
        }
        int toIdx = s.toLowerCase().indexOf("to");
        if (toIdx > 0) {
            double a = Double.parseDouble(s.substring(0, toIdx).trim());
            double b = Double.parseDouble(s.substring(toIdx + 2).trim());
            return new NumericRange(Mode.RANGE, Math.min(a, b), Math.max(a, b));
        }
        int dashIdx = s.indexOf('-', 1);
        if (dashIdx > 0) {
            double a = Double.parseDouble(s.substring(0, dashIdx).trim());
            double b = Double.parseDouble(s.substring(dashIdx + 1).trim());
            return new NumericRange(Mode.RANGE, Math.min(a, b), Math.max(a, b));
        }
        double exact = Double.parseDouble(s);
        return new NumericRange(Mode.EXACT, exact, exact);
    }

    public boolean matches(double value) {
        return switch (mode) {
            case EXACT -> Math.abs(value - min) < 1e-6;
            case RANGE -> value >= min - 1e-6 && value <= max + 1e-6;
            case GT -> value > min;
            case GTE -> value >= min;
            case LT -> value < min;
            case LTE -> value <= min;
        };
    }
}
