package com.github.orenaidaucac.royItems.dummy;

import com.github.orenaidaucac.royItems.core.text.TextUtility;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.EntityType;
import org.bukkit.util.BoundingBox;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Represents a real-entity Training Dummy with tracked DPS, Total Damage,
 * configurable TextDisplay hologram lines, anti-removal protection, and rate-limited self-healing.
 */
public class TrainingDummy {

    private final String id;
    private final Location location;
    private final String mobTypeName;
    private final EntityType entityType;
    private volatile UUID liveEntityUuid;
    private volatile UUID liveHologramUuid;

    // Rate-limited self-healing state (max 3 heals per 10s, then 30s backoff)
    private int healCountInWindow = 0;
    private long healWindowStartMs = 0L;
    private long healBackoffUntilMs = 0L;
    private boolean backoffWarned = false;

    // Settings
    private boolean lookAtPlayer = true;
    private double lookRange = 12.0;
    private double trackingRange = 48.0;
    private int sessionResetDelaySeconds = 5;
    private double dpsWindowSeconds = 5.0;
    private double dpsMinDurationSeconds = 1.0;

    // Hologram settings
    private boolean hologramEnabled = true;
    private double hologramOffsetY = 0.0; // 0.0 means calculate automatically by mob type
    private String billboardType = "CENTER";
    private boolean hologramShadow = true;
    private int hologramBackgroundColor = 0x40000000;
    private List<String> idleLines = new ArrayList<>();
    private List<String> activeLines = new ArrayList<>();
    private String critIndicator = " <gold>★CRIT!</gold>";

    // Per-player isolated combat tracking sessions
    public static final UUID ANONYMOUS_ATTACKER_UUID = new UUID(0L, 0L);

    public record HitSample(long timestampMs, double damage) {}

    public static final class PlayerCombatSession {
        private final Deque<HitSample> samples = new ArrayDeque<>();
        private long sessionStartTime = 0L;
        private long lastHitTime = 0L;
        private double totalDamage = 0.0;
        private double lastDamage = 0.0;
        private boolean lastCrit = false;
        private int hitCount = 0;
        private double dps = 0.0;
        private boolean active = false;

        public double getTotalDamage() { return totalDamage; }
        public double getLastDamage() { return lastDamage; }
        public boolean isLastCrit() { return lastCrit; }
        public int getHitCount() { return hitCount; }
        public double getDps() { return dps; }
        public long getLastHitTime() { return lastHitTime; }
        public boolean isActive() { return active; }
    }

    private final Map<UUID, PlayerCombatSession> playerSessions = new ConcurrentHashMap<>();
    private volatile UUID lastAttackerUuid = null;

    // Summary metrics (reflects most recent active attacker for shared hologram display)
    private double totalDamage = 0.0;
    private double lastDamage = 0.0;
    private boolean lastCrit = false;
    private int hitCount = 0;
    private long sessionStartTime = 0L;
    private long lastHitTime = 0L;
    private double dps = 0.0;
    private boolean wasActiveBefore = false;

    public TrainingDummy(String id, Location location, String mobTypeName, EntityType entityType) {
        this.id = id;
        this.location = location;
        this.mobTypeName = mobTypeName != null ? mobTypeName.toUpperCase() : "ZOMBIE";
        this.entityType = entityType != null ? entityType : EntityType.ZOMBIE;
        applyDefaults();
    }

    public void applyDefaults() {
        if (this.idleLines.isEmpty()) {
            this.idleLines = new ArrayList<>(getDefaultIdleLines());
        }
        if (this.activeLines.isEmpty()) {
            this.activeLines = new ArrayList<>(getDefaultActiveLines());
        }
    }

    public static List<String> getDefaultIdleLines() {
        return List.of(
                "<gradient:#FF512F:#DD2476>⚔ Training Dummy ({id}) ⚔</gradient>",
                "<gray>Type:</gray> <white>{mob_type}</white>",
                "<yellow>Hit to test Damage & DPS</yellow>"
        );
    }

    public static List<String> getDefaultActiveLines() {
        return List.of(
                "<gradient:#FF512F:#DD2476>⚔ Training Dummy ({id}) ⚔</gradient>",
                "<gray>DPS:</gray> <yellow><b>{dps}</b></yellow> <dark_gray>|</dark_gray> <gray>Total:</gray> <red><b>{total_damage}</b></red>",
                "<gray>Last:</gray> <green>+{last_damage}{crit}</green> <dark_gray>|</dark_gray> <gray>Hits:</gray> <aqua>{hits}</aqua>"
        );
    }

    public String getId() {
        return id;
    }

