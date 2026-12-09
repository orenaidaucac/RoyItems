package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.platform.PlatformScheduler;
import com.github.orenaidaucac.royItems.skill.model.*;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Core execution engine for Custom Skills.
 * Handles chance rolls, cooldowns, conditions, recursion guards, sequential delays,
 * repeating/interval tasks, particle culling, and clean shutdown/reload cancellation.
 */
public final class SkillExecutor {

    private final RoyItems plugin;
    private final SkillRegistryProvider registry;
    private final SkillVariableStore variableStore;
    private final SkillCooldownManager cooldownManager;
    private final ConditionEvaluator conditionEvaluator;
    private final TargetResolver targetResolver;
    private final TemporaryBlockTracker tempBlockTracker;

    private final MechanicTier1Handler tier1Handler;
    private final MechanicTier2Handler tier2Handler;
    private final MechanicTier3Handler tier3Handler;

    private final Map<UUID, Set<PlatformScheduler.TaskHandle>> activeTasks = new ConcurrentHashMap<>();
    private final Set<String> warnedRecursion = ConcurrentHashMap.newKeySet();
    private final SkillTickCache tickCache = new SkillTickCache();
    private final AdaptiveSkillQualityController qualityController = new AdaptiveSkillQualityController();
    private final SkillPerformanceMetrics metrics = new SkillPerformanceMetrics();
    private final SkillPlayerVisualPreferences visualPreferences;
    private final AtomicInteger totalActiveTasks = new AtomicInteger(0);
    private PlatformScheduler.TaskHandle qualitySamplerTask;

    public interface SkillRegistryProvider {
        SkillDefinition getSkill(String id);
        SkillConfig getConfig();
        Collection<SkillDefinition> getAllSkills();
    }

    public SkillExecutor(
            RoyItems plugin,
            SkillRegistryProvider registry,
            SkillVariableStore variableStore,
            SkillCooldownManager cooldownManager,
            TemporaryBlockTracker tempBlockTracker
    ) {
        this.plugin = plugin;
        this.registry = registry;
        this.variableStore = variableStore;
        this.cooldownManager = cooldownManager;
        this.tempBlockTracker = tempBlockTracker;
        this.visualPreferences = new SkillPlayerVisualPreferences(plugin);
        this.conditionEvaluator = new ConditionEvaluator(plugin, variableStore, cooldownManager, tickCache);
        this.targetResolver = new TargetResolver(plugin, variableStore, conditionEvaluator, tickCache, metrics);
        this.tier1Handler = new MechanicTier1Handler(plugin, this, variableStore);
        this.tier2Handler = new MechanicTier2Handler(plugin, this, variableStore, cooldownManager);
        this.tier3Handler = new MechanicTier3Handler(plugin, this, variableStore, tempBlockTracker);
        if (plugin != null && plugin.isEnabled() && plugin.getPlatformScheduler() != null) {
            this.qualitySamplerTask = plugin.getPlatformScheduler().runGlobalTimerHandle(
                    h -> qualityController.sampleServerLoad(registry.getConfig()), 20L, 20L);
        }
    }

    public SkillConfig getConfig() {
        return registry.getConfig();
    }

