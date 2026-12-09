package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.skill.model.SkillConfig;
import com.github.orenaidaucac.royItems.skill.model.TargeterSpec;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * Resolves MythicMobs-style entity and location targeters with safe default filtering,
 * {@code target}/{@code ignore} filters, {@code sort -> skipTargetsUpToIndex -> limit}, and {@code fallback}.
 */
public final class TargetResolver {

    public record TargetBatch(List<Entity> entities, List<Location> locations) {
        public boolean isEmpty() {
            return entities.isEmpty() && locations.isEmpty();
        }
    }

    private final RoyItems plugin;
    private final SkillVariableStore variableStore;
    private final ConditionEvaluator conditionEvaluator;
    private final SkillTickCache tickCache;
    private final SkillPerformanceMetrics metrics;

    public TargetResolver(RoyItems plugin, SkillVariableStore variableStore, ConditionEvaluator conditionEvaluator) {
        this(plugin, variableStore, conditionEvaluator, null, null);
    }

    public TargetResolver(
            RoyItems plugin,
            SkillVariableStore variableStore,
            ConditionEvaluator conditionEvaluator,
            SkillTickCache tickCache,
            SkillPerformanceMetrics metrics
    ) {
        this.plugin = plugin;
        this.variableStore = variableStore;
        this.conditionEvaluator = conditionEvaluator;
        this.tickCache = tickCache;
        this.metrics = metrics;
    }

    public TargetBatch resolve(TargeterSpec spec, SkillExecutionContext ctx, SkillConfig config, TargetBatch inherited) {
        TargeterSpec s = spec != null ? spec : TargeterSpec.DEFAULT_TARGET;
        TargetBatch raw = resolveRaw(s, ctx, config, inherited);

        List<Entity> filteredEntities = filterEntities(raw.entities(), s, ctx, config);
        List<Location> finalLocations = applyOffsets(raw.locations(), s);

        if (filteredEntities.isEmpty() && finalLocations.isEmpty() && s.fallback() != null) {
            return resolve(s.fallback(), ctx, config, inherited);
        }

        // Cap locations by maxTargetsPerTargeter too
        int maxCap = config.maxTargetsPerTargeter();
        if (s.limit() > 0) {
            maxCap = Math.min(maxCap, s.limit());
        }
        if (finalLocations.size() > maxCap) {
            finalLocations = finalLocations.subList(0, maxCap);
        }

        return new TargetBatch(filteredEntities, finalLocations);
    }