    public Location getLocation() {
        return location;
    }

    public String getMobTypeName() {
        return mobTypeName;
    }

    public EntityType getEntityType() {
        return entityType;
    }

    public UUID getLiveEntityUuid() {
        return liveEntityUuid;
    }

    public void setLiveEntityUuid(UUID liveEntityUuid) {
        this.liveEntityUuid = liveEntityUuid;
    }

    public UUID getLiveHologramUuid() {
        return liveHologramUuid;
    }

    public void setLiveHologramUuid(UUID liveHologramUuid) {
        this.liveHologramUuid = liveHologramUuid;
    }

    public Display.Billboard getBukkitBillboard() {
        if (billboardType == null) return Display.Billboard.CENTER;
        return switch (billboardType.trim().toUpperCase()) {
            case "FIXED" -> Display.Billboard.FIXED;
            case "VERTICAL" -> Display.Billboard.VERTICAL;
            case "HORIZONTAL" -> Display.Billboard.HORIZONTAL;
            default -> Display.Billboard.CENTER;
        };
    }

    public synchronized boolean tryAcquireHealSlot(long nowMs, int maxPerWindow, long windowMs, long backoffMs) {
        if (nowMs < healBackoffUntilMs) {
            return false;
        }
        if (nowMs - healWindowStartMs > windowMs) {
            healWindowStartMs = nowMs;
            healCountInWindow = 0;
            backoffWarned = false;
        }
        if (healCountInWindow >= maxPerWindow) {
            healBackoffUntilMs = nowMs + backoffMs;
            return false;
        }
        healCountInWindow++;
        return true;
    }

    public synchronized boolean shouldWarnBackoff() {
        if (!backoffWarned) {
            backoffWarned = true;
            return true;
        }
        return false;
    }

    public boolean isLookAtPlayer() {
        return lookAtPlayer;
    }

    public void setLookAtPlayer(boolean lookAtPlayer) {
        this.lookAtPlayer = lookAtPlayer;
    }

    public double getLookRange() {
        return lookRange;
    }

    public void setLookRange(double lookRange) {
        this.lookRange = lookRange;
    }

    public double getTrackingRange() {
        return trackingRange;
    }

    public void setTrackingRange(double trackingRange) {
        this.trackingRange = trackingRange;
    }

    public int getSessionResetDelaySeconds() {
        return sessionResetDelaySeconds;
    }

    public void setSessionResetDelaySeconds(int sessionResetDelaySeconds) {
        this.sessionResetDelaySeconds = Math.max(1, sessionResetDelaySeconds);
    }

    public boolean isHologramEnabled() {
        return hologramEnabled;
    }

    public void setHologramEnabled(boolean hologramEnabled) {
        this.hologramEnabled = hologramEnabled;
    }

    public double getHologramOffsetY() {
        return hologramOffsetY;
    }

    public void setHologramOffsetY(double hologramOffsetY) {
        this.hologramOffsetY = hologramOffsetY;
    }

    public String getBillboardType() {
        return billboardType;
    }

    public void setBillboardType(String billboardType) {
        this.billboardType = billboardType != null ? billboardType : "CENTER";
    }

    public byte getBillboardByte() {
        if (billboardType == null) return (byte) 3;
        return switch (billboardType.trim().toUpperCase()) {
            case "FIXED" -> (byte) 0;
            case "VERTICAL" -> (byte) 1;
            case "HORIZONTAL" -> (byte) 2;
            case "CENTER" -> (byte) 3;
            default -> (byte) 3;
        };
    }

    public boolean isHologramShadow() {
        return hologramShadow;
    }

    public void setHologramShadow(boolean hologramShadow) {
        this.hologramShadow = hologramShadow;
    }

    public int getHologramBackgroundColor() {
        return hologramBackgroundColor;
    }

    public void setHologramBackgroundColor(int hologramBackgroundColor) {
        this.hologramBackgroundColor = hologramBackgroundColor;
    }

    public List<String> getIdleLines() {
        return idleLines;
    }

    public void setIdleLines(List<String> idleLines) {
        if (idleLines != null && !idleLines.isEmpty()) {
            this.idleLines = new ArrayList<>(idleLines);
        }
    }

    public List<String> getActiveLines() {
        return activeLines;
    }

    public void setActiveLines(List<String> activeLines) {
        if (activeLines != null && !activeLines.isEmpty()) {
            this.activeLines = new ArrayList<>(activeLines);
        }
    }

    public String getCritIndicator() {
        return critIndicator;
    }

    public void setCritIndicator(String critIndicator) {
        this.critIndicator = critIndicator != null ? critIndicator : " <gold>★CRIT!</gold>";
    }