    public boolean executeSkill(SkillDefinition skill, SkillExecutionContext ctx) {
        if (skill == null || !skill.valid() || ctx == null || ctx.getCaster() == null) return false;
        Player caster = ctx.getCaster();
        if (!caster.isOnline()) return false;
        SkillConfig cfg = registry.getConfig();
        if (!cfg.enabled()) return false;

        // Recursion guard
        String lowerId = skill.id().toLowerCase(Locale.ROOT);
        if (ctx.getRecursionDepth() > cfg.maxRecursionDepth()) {
            if (warnedRecursion.add(lowerId)) {
                plugin.getLogger().warning("[CustomSkills] Blocked skill '" + skill.id() + "' at recursion depth "
                        + ctx.getRecursionDepth() + " (max=" + cfg.maxRecursionDepth() + ").");
            }
            return false;
        }

        // Skill-level cooldown check
        if (cooldownManager.isSkillOnCooldown(caster.getUniqueId(), lowerId)) {
            return false;
        }

        // Chance roll (0.0 - 100.0)
        double chance = skill.evaluateChance(ctx);
        if (chance <= 0.0 || (chance < 100.0 && ThreadLocalRandom.current().nextDouble(100.0) >= chance)) {
            return false;
        }

        // Conditions: caster -> trigger -> target
        var casterCond = conditionEvaluator.evaluateAll(skill.conditions(), ctx, null, 0, this);
        if (casterCond.replaceSkill() && casterCond.castSkill() != null) {
            return executeSubSkill(casterCond.castSkill(), ctx, casterCond.powerMultiplier());
        }
        if (!casterCond.passed()) return false;

        var triggerCond = conditionEvaluator.evaluateAll(skill.triggerConditions(), ctx, ctx.getTriggerEntity(), 0, this);
        if (!triggerCond.passed()) return false;

        var targetCond = conditionEvaluator.evaluateAll(skill.targetConditions(), ctx, ctx.getPrimaryTarget(), 0, this);
        if (!targetCond.passed()) return false;

        ctx.setPowerMultiplier(ctx.getPowerMultiplier() * casterCond.powerMultiplier() * triggerCond.powerMultiplier() * targetCond.powerMultiplier());

        double skillCd = skill.evaluateCooldownSeconds(ctx.getLevel());
        if (skillCd > 0.0) {
            cooldownManager.setSkillCooldown(caster.getUniqueId(), lowerId, skillCd);
        }

        metrics.recordSkillExecution(lowerId);
        if (ctx.getRecursionDepth() == 0 && !tickCache.allowVisualForSkill(caster.getUniqueId(), lowerId, cfg.visualThrottleMs())) {
            ctx.setCosmeticsAllowed(false);
        }

        executeEffectSequence(skill, skill.effects(), 0, ctx, null);
        if (plugin instanceof com.github.orenaidaucac.royItems.RoyItems ri && ri.getCosmeticPetManager() != null) {
            ri.getCosmeticPetManager().triggerSkillReaction(caster);
        }
        return true;
    }

    public boolean executeSubSkill(String skillId, SkillExecutionContext parentCtx, double extraPower) {
        if (skillId == null || skillId.isBlank()) return false;
        SkillDefinition sub = registry.getSkill(skillId.trim());
        if (sub == null || !sub.valid()) return false;
        if (parentCtx.getActiveSkillChain().contains(sub.id().toLowerCase(Locale.ROOT))) {
            if (warnedRecursion.add("cycle:" + sub.id())) {
                plugin.getLogger().warning("[CustomSkills] Prevented cyclic Skill call to '" + sub.id() + "'.");
            }
            return false;
        }
        return executeSkill(sub, parentCtx.childForSkill(sub.id(), extraPower));
    }

    public void executeEffectSequence(
            SkillDefinition skill,
            List<EffectLineSpec> effects,
            int startIndex,
            SkillExecutionContext ctx,
            TargetResolver.TargetBatch inherited
    ) {
        if (ctx.isCancelled() || ctx.getCaster() == null || !ctx.getCaster().isOnline() || !plugin.isEnabled()) {
            return;
        }
        for (int i = startIndex; i < effects.size(); i++) {
            if (ctx.isCancelled()) return;
            EffectLineSpec eff = effects.get(i);
            String canonical = MechanicCatalog.canonicalize(eff.mechanic());

            if ("delay".equals(canonical) || "wait".equals(canonical)) {
                int ticks = (int) Math.max(1, Math.round(evalNumeric(eff, "ticks", evalNumeric(eff, "amount", 20.0, ctx, null), ctx, null)));
                final int nextIdx = i + 1;
                schedulePlayerTask(ctx.getCaster(), ticks, () -> executeEffectSequence(skill, effects, nextIdx, ctx, inherited));
                return;
            }

            if ("cancelskill".equals(canonical)) {
                if (checkInlineCasterAndTrigger(eff, ctx)) {
                    ctx.setCancelled(true);
                    return;
                }
                continue;
            }

            runSingleEffectLine(skill, eff, ctx, inherited);
        }
    }

