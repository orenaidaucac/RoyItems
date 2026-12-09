package com.github.orenaidaucac.royItems.skill.runtime;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe precomputed unit-geometry coordinate tables (packed as [x0, y0, z0, ...])
 * to eliminate repeated Math.cos/sin/sqrt and Location.clone() allocations in hot paths.
 */
public final class SkillGeometryCache {

    private static final double GOLDEN_ANGLE = Math.PI * (3.0 - Math.sqrt(5.0));

    private static final ConcurrentHashMap<Integer, double[]> RING_TABLES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Integer, double[]> SPHERE_TABLES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Integer, double[]> HELIX_TABLES = new ConcurrentHashMap<>();

    private SkillGeometryCache() {}

    /** Returns packed [cos, 0, sin, ...] unit circle coordinates for {@code points}. */
    public static double[] getUnitRing(int points) {
        int pts = Math.max(1, Math.min(128, points));
        return RING_TABLES.computeIfAbsent(pts, n -> {
            double[] arr = new double[n * 3];
            for (int i = 0; i < n; i++) {
                double a = (2.0 * Math.PI * i) / n;
                int idx = i * 3;
                arr[idx] = Math.cos(a);
                arr[idx + 1] = 0.0;
                arr[idx + 2] = Math.sin(a);
            }
            return arr;
        });
    }

    /** Returns packed [x, y, z, ...] unit Fibonacci sphere coordinates for {@code points}. */
    public static double[] getUnitSphere(int points) {
        int pts = Math.max(4, Math.min(128, points));
        return SPHERE_TABLES.computeIfAbsent(pts, n -> {
            double[] arr = new double[n * 3];
            for (int i = 0; i < n; i++) {
                double y = 1.0 - (i / (double) (n - 1)) * 2.0;
                double rad = Math.sqrt(Math.max(0.0, 1.0 - y * y));
                double th = GOLDEN_ANGLE * i;
                int idx = i * 3;
                arr[idx] = Math.cos(th) * rad;
                arr[idx + 1] = y;
                arr[idx + 2] = Math.sin(th) * rad;
            }
            return arr;
        });
    }

    /** Returns packed [cos, normalizedY(0..1), sin, ...] unit helix coordinates for {@code points}. */
    public static double[] getUnitHelix(int points) {
        int pts = Math.max(2, Math.min(128, points));
        return HELIX_TABLES.computeIfAbsent(pts, n -> {
            double[] arr = new double[n * 3];
            for (int i = 0; i < n; i++) {
                double a = (2.0 * Math.PI * i) / n;
                int idx = i * 3;
                arr[idx] = Math.cos(a);
                arr[idx + 1] = i / (double) n;
                arr[idx + 2] = Math.sin(a);
            }
            return arr;
        });
    }

    public static void clear() {
        RING_TABLES.clear();
        SPHERE_TABLES.clear();
        HELIX_TABLES.clear();
    }
}
