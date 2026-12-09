package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.RoyItems;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stores per-player skill visual preference (FULL, REDUCED, OFF) in memory backed by Player PDC.
 * Affects only cosmetic particle/audio rendering for that viewer; never affects gameplay.
 */
public final class SkillPlayerVisualPreferences {

    public enum VisualLevel {
        FULL(1.0),
        REDUCED(0.4),
        OFF(0.0);

        private final double scale;

        VisualLevel(double scale) {
            this.scale = scale;
        }

        public double getScale() { return scale; }

        public static VisualLevel fromString(String raw) {
            if (raw == null || raw.isBlank()) return null;
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "FULL", "HIGH", "ON" -> FULL;
                case "REDUCED", "LOW", "MEDIUM" -> REDUCED;
                case "OFF", "NONE", "HIDE" -> OFF;
                default -> null;
            };
        }
    }

    private final NamespacedKey pdcKey;
    private final ConcurrentHashMap<UUID, VisualLevel> cache = new ConcurrentHashMap<>();

    public SkillPlayerVisualPreferences(RoyItems plugin) {
        this.pdcKey = plugin != null ? new NamespacedKey(plugin, "skill_visual_level") : null;
    }

    public VisualLevel getLevel(Player player) {
        if (player == null) return VisualLevel.FULL;
        return cache.computeIfAbsent(player.getUniqueId(), uid -> readFromPdc(player));
    }

    public void setLevel(Player player, VisualLevel level) {
        if (player == null || level == null) return;
        cache.put(player.getUniqueId(), level);
        if (pdcKey != null) {
            try {
                player.getPersistentDataContainer().set(pdcKey, PersistentDataType.STRING, level.name());
            } catch (Throwable ignored) {}
        }
    }

    public void evict(UUID playerId) {
        if (playerId != null) cache.remove(playerId);
    }

    public void clear() {
        cache.clear();
    }

    private VisualLevel readFromPdc(Player player) {
        if (pdcKey == null) return VisualLevel.FULL;
        try {
            String raw = player.getPersistentDataContainer().get(pdcKey, PersistentDataType.STRING);
            VisualLevel parsed = VisualLevel.fromString(raw);
            return parsed != null ? parsed : VisualLevel.FULL;
        } catch (Throwable ignored) {
            return VisualLevel.FULL;
        }
    }
}