    private void runSingleEffectLine(
            SkillDefinition skill,
            EffectLineSpec eff,
            SkillExecutionContext ctx,
            TargetResolver.TargetBatch inherited
    ) {
        Player caster = ctx.getCaster();
        if (caster == null || !caster.isOnline()) return;
        SkillConfig cfg = registry.getConfig();

        // Effect-level cooldown
        if (eff.cooldownExpr() != null) {
            double cd = eff.cooldownExpr().evaluate(ctx.mathLookup(ctx.getPrimaryTarget(), variableStore));
            String effKey = (skill != null ? skill.id() : "inline") + ":" + eff.lineNumber();
            if (cd > 0 && cooldownManager.isEffectOnCooldown(caster.getUniqueId(), effKey)) {
                return;
            }
            if (cd > 0) {
                cooldownManager.setEffectCooldown(caster.getUniqueId(), effKey, cd);
            }
        }

        if (!checkInlineCasterAndTrigger(eff, ctx)) return;

        Runnable runner = () -> {
            if (ctx.isCancelled() || !caster.isOnline() || !plugin.isEnabled()) return;
            if (eff.repeat() > 0 && eff.repeatIntervalTicks() > 0) {
                runRepeatingEffect(eff, ctx, inherited, cfg);
            } else {
                int totalImmediate = Math.max(1, eff.repeat() + 1);
                for (int r = 1; r <= totalImmediate; r++) {
                    ctx.setIteration(r);
                    dispatchOnce(eff, ctx, inherited, cfg);
                }
            }
        };

        if (eff.delayTicks() > 0) {
            schedulePlayerTask(caster, eff.delayTicks(), runner);
        } else {
            runner.run();
        }
    }

    private void runRepeatingEffect(
            EffectLineSpec eff,
            SkillExecutionContext ctx,
            TargetResolver.TargetBatch inherited,
            SkillConfig cfg
    ) {
        Player caster = ctx.getCaster();
        if (!canStartPlayerTask(caster.getUniqueId(), cfg)) return;

        final int totalRuns = eff.repeat() + 1;
        final int[] count = {0};
        final TargetResolver.TargetBatch[] cachedBatch = {null};

        PlatformScheduler.TaskHandle handle = plugin.getPlatformScheduler().runEntityTimer(caster, taskHandle -> {
            if (!caster.isOnline() || ctx.isCancelled() || !plugin.isEnabled() || count[0] >= totalRuns) {
                taskHandle.cancel();
                untrackTask(caster.getUniqueId(), taskHandle);
                return;
            }
            count[0]++;
            ctx.setIteration(count[0]);
            if (cachedBatch[0] == null || (eff.targetIntervalTicks() > 0 && (count[0] - 1) % Math.max(1, eff.targetIntervalTicks() / Math.max(1, eff.repeatIntervalTicks())) == 0)) {
                cachedBatch[0] = targetResolver.resolve(eff.targeter(), ctx, cfg, inherited);
            }
            dispatchToResolved(eff, ctx, cachedBatch[0], cfg);
        }, 0L, eff.repeatIntervalTicks());

        trackTask(caster.getUniqueId(), handle);
    }

    public void dispatchOnce(EffectLineSpec eff, SkillExecutionContext ctx, TargetResolver.TargetBatch inherited, SkillConfig cfg) {
        TargetResolver.TargetBatch batch = targetResolver.resolve(eff.targeter(), ctx, cfg, inherited);
        dispatchToResolved(eff, ctx, batch, cfg);
    }

    private void dispatchToResolved(EffectLineSpec eff, SkillExecutionContext ctx, TargetResolver.TargetBatch batch, SkillConfig cfg) {
        String canonical = MechanicCatalog.canonicalize(eff.mechanic());
        if (!ctx.isCosmeticsAllowed() && isCosmeticMechanic(canonical)) {
            metrics.recordVisualThrottled();
            return;
        }

        // Filter target-scoped inline conditions (?@...) without stream allocation
        List<ConditionSpec> inline = eff.inlineConditions();
        List<ConditionSpec> targetConds = null;
        if (!inline.isEmpty()) {
            for (int i = 0; i < inline.size(); i++) {
                ConditionSpec c = inline.get(i);
                if (c instanceof ConditionSpec.Atom a && a.scope() == ConditionSpec.Scope.TARGET) {
                    if (targetConds == null) targetConds = new ArrayList<>(inline.size());
                    targetConds.add(c);
                }
            }
        }

        List<Entity> validEntities = batch.entities();
        if (targetConds != null && !validEntities.isEmpty()) {
            List<Entity> filtered = new ArrayList<>(validEntities.size());
            int total = validEntities.size();
            for (int i = 0; i < total; i++) {
                Entity e = validEntities.get(i);
                if (e != null && e.isValid() && conditionEvaluator.evaluateAll(targetConds, ctx, e, total, this).passed()) {
                    filtered.add(e);
                }
            }
            validEntities = filtered;
        }
        if (targetConds != null && validEntities.isEmpty() && batch.locations().isEmpty()) {
            return;
        }

        TargetResolver.TargetBatch finalBatch = new TargetResolver.TargetBatch(validEntities, batch.locations());
        int tier = MechanicCatalog.getTier(canonical);
        double linePower = ctx.getPowerMultiplier() * eff.powerExpr().evaluate(ctx.mathLookup(ctx.getPrimaryTarget(), variableStore));
        int totalTargets = Math.max(1, finalBatch.entities().size() + finalBatch.locations().size());
        if (eff.splitPower()) {
            linePower /= totalTargets;
        }

        if (tier == 1) {
            tier1Handler.execute(canonical, eff, ctx, finalBatch, linePower);
        } else if (tier == 2) {
            tier2Handler.execute(canonical, eff, ctx, finalBatch, linePower);
        } else if (tier == 3) {
            tier3Handler.execute(canonical, eff, ctx, finalBatch, linePower, cfg);
        }
    }

