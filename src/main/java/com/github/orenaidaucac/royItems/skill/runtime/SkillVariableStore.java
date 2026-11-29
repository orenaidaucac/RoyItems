package com.github.orenaidaucac.royItems.skill.runtime;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe variable storage across global, world, and entity (caster/target) scopes.
 */
public final class SkillVariableStore {

    private final Map<String, Object> globalVars = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Object>> worldVars = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Object>> entityVars = new ConcurrentHashMap<>();

    public void set(String scope, UUID scopeId, String name, Object value) {
        if (name == null || name.isBlank()) return;
        String key = name.trim().toLowerCase();
        Map<String, Object> map = resolveMap(scope, scopeId, true);
        if (map == null) return;
        if (value == null) {
            map.remove(key);
        } else {
            map.put(key, value);
        }
    }

    public Object get(String scope, UUID scopeId, String name) {
        if (name == null || name.isBlank()) return null;
        Map<String, Object> map = resolveMap(scope, scopeId, false);
        return map != null ? map.get(name.trim().toLowerCase()) : null;
    }

    public double getDouble(String scope, UUID scopeId, String name, double def) {
        Object v = get(scope, scopeId, name);
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s) {
            try { return Double.parseDouble(s); } catch (NumberFormatException ignored) {}
        }
        return def;
    }

    public void unset(String scope, UUID scopeId, String name) {
        if (name == null || name.isBlank()) return;
        Map<String, Object> map = resolveMap(scope, scopeId, false);
        if (map != null) {
            map.remove(name.trim().toLowerCase());
        }
    }

    public void clearEntity(UUID entityId) {
        if (entityId != null) {
            entityVars.remove(entityId);
        }
    }

    public void clearAll() {
        globalVars.clear();
        worldVars.clear();
        entityVars.clear();
    }

    public Location getLocation(String scope, UUID scopeId, String name) {
        Object v = get(scope, scopeId, name);
        return v instanceof Location loc ? loc.clone() : null;
    }

    public World getWorldSafe(Location loc) {
        return loc != null ? loc.getWorld() : null;
    }

    private Map<String, Object> resolveMap(String scope, UUID scopeId, boolean create) {
        String s = scope == null ? "caster" : scope.trim().toLowerCase();
        return switch (s) {
            case "global" -> globalVars;
            case "world" -> {
                if (scopeId == null) yield null;
                yield create ? worldVars.computeIfAbsent(scopeId, k -> new ConcurrentHashMap<>()) : worldVars.get(scopeId);
            }
            default -> {
                if (scopeId == null) yield null;
                yield create ? entityVars.computeIfAbsent(scopeId, k -> new ConcurrentHashMap<>()) : entityVars.get(scopeId);
            }
        };
    }
}