    public double getTotalDamage() {
        return totalDamage;
    }

    public double getLastDamage() {
        return lastDamage;
    }

    public boolean isLastCrit() {
        return lastCrit;
    }

    public int getHitCount() {
        return hitCount;
    }

    public double getDps() {
        return dps;
    }

    public long getLastHitTime() {
        return lastHitTime;
    }

    public double getDpsWindowSeconds() {
        return dpsWindowSeconds;
    }

    public void setDpsWindowSeconds(double dpsWindowSeconds) {
        this.dpsWindowSeconds = Math.max(0.5, dpsWindowSeconds);
    }

    public double getDpsMinDurationSeconds() {
        return dpsMinDurationSeconds;
    }

    public void setDpsMinDurationSeconds(double dpsMinDurationSeconds) {
        this.dpsMinDurationSeconds = Math.max(0.1, dpsMinDurationSeconds);
    }

    public PlayerCombatSession getPlayerSession(UUID playerUuid) {
        if (playerUuid == null) return null;
        return playerSessions.get(playerUuid);
    }

    public synchronized void removePlayerSession(UUID playerUuid) {
        if (playerUuid == null) return;
        playerSessions.remove(playerUuid);
        if (playerUuid.equals(lastAttackerUuid)) {
            lastAttackerUuid = null;
        }
    }

    public synchronized void clearSessions() {
        playerSessions.clear();
        lastAttackerUuid = null;
        wasActiveBefore = false;
        totalDamage = 0.0;
        lastDamage = 0.0;
        lastCrit = false;
        hitCount = 0;
        dps = 0.0;
        sessionStartTime = 0L;
        lastHitTime = 0L;
    }

    public boolean isSessionActive() {
        return isSessionActive(System.currentTimeMillis());
    }

    public boolean isSessionActive(long nowMs) {
        if (hitCount == 0) return false;
        long resetDelayMillis = Math.max(1, sessionResetDelaySeconds) * 1000L;
        return (nowMs - lastHitTime <= resetDelayMillis);
    }

    /**
     * Checks if the session expired or if sliding-window DPS decayed since the last tick check.
     * Used by the ticker to update hologram lines and transition back to idle lines.
     */
    public synchronized boolean checkSessionExpiration() {
        return checkSessionExpiration(System.currentTimeMillis());
    }

    public synchronized boolean checkSessionExpiration(long nowMs) {
        long resetDelayMillis = Math.max(1, sessionResetDelaySeconds) * 1000L;
        long windowMillis = Math.max(500L, Math.round(dpsWindowSeconds * 1000.0));

        // Clean up expired per-player sessions to prevent memory retention
        playerSessions.entrySet().removeIf(entry -> (nowMs - entry.getValue().lastHitTime) > resetDelayMillis);

        boolean active = isSessionActive(nowMs);
        if (!active && wasActiveBefore) {
            wasActiveBefore = false;
            totalDamage = 0.0;
            lastDamage = 0.0;
            lastCrit = false;
            hitCount = 0;
            dps = 0.0;
            lastAttackerUuid = null;
            return true; // Transitioned from active to idle
        }

        // Refresh sliding-window decay for the currently displayed attacker
        if (active && lastAttackerUuid != null) {
            PlayerCombatSession current = playerSessions.get(lastAttackerUuid);
            if (current != null) {
                double prevDps = dps;
                recomputeSessionDps(current, nowMs, windowMillis);
                dps = current.dps;
                return Math.abs(prevDps - dps) >= 0.05;
            }
        }
        return false;
    }

    /**
     * Records damage dealt to the dummy for a specific attacker, computing sliding-window DPS.
     */
    public synchronized void recordHit(double damage, boolean isCrit) {
        recordHit(ANONYMOUS_ATTACKER_UUID, damage, isCrit, System.currentTimeMillis());
    }

    public synchronized void recordHit(UUID attackerUuid, double damage, boolean isCrit) {
        recordHit(attackerUuid, damage, isCrit, System.currentTimeMillis());
    }