    private boolean checkInlineCasterAndTrigger(EffectLineSpec eff, SkillExecutionContext ctx) {
        List<ConditionSpec> inline = eff.inlineConditions();
        if (inline.isEmpty()) return true;
        List<ConditionSpec> nonTarget = null;
        for (int i = 0; i < inline.size(); i++) {
            ConditionSpec c = inline.get(i);
            if (!(c instanceof ConditionSpec.Atom a && a.scope() == ConditionSpec.Scope.TARGET)) {
                if (nonTarget == null) nonTarget = new ArrayList<>(inline.size());
                nonTarget.add(c);
            }
        }
        if (nonTarget == null) return true;
        return conditionEvaluator.evaluateAll(nonTarget, ctx, null, 0, this).passed();
    }

    public double evalNumeric(EffectLineSpec eff, String key, double def, SkillExecutionContext ctx, Entity target) {
        var expr = eff.compiledNumericParams().get(key.toLowerCase(Locale.ROOT));
        if (expr == null) {
            String raw = eff.params().get(key.toLowerCase(Locale.ROOT));
            if (raw == null || raw.isBlank()) return def;
            try { return Double.parseDouble(raw.trim()); } catch (NumberFormatException e) { return def; }
        }
        return expr.evaluate(ctx.mathLookup(target, variableStore));
    }

    public void spawnParticleOptimized(Location loc, Particle particle, int requestedCount, double ox, double oy, double oz, double speed, Object data) {
        if (loc == null || loc.getWorld() == null || particle == null) return;
        SkillConfig cfg = registry.getConfig();
        double qualityScale = qualityController.getParticleScale(cfg);
        int baseScaled = (int) Math.max(1, Math.round(requestedCount * qualityScale));
        int baseCount = Math.min(cfg.maxParticlesPerEffect(), baseScaled);
        double maxDistSq = cfg.particleViewDistance() * cfg.particleViewDistance();
        Object safeData = resolveSafeParticleData(particle, data, loc);
        SkillConfig.LodConfig lod = cfg.lod();
        double nearSq = lod.nearDistance() * lod.nearDistance();
        double midSq = lod.midDistance() * lod.midDistance();

        for (Player viewer : loc.getWorld().getPlayers()) {
            double distSq = viewer.getLocation().distanceSquared(loc);
            if (distSq > maxDistSq) continue;
            var pref = visualPreferences.getLevel(viewer);
            if (pref == SkillPlayerVisualPreferences.VisualLevel.OFF) {
                metrics.recordParticlesCulled(baseCount);
                continue;
            }
            double lodScale = 1.0;
            if (lod.enabled()) {
                if (distSq > midSq) lodScale = lod.farScale();
                else if (distSq > nearSq) lodScale = lod.midScale();
            }
            int desired = (int) Math.round(baseCount * pref.getScale() * lodScale);
            if (desired <= 0) {
                metrics.recordParticlesCulled(baseCount);
                continue;
            }
            int allowed = tickCache.consumeViewerParticleBudget(viewer.getUniqueId(), desired, cfg.viewerParticleBudgetPerTick());
            if (allowed < baseCount) {
                metrics.recordParticlesCulled(baseCount - allowed);
            }
            if (allowed <= 0) continue;
            try {
                if (safeData != null) {
                    viewer.spawnParticle(particle, loc, allowed, ox, oy, oz, speed, safeData);
                } else {
                    viewer.spawnParticle(particle, loc, allowed, ox, oy, oz, speed);
                }
                metrics.recordParticlesDispatched(allowed);
            } catch (IllegalArgumentException ignored) {}
        }
    }