    private TargetBatch resolveRaw(TargeterSpec s, SkillExecutionContext ctx, SkillConfig config, TargetBatch inherited) {
        Player caster = ctx.getCaster();
        Location origin = ctx.getOrigin();
        if (caster == null && origin == null) {
            return new TargetBatch(List.of(), List.of());
        }
        Location casterLoc = caster != null ? caster.getLocation() : origin;
        World world = casterLoc.getWorld();
        Map<String, String> p = s.params();

        List<Entity> ents = new ArrayList<>();
        List<Location> locs = new ArrayList<>();

        switch (s.type()) {
            case "none" -> {}
            case "self" -> { if (caster != null) ents.add(caster); }
            case "trigger" -> { if (ctx.getTriggerEntity() != null) ents.add(ctx.getTriggerEntity()); }
            case "target" -> {
                Entity t = ctx.getPrimaryTarget();
                if (t == null && caster != null) {
                    RayTraceResult rt = world.rayTraceEntities(caster.getEyeLocation(), caster.getEyeLocation().getDirection(), 16.0,
                            e -> !e.equals(caster) && isDefaultValidEntity(e));
                    if (rt != null) t = rt.getHitEntity();
                }
                if (t != null) ents.add(t);
            }
            case "nearestplayer" -> {
                double r = getDouble(p, "radius", 32.0);
                Player best = null;
                double bestDist = Double.MAX_VALUE;
                for (Player pl : world.getPlayers()) {
                    if (pl.equals(caster)) continue;
                    double d = pl.getLocation().distanceSquared(casterLoc);
                    if (d <= r * r && d < bestDist) {
                        bestDist = d;
                        best = pl;
                    }
                }
                if (best != null) ents.add(best);
            }
            case "playerbyname" -> {
                Player pl = Bukkit.getPlayerExact(p.getOrDefault("name", ""));
                if (pl != null) ents.add(pl);
            }
            case "uniqueidentifier" -> {
                try {
                    Entity e = Bukkit.getEntity(UUID.fromString(p.getOrDefault("uuid", "")));
                    if (e != null) ents.add(e);
                } catch (IllegalArgumentException ignored) {}
            }
            case "playersinradius", "pir" -> {
                double r = getDouble(p, "radius", 10.0);
                ents.addAll(queryNearbyCached(world, casterLoc, r, "player", e -> e instanceof Player, config));
            }
            case "entitiesinradius", "eir" -> {
                double r = getDouble(p, "radius", 10.0);
                ents.addAll(queryNearbyCached(world, casterLoc, r, "entity", null, config));
            }
            case "mobsinradius", "mir" -> {
                double r = getDouble(p, "radius", 10.0);
                ents.addAll(queryNearbyCached(world, casterLoc, r, "mob", e -> e instanceof Mob, config));
            }
            case "livingincone" -> {
                double r = getDouble(p, "radius", 10.0);
                double angle = getDouble(p, "angle", 90.0);
                Vector dir = casterLoc.getDirection().normalize();
                double cosHalfAngle = Math.cos(Math.toRadians(angle / 2.0));
                for (Entity e : queryNearbyCached(world, casterLoc, r, "living", e -> e instanceof LivingEntity, config)) {
                    Vector to = e.getLocation().toVector().subtract(casterLoc.toVector());
                    if (to.lengthSquared() > 1e-8) {
                        to.normalize();
                        if (dir.dot(to) >= cosHalfAngle) ents.add(e);
                    }
                }
            }
            case "livinginline" -> {
                double r = getDouble(p, "radius", 12.0);
                double width = getDouble(p, "width", 1.5);
                double widthSq = width * width;
                Vector dir = casterLoc.getDirection().normalize();
                Location eye = caster != null ? caster.getEyeLocation() : casterLoc;
                for (Entity e : queryNearbyCached(world, eye, r, "living", e -> e instanceof LivingEntity, config)) {
                    Vector rel = e.getLocation().add(0, 0.9, 0).toVector().subtract(eye.toVector());
                    double proj = rel.dot(dir);
                    if (proj >= 0 && proj <= r) {
                        double perpSq = rel.lengthSquared() - proj * proj;
                        if (perpSq <= widthSq) ents.add(e);
                    }
                }
            }
            case "livinginworld" -> {
                for (LivingEntity le : world.getLivingEntities()) {
                    ents.add(le);
                    if (ents.size() >= config.maxTargetsPerTargeter() * 2) break;
                }
            }
            case "playersinworld" -> ents.addAll(world.getPlayers());
            case "playersonserver" -> ents.addAll(Bukkit.getOnlinePlayers());
            case "playersinring", "entitiesinring" -> {
                double minR = getDouble(p, "min", 3.0);
                double maxR = getDouble(p, "max", getDouble(p, "radius", 10.0));
                double minRSq = minR * minR;
                double maxRSq = maxR * maxR;
                boolean playersOnly = s.type().equals("playersinring");
                String cacheType = playersOnly ? "player" : "entity";
                Predicate<Entity> pred = playersOnly ? (e -> e instanceof Player) : null;
                for (Entity e : queryNearbyCached(world, casterLoc, maxR, cacheType, pred, config)) {
                    double dSq = e.getLocation().distanceSquared(casterLoc);
                    if (dSq >= minRSq && dSq <= maxRSq) ents.add(e);
                }
            }
            case "itemsinradius" -> {
                double r = getDouble(p, "radius", 10.0);
                for (Entity e : world.getNearbyEntities(casterLoc, r, r, r, e -> e instanceof Item)) {
                    ents.add(e);
                }
            }
            case "trackedplayers" -> {
                if (caster != null) ents.addAll(caster.getTrackedBy());
            }
            case "bound" -> {
                if (ctx.getTriggerEntity() != null) ents.add(ctx.getTriggerEntity());
            }

            // --- Single Location ---
            case "selflocation" -> locs.add(casterLoc.clone());
            case "selfeyelocation" -> locs.add(caster != null ? caster.getEyeLocation() : casterLoc.clone().add(0, 1.6, 0));
            case "forward" -> {
                double f = getDouble(p, "forward", 3.0);
                Location base = caster != null ? caster.getEyeLocation() : casterLoc;
                locs.add(base.add(base.getDirection().normalize().multiply(f)));
            }
            case "targetlocation" -> {
                if (ctx.getPrimaryTarget() != null) locs.add(ctx.getPrimaryTarget().getLocation());
                else if (caster != null) {
                    Block b = caster.getTargetBlockExact(32);
                    if (b != null) locs.add(b.getLocation().add(0.5, 1.0, 0.5));
                }
            }
            case "triggerlocation" -> {
                if (ctx.getTriggerEntity() != null) locs.add(ctx.getTriggerEntity().getLocation());
            }
            case "targetblock" -> {
                if (caster != null) {
                    int dist = (int) getDouble(p, "distance", 32.0);
                    Block b = caster.getTargetBlockExact(Math.min(64, Math.max(1, dist)));
                    if (b != null) locs.add(b.getLocation().add(0.5, 0.5, 0.5));
                }
            }
            case "buildplace" -> {
                if (caster != null) {
                    RayTraceResult rt = world.rayTraceBlocks(caster.getEyeLocation(), caster.getEyeLocation().getDirection(), 16.0);
                    if (rt != null && rt.getHitBlock() != null && rt.getHitBlockFace() != null) {
                        locs.add(rt.getHitBlock().getRelative(rt.getHitBlockFace()).getLocation().add(0.5, 0.0, 0.5));
                    }
                }
            }
            case "location" -> locs.add(new Location(world, getDouble(p, "x", casterLoc.getX()), getDouble(p, "y", casterLoc.getY()), getDouble(p, "z", casterLoc.getZ())));
            case "origin" -> { if (origin != null) locs.add(origin.clone()); }
            case "variablelocation" -> {
                String var = p.getOrDefault("var", "");
                Location vl = variableStore.getLocation("caster", caster != null ? caster.getUniqueId() : null, var);
                if (vl != null) locs.add(vl);
            }
            case "highestblock" -> locs.add(world.getHighestBlockAt(casterLoc).getLocation().add(0.5, 1.0, 0.5));
            case "obstructingblock" -> {
                if (caster != null) {
                    RayTraceResult rt = world.rayTraceBlocks(caster.getEyeLocation(), caster.getEyeLocation().getDirection(), 32.0);
                    if (rt != null && rt.getHitBlock() != null) locs.add(rt.getHitBlock().getLocation().add(0.5, 0.5, 0.5));
                }
            }
            case "spawnlocation" -> locs.add(world.getSpawnLocation());
            case "playerlocationbyname" -> {
                Player pl = Bukkit.getPlayerExact(p.getOrDefault("name", ""));
                if (pl != null) locs.add(pl.getLocation());
            }

            // --- Multi Location ---
            case "ring", "ringaroundorigin" -> {
                Location center = "ringaroundorigin".equals(s.type()) && origin != null ? origin : casterLoc;
                double r = getDouble(p, "radius", 4.0);
                int pts = (int) Math.min(36, Math.max(1, getDouble(p, "points", 12)));
                for (int i = 0; i < pts; i++) {
                    double a = (2 * Math.PI * i) / pts;
                    locs.add(center.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r));
                }
            }
            case "randomringpoint" -> {
                double r = getDouble(p, "radius", 4.0);
                double a = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
                locs.add(casterLoc.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r));
            }
            case "cone" -> {
                double r = getDouble(p, "radius", 6.0);
                int pts = (int) Math.min(24, Math.max(1, getDouble(p, "points", 8)));
                double yawRad = Math.toRadians(casterLoc.getYaw() + 90);
                for (int i = 0; i < pts; i++) {
                    double offset = ((double) i / Math.max(1, pts - 1) - 0.5) * Math.toRadians(60);
                    locs.add(casterLoc.clone().add(Math.cos(yawRad + offset) * r, 0, Math.sin(yawRad + offset) * r));
                }
            }
            case "sphere" -> {
                double r = getDouble(p, "radius", 4.0);
                int pts = (int) Math.min(32, Math.max(4, getDouble(p, "points", 16)));
                double golden = Math.PI * (3 - Math.sqrt(5));
                for (int i = 0; i < pts; i++) {
                    double y = 1 - (i / (double) (pts - 1)) * 2;
                    double rad = Math.sqrt(Math.max(0, 1 - y * y));
                    double theta = golden * i;
                    locs.add(casterLoc.clone().add(Math.cos(theta) * rad * r, y * r, Math.sin(theta) * rad * r));
                }
            }
            case "rectangle", "forwardwall" -> {
                double w = getDouble(p, "width", 4.0);
                double len = getDouble(p, "length", 4.0);
                locs.add(casterLoc.clone().add(-w / 2, 0, -len / 2));
                locs.add(casterLoc.clone().add(w / 2, 0, len / 2));
            }
            case "randomlocationsnearcaster", "randomlocationsneartargets" -> {
                double r = getDouble(p, "radius", 5.0);
                int amt = (int) Math.min(16, Math.max(1, getDouble(p, "amount", 5)));
                Location base = "randomlocationsneartargets".equals(s.type()) && ctx.getPrimaryTarget() != null
                        ? ctx.getPrimaryTarget().getLocation() : casterLoc;
                for (int i = 0; i < amt; i++) {
                    double dx = (ThreadLocalRandom.current().nextDouble() * 2 - 1) * r;
                    double dz = (ThreadLocalRandom.current().nextDouble() * 2 - 1) * r;
                    locs.add(base.clone().add(dx, 0, dz));
                }
            }
            case "playerlocationsinradius" -> {
                double r = getDouble(p, "radius", 10.0);
                for (Player pl : world.getPlayers()) {
                    if (pl.getLocation().distanceSquared(casterLoc) <= r * r) locs.add(pl.getLocation());
                }
            }
            case "blocksnearorigin", "blocksinradius" -> {
                Location base = "blocksnearorigin".equals(s.type()) && origin != null ? origin : casterLoc;
                int r = (int) Math.min(4, Math.max(1, getDouble(p, "radius", 2)));
                Block c = base.getBlock();
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        locs.add(c.getRelative(dx, 0, dz).getLocation());
                    }
                }
            }

            // --- Meta ---
            case "line" -> {
                Location to = ctx.getPrimaryTarget() != null ? ctx.getPrimaryTarget().getLocation() : casterLoc.clone().add(casterLoc.getDirection().multiply(8));
                int pts = (int) Math.min(20, Math.max(2, getDouble(p, "points", 8)));
                Vector step = to.toVector().subtract(casterLoc.toVector()).multiply(1.0 / pts);
                Location cur = casterLoc.clone();
                for (int i = 0; i <= pts; i++) {
                    locs.add(cur.clone());
                    cur.add(step);
                }
            }
            case "targetedtarget" -> { if (inherited != null) ents.addAll(inherited.entities()); }
            case "targetedlocation", "locationsoftargets" -> {
                if (inherited != null) {
                    locs.addAll(inherited.locations());
                    for (Entity e : inherited.entities()) locs.add(e.getLocation());
                }
            }
            case "livingneartargetlocation", "playersneartargetlocations" -> {
                double r = getDouble(p, "radius", 5.0);
                boolean playersOnly = "playersneartargetlocations".equals(s.type());
                Location base = ctx.getPrimaryTarget() != null ? ctx.getPrimaryTarget().getLocation() : casterLoc;
                for (Entity e : world.getNearbyEntities(base, r, r, r)) {
                    if (playersOnly && !(e instanceof Player)) continue;
                    if (e instanceof LivingEntity) ents.add(e);
                }
            }
            case "flooroftargets" -> {
                if (inherited != null) {
                    for (Entity e : inherited.entities()) {
                        locs.add(world.getHighestBlockAt(e.getLocation()).getLocation().add(0.5, 1.0, 0.5));
                    }
                }
            }
            case "blockvein" -> {
                if (caster != null) {
                    Block b = caster.getTargetBlockExact(8);
                    if (b != null) locs.add(b.getLocation());
                }
            }
            default -> {}
        }

        return new TargetBatch(ents, locs);
    }

    private List<Entity> filterEntities(List<Entity> raw, TargeterSpec s, SkillExecutionContext ctx, SkillConfig config) {
        if (raw.isEmpty()) return List.of();
        Player caster = ctx.getCaster();
        List<Entity> out = new ArrayList<>(raw.size());
        Set<UUID> seen = new HashSet<>();

        for (Entity e : raw) {
            if (e == null || !e.isValid() || !seen.add(e.getUniqueId())) continue;
            if (!matchesTargetIgnore(e, s, caster)) continue;
            if (!s.targetConditions().isEmpty()) {
                var outcome = conditionEvaluator.evaluateAll(s.targetConditions(), ctx, e, raw.size(), null);
                if (!outcome.passed()) continue;
            }
            out.add(e);
        }

        // Sort -> Skip -> Limit
        Location origin = caster != null ? caster.getLocation() : ctx.getOrigin();
        switch (s.sort()) {
            case RANDOM -> Collections.shuffle(out);
            case NEAREST -> {
                if (origin != null) {
                    out.sort(Comparator.comparingDouble(e -> e.getWorld().equals(origin.getWorld())
                            ? e.getLocation().distanceSquared(origin) : Double.MAX_VALUE));
                }
            }
            case FURTHEST -> {
                if (origin != null) {
                    out.sort(Comparator.comparingDouble((Entity e) -> e.getWorld().equals(origin.getWorld())
                            ? e.getLocation().distanceSquared(origin) : 0.0).reversed());
                }
            }
            case HIGHEST_HEALTH -> out.sort(Comparator.comparingDouble((Entity e) -> e instanceof LivingEntity le ? le.getHealth() : 0.0).reversed());
            case LOWEST_HEALTH -> out.sort(Comparator.comparingDouble(e -> e instanceof LivingEntity le ? le.getHealth() : Double.MAX_VALUE));
            case NONE -> {}
        }

        if (s.skipTargetsUpToIndex() > 0) {
            if (s.skipTargetsUpToIndex() >= out.size()) return List.of();
            out = new ArrayList<>(out.subList(s.skipTargetsUpToIndex(), out.size()));
        }

        int cap = config.maxTargetsPerTargeter();
        if (s.limit() > 0) cap = Math.min(cap, s.limit());
        if (out.size() > cap) {
            out = new ArrayList<>(out.subList(0, cap));
        }
        return out;
    }

    private boolean matchesTargetIgnore(Entity e, TargeterSpec s, Player caster) {
        boolean explicitSelf = "self".equals(s.type()) || s.targetFilters().contains("self");
        if (!explicitSelf && caster != null && e.equals(caster) && s.ignoreFilters().contains("self")) {
            return false;
        }
        if (e instanceof Player pl) {
            GameMode gm = pl.getGameMode();
            if ((gm == GameMode.CREATIVE && !s.targetFilters().contains("creative"))
                    || (gm == GameMode.SPECTATOR && !s.targetFilters().contains("spectator"))) {
                return false;
            }
        }
        if (!isDefaultValidEntity(e) && !s.targetFilters().contains("armorstand")) {
            return false;
        }
        if (e.hasMetadata("NPC") && !s.targetFilters().contains("npc")) {
            return false;
        }
        for (String ig : s.ignoreFilters()) {
            if (matchesFilterTag(e, ig, caster)) return false;
        }
        if (!s.targetFilters().isEmpty()) {
            boolean any = false;
            for (String tf : s.targetFilters()) {
                if (matchesFilterTag(e, tf, caster)) { any = true; break; }
            }
            if (!any) return false;
        }
        return true;
    }

    private boolean matchesFilterTag(Entity e, String tag, Player caster) {
        return switch (tag) {
            case "self" -> caster != null && e.equals(caster);
            case "player", "players" -> e instanceof Player;
            case "monster", "monsters" -> e instanceof Monster;
            case "animal", "animals" -> e instanceof Animals;
            case "villager", "villagers" -> e instanceof Villager;
            case "armorstand" -> e instanceof ArmorStand;
            case "living" -> e instanceof LivingEntity;
            case "creative" -> e instanceof Player pl && pl.getGameMode() == GameMode.CREATIVE;
            case "spectator" -> e instanceof Player pl && pl.getGameMode() == GameMode.SPECTATOR;
            case "vanilla" -> plugin.getIntegrationManager() == null
                    || plugin.getIntegrationManager().getMythicMobsHook() == null
                    || !plugin.getIntegrationManager().getMythicMobsHook().isMythicMob(e);
            case "mythic" -> plugin.getIntegrationManager() != null
                    && plugin.getIntegrationManager().getMythicMobsHook() != null
                    && plugin.getIntegrationManager().getMythicMobsHook().isMythicMob(e);
            default -> e.getType().name().equalsIgnoreCase(tag);
        };
    }

    private static boolean isDefaultValidEntity(Entity e) {
        return !(e instanceof ArmorStand
                || e instanceof Marker
                || e instanceof Display
                || e instanceof Interaction);
    }

    private List<Location> applyOffsets(List<Location> raw, TargeterSpec s) {
        if (raw.isEmpty()) return List.of();
        if (s.xOffset() == 0 && s.yOffset() == 0 && s.zOffset() == 0 && s.yawOffset() == 0 && s.pitchOffset() == 0) {
            return raw;
        }
        List<Location> out = new ArrayList<>(raw.size());
        for (Location l : raw) {
            Location c = l.clone().add(s.xOffset(), s.yOffset(), s.zOffset());
            c.setYaw(c.getYaw() + s.yawOffset());
            c.setPitch(c.getPitch() + s.pitchOffset());
            out.add(c);
        }
        return out;
    }

    private Collection<Entity> queryNearbyCached(
            World world,
            Location origin,
            double radius,
            String cacheType,
            Predicate<Entity> predicate,
            SkillConfig config
    ) {
        int ttl = config != null ? config.cache().targetQueryTtlTicks() : 0;
        if (tickCache != null && ttl > 0) {
            List<Entity> cached = tickCache.getCachedSpatial(origin, radius, cacheType, ttl);
            if (cached != null) {
                if (metrics != null) metrics.recordTargetCacheHit();
                return cached;
            }
            if (metrics != null) metrics.recordTargetCacheMiss();
        }
        Collection<Entity> fetched = predicate != null
                ? world.getNearbyEntities(origin, radius, radius, radius, predicate)
                : world.getNearbyEntities(origin, radius, radius, radius);
        if (tickCache != null && ttl > 0) {
            List<Entity> copy = fetched instanceof List<Entity> l ? l : new ArrayList<>(fetched);
            tickCache.putCachedSpatial(origin, radius, cacheType, copy, ttl);
            return copy;
        }
        return fetched;
    }

    private static double getDouble(Map<String, String> p, String key, double def) {
        String v = p.get(key);
        if (v == null || v.isBlank()) return def;
        try { return Double.parseDouble(v.trim()); } catch (NumberFormatException e) { return def; }
    }
}