    public synchronized void recordHit(UUID attackerUuid, double damage, boolean isCrit, long nowMs) {
        if (Double.isNaN(damage) || Double.isInfinite(damage) || damage < 0.0) return;

        UUID key = attackerUuid != null ? attackerUuid : ANONYMOUS_ATTACKER_UUID;
        long resetDelayMillis = Math.max(1, sessionResetDelaySeconds) * 1000L;
        long windowMillis = Math.max(500L, Math.round(dpsWindowSeconds * 1000.0));

        PlayerCombatSession s = playerSessions.computeIfAbsent(key, k -> new PlayerCombatSession());
        if (!s.active || (nowMs - s.lastHitTime) > resetDelayMillis) {
            s.samples.clear();
            s.sessionStartTime = nowMs;
            s.totalDamage = 0.0;
            s.hitCount = 0;
            s.active = true;
        }

        s.samples.addLast(new HitSample(nowMs, damage));
        s.totalDamage += damage;
        s.hitCount++;
        s.lastDamage = damage;
        s.lastCrit = isCrit;
        s.lastHitTime = nowMs;
        recomputeSessionDps(s, nowMs, windowMillis);

        this.lastAttackerUuid = key;
        this.totalDamage = s.totalDamage;
        this.lastDamage = s.lastDamage;
        this.lastCrit = s.lastCrit;
        this.hitCount = s.hitCount;
        this.sessionStartTime = s.sessionStartTime;
        this.lastHitTime = s.lastHitTime;
        this.dps = s.dps;
        this.wasActiveBefore = true;
    }

    private void recomputeSessionDps(PlayerCombatSession s, long nowMs, long windowMillis) {
        while (!s.samples.isEmpty() && (nowMs - s.samples.peekFirst().timestampMs()) > windowMillis) {
            s.samples.pollFirst();
        }
        double windowDamage = 0.0;
        for (HitSample sample : s.samples) {
            windowDamage += sample.damage();
        }
        double elapsedSec = Math.max(dpsMinDurationSeconds, (nowMs - s.sessionStartTime) / 1000.0);
        elapsedSec = Math.min(dpsWindowSeconds, elapsedSec);
        s.dps = elapsedSec > 0.0 ? (windowDamage / elapsedSec) : 0.0;
    }

    /**
     * Generates Adventure Component text for the Text Display hologram.
     * Supports MiniMessage, Hex, and Legacy color codes across all lines.
     */
    public Component getHologramText() {
        boolean active = isSessionActive();
        List<String> lines = active ? activeLines : idleLines;
        if (lines == null || lines.isEmpty()) {
            lines = active ? getDefaultActiveLines() : getDefaultIdleLines();
        }

        String critReplacement = (lastCrit && active) ? critIndicator : "";
        String dpsStr = formatNumber(dps);
        String totalDmgStr = formatNumber(totalDamage);
        String lastDmgStr = formatNumber(lastDamage);
        String hitsStr = String.valueOf(hitCount);

        List<Component> componentLines = new ArrayList<>();
        for (String rawLine : lines) {
            String processed = rawLine
                    .replace("{id}", id)
                    .replace("{mob_type}", mobTypeName)
                    .replace("{dps}", dpsStr)
                    .replace("{total_damage}", totalDmgStr)
                    .replace("{last_damage}", lastDmgStr)
                    .replace("{crit}", critReplacement)
                    .replace("{hits}", hitsStr);

            componentLines.add(TextUtility.format(processed, false));
        }

        Component combined = Component.empty();
        for (int i = 0; i < componentLines.size(); i++) {
            if (i > 0) combined = combined.append(Component.newline());
            combined = combined.append(componentLines.get(i));
        }
        return combined;
    }

    /**
     * Formats numbers cleanly: integers without trailing zeros (e.g. "6"),
     * fractions with 1 decimal digit (e.g. "6.5").
     */
    public static String formatNumber(double value) {
        if (Math.abs(value - Math.round(value)) < 0.001) {
            return String.format(Locale.US, "%,d", Math.round(value));
        } else {
            return String.format(Locale.US, "%,.1f", value);
        }
    }

    /**
     * Calculates height offset for the hologram above the mob's feet.
     */
    public double getHologramHeight() {
        if (hologramOffsetY > 0.001) {
            return hologramOffsetY;
        }
        String type = mobTypeName;
        if (type.contains("GOLEM") || type.contains("WARDEN") || type.contains("RAVAGER")) {
            return 3.0;
        }
        if (type.contains("ENDERMAN")) {
            return 3.1;
        }
        if (type.contains("SLIME") || type.contains("PIG") || type.contains("SHEEP") || type.contains("CHICKEN")) {
            return 1.4;
        }
        return 2.2;
    }

    /**
     * Gets the full bounding box of the dummy (mob model + hologram text).
     */
    public BoundingBox getBoundingBox() {
        Location dLoc = location;
        double height = getHologramHeight() + 0.6;
        return new BoundingBox(
                dLoc.getX() - 0.7, dLoc.getY(), dLoc.getZ() - 0.7,
                dLoc.getX() + 0.7, dLoc.getY() + height, dLoc.getZ() + 0.7
        );
    }
}