    /**
     * Renders a precomputed unit-coordinate shape ({@code [x0,y0,z0,...]}) with one-pass viewer filtering,
     * distance LOD, adaptive quality scaling, per-viewer budget, and zero per-point Location allocations.
     */
    public void spawnParticleShape(
            Location center,
            Particle particle,
            double[] unitCoords,
            double scaleX,
            double scaleY,
            double scaleZ,
            double yBaseOffset,
            Object data
    ) {
        if (center == null || center.getWorld() == null || particle == null || unitCoords == null || unitCoords.length < 3) return;
        SkillConfig cfg = registry.getConfig();
        double qualityScale = qualityController.getParticleScale(cfg);
        double maxDistSq = cfg.particleViewDistance() * cfg.particleViewDistance();
        Object safeData = resolveSafeParticleData(particle, data, center);
        SkillConfig.LodConfig lod = cfg.lod();
        double nearSq = lod.nearDistance() * lod.nearDistance();
        double midSq = lod.midDistance() * lod.midDistance();

        int totalPoints = unitCoords.length / 3;
        double cx = center.getX();
        double cy = center.getY() + yBaseOffset;
        double cz = center.getZ();
        Location scratch = new Location(center.getWorld(), cx, cy, cz);

        for (Player viewer : center.getWorld().getPlayers()) {
            double distSq = viewer.getLocation().distanceSquared(center);
            if (distSq > maxDistSq) continue;
            var pref = visualPreferences.getLevel(viewer);
            if (pref == SkillPlayerVisualPreferences.VisualLevel.OFF) {
                metrics.recordParticlesCulled(totalPoints);
                continue;
            }
            double lodScale = 1.0;
            if (lod.enabled()) {
                if (distSq > midSq) lodScale = lod.farScale();
                else if (distSq > nearSq) lodScale = lod.midScale();
            }
            double combinedScale = Math.max(0.0, Math.min(1.0, qualityScale * pref.getScale() * lodScale));
            if (combinedScale <= 0.0) {
                metrics.recordParticlesCulled(totalPoints);
                continue;
            }
            int stride = Math.max(1, (int) Math.round(1.0 / combinedScale));
            int sampledCount = (totalPoints + stride - 1) / stride;
            int allowed = tickCache.consumeViewerParticleBudget(viewer.getUniqueId(), sampledCount, cfg.viewerParticleBudgetPerTick());
            if (allowed < totalPoints) {
                metrics.recordParticlesCulled(totalPoints - allowed);
            }
            if (allowed <= 0) continue;

            int sent = 0;
            for (int i = 0; i < totalPoints && sent < allowed; i += stride) {
                int base = i * 3;
                scratch.setX(cx + unitCoords[base] * scaleX);
                scratch.setY(cy + unitCoords[base + 1] * scaleY);
                scratch.setZ(cz + unitCoords[base + 2] * scaleZ);
                try {
                    if (safeData != null) {
                        viewer.spawnParticle(particle, scratch, 1, 0, 0, 0, 0, safeData);
                    } else {
                        viewer.spawnParticle(particle, scratch, 1, 0, 0, 0, 0);
                    }
                    sent++;
                } catch (IllegalArgumentException ignored) {
                    break;
                }
            }
            metrics.recordParticlesDispatched(sent);
        }
    }

    public void playSoundOptimized(Location loc, Sound sound, float vol, float pitch) {
        if (loc == null || loc.getWorld() == null || sound == null) return;
        SkillConfig cfg = registry.getConfig();
        if (!tickCache.allowSound(loc, sound, cfg.soundDedup())) {
            metrics.recordSoundDeduped();
            return;
        }
        loc.getWorld().playSound(loc, sound, vol, pitch);
    }

    public static boolean isCosmeticMechanic(String canonical) {
        if (canonical == null) return false;
        return switch (canonical) {
            case "particle", "particleline", "particlering", "particlesphere", "particlebox",
                    "particleorbital", "particletornado", "particleequation", "particlelinehelix",
                    "particlelinering", "atom", "smokeswirl", "guardianbeam", "enderbeam", "beam",
                    "smoke", "flames", "firework", "fakelightning", "fakeexplosion",
                    "sound", "stopsound", "blackscreen", "bloodyscreen", "title", "actionbar" -> true;
            default -> false;
        };
    }

    public static Object resolveSafeParticleData(Particle particle, Object data, Location loc) {
        Class<?> dataType = particle.getDataType();
        if (dataType == Void.class) return null;
        if (data != null && dataType.isInstance(data)) return data;
        if (dataType == Float.class) return 1.0f;
        if (dataType == Integer.class) return 0;
        if (dataType == org.bukkit.Color.class) return org.bukkit.Color.WHITE;
        if (dataType == Particle.DustOptions.class) return new Particle.DustOptions(org.bukkit.Color.WHITE, 1.0f);
        if (dataType == Particle.DustTransition.class) {
            return new Particle.DustTransition(org.bukkit.Color.WHITE, org.bukkit.Color.SILVER, 1.0f);
        }
        try {
            if (dataType == Particle.Trail.class && loc != null) {
                return new Particle.Trail(loc, org.bukkit.Color.WHITE, 20);
            }
        } catch (Throwable ignored) {}
        return data;
    }

    public PlatformScheduler.TaskHandle schedulePlayerTask(Player player, long delayTicks, Runnable task) {
        if (player == null || !plugin.isEnabled()) return null;
        SkillConfig cfg = registry.getConfig();
        if (!canStartPlayerTask(player.getUniqueId(), cfg)) return null;
        final PlatformScheduler.TaskHandle[] ref = {null};
        PlatformScheduler.TaskHandle handle = plugin.getPlatformScheduler().runEntityDelayedHandle(player, () -> {
            untrackTask(player.getUniqueId(), ref[0]);
            if (player.isOnline() && plugin.isEnabled()) {
                task.run();
            }
        }, Math.max(1L, delayTicks));
        ref[0] = handle;
        trackTask(player.getUniqueId(), handle);
        return handle;
    }

    public boolean canStartPlayerTask(UUID playerId, SkillConfig cfg) {
        if (totalActiveTasks.get() >= cfg.maxActiveTasksGlobal()) return false;
        Set<PlatformScheduler.TaskHandle> set = activeTasks.get(playerId);
        return set == null || set.size() < cfg.maxActiveTasksPerPlayer();
    }

    public void trackTask(UUID playerId, PlatformScheduler.TaskHandle handle) {
        if (playerId != null && handle != null) {
            if (activeTasks.computeIfAbsent(playerId, k -> ConcurrentHashMap.newKeySet()).add(handle)) {
                totalActiveTasks.incrementAndGet();
            }
        }
    }

    public void untrackTask(UUID playerId, PlatformScheduler.TaskHandle handle) {
        if (playerId != null && handle != null) {
            Set<PlatformScheduler.TaskHandle> set = activeTasks.get(playerId);
            if (set != null && set.remove(handle)) {
                totalActiveTasks.updateAndGet(v -> Math.max(0, v - 1));
            }
        }
    }

    public void cancelPlayerTasks(UUID playerId) {
        if (playerId == null) return;
        Set<PlatformScheduler.TaskHandle> set = activeTasks.remove(playerId);
        if (set != null) {
            for (PlatformScheduler.TaskHandle h : set) {
                if (h != null) h.cancel();
            }
            totalActiveTasks.updateAndGet(v -> Math.max(0, v - set.size()));
        }
        tickCache.evictPlayer(playerId);
        visualPreferences.evict(playerId);
    }

    public void cancelAllTasks() {
        if (qualitySamplerTask != null) {
            qualitySamplerTask.cancel();
            qualitySamplerTask = null;
        }
        for (UUID id : activeTasks.keySet().toArray(new UUID[0])) {
            cancelPlayerTasks(id);
        }
        activeTasks.clear();
        totalActiveTasks.set(0);
        tickCache.clearAll();
        visualPreferences.clear();
        qualityController.reset();
        SkillGeometryCache.clear();
        tempBlockTracker.restoreAll();
    }

    public AdaptiveSkillQualityController getQualityController() { return qualityController; }
    public SkillPerformanceMetrics getMetrics() { return metrics; }
    public SkillPlayerVisualPreferences getVisualPreferences() { return visualPreferences; }
    public SkillTickCache getTickCache() { return tickCache; }
    public int getActiveTaskCount() { return totalActiveTasks.get(); }

    public SkillRegistryProvider getRegistry() { return registry; }
    public TargetResolver getTargetResolver() { return targetResolver; }
    public ConditionEvaluator getConditionEvaluator() { return conditionEvaluator; }
}
