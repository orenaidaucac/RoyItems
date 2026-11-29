package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.text.TextUtility;
import com.github.orenaidaucac.royItems.skill.math.CompiledExpression;
import com.github.orenaidaucac.royItems.skill.model.EffectLineSpec;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Executes all Tier 1 (Group A) mechanics.
 */
public final class MechanicTier1Handler {

    private final RoyItems plugin;
    private final SkillExecutor executor;
    private final SkillVariableStore variableStore;

    public MechanicTier1Handler(RoyItems plugin, SkillExecutor executor, SkillVariableStore variableStore) {
        this.plugin = plugin;
        this.executor = executor;
        this.variableStore = variableStore;
    }

    public void execute(String m, EffectLineSpec eff, SkillExecutionContext ctx, TargetResolver.TargetBatch batch, double power) {
        Player caster = ctx.getCaster();
        Map<String, String> p = eff.params();

        switch (m) {
            // --- Damage & Healing ---
            case "damage" -> {
                boolean ignoreArmor = Boolean.parseBoolean(p.getOrDefault("ignorearmor", p.getOrDefault("ia", "false")));
                boolean preventImmunity = Boolean.parseBoolean(p.getOrDefault("preventimmunity", p.getOrDefault("pi", "false")));
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        double amt = executor.evalNumeric(eff, "amount", 1.0, ctx, e) * power;
                        runForEntity(le, () -> SkillDamageHelper.dealSkillDamage(
                                plugin, caster, le, amt, ignoreArmor, preventImmunity, ctx.getRecursionDepth() + 1));
                    }
                }
            }
            case "percentdamage" -> {
                boolean current = Boolean.parseBoolean(p.getOrDefault("currenthealth", "false"));
                boolean ignoreArmor = Boolean.parseBoolean(p.getOrDefault("ignorearmor", "false"));
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        double pct = executor.evalNumeric(eff, "percent", executor.evalNumeric(eff, "amount", 0.1, ctx, e), ctx, e);
                        if (pct > 1.0) pct /= 100.0;
                        double baseHp = current ? le.getHealth() : maxHealth(le);
                        double dmg = baseHp * pct * power;
                        runForEntity(le, () -> SkillDamageHelper.dealSkillDamage(
                                plugin, caster, le, dmg, ignoreArmor, false, ctx.getRecursionDepth() + 1));
                    }
                }
            }
            case "basedamage" -> {
                double base = SkillDamageHelper.computeBaseAttackDamage(plugin, caster, ctx.getEventDamage());
                boolean ignoreArmor = Boolean.parseBoolean(p.getOrDefault("ignorearmor", "false"));
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        double mult = executor.evalNumeric(eff, "multiplier", executor.evalNumeric(eff, "amount", 1.0, ctx, e), ctx, e);
                        if (mult > 5.0 && p.containsKey("percent")) mult /= 100.0;
                        double dmg = base * mult * power;
                        runForEntity(le, () -> SkillDamageHelper.dealSkillDamage(
                                plugin, caster, le, dmg, ignoreArmor, false, ctx.getRecursionDepth() + 1));
                    }
                }
            }
            case "modifydamage" -> {
                if (ctx.getSourceEvent() instanceof EntityDamageEvent ede) {
                    String action = p.getOrDefault("action", "SET").toUpperCase(Locale.ROOT);
                    double amt = executor.evalNumeric(eff, "amount", ede.getDamage(), ctx, ctx.getPrimaryTarget()) * power;
                    double cur = ede.getDamage();
                    double next = switch (action) {
                        case "ADD" -> cur + amt;
                        case "SUBTRACT" -> Math.max(0.0, cur - amt);
                        case "MULTIPLY" -> cur * amt;
                        default -> Math.max(0.0, amt);
                    };
                    double nextClamped = Math.max(0.0, next);
                    ede.setDamage(nextClamped);
                    ctx.setEventDamage(nextClamped);
                    double ratio = cur > 0.0001 ? (nextClamped / cur) : 1.0;
                    SkillDamageHelper.recordModifiedEventMultiplier(ede, ratio);
                }
            }
            case "heal" -> {
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        double amt = executor.evalNumeric(eff, "amount", 4.0, ctx, e) * power;
                        runForEntity(le, () -> le.setHealth(Math.min(maxHealth(le), le.getHealth() + Math.max(0.0, amt))));
                    }
                }
            }
            case "healpercent" -> {
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        double pct = executor.evalNumeric(eff, "percent", executor.evalNumeric(eff, "amount", 0.2, ctx, e), ctx, e);
                        if (pct > 1.0) pct /= 100.0;
                        double add = maxHealth(le) * pct * power;
                        runForEntity(le, () -> le.setHealth(Math.min(maxHealth(le), le.getHealth() + add)));
                    }
                }
            }
            case "sethealth" -> {
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        double amt = executor.evalNumeric(eff, "amount", 20.0, ctx, e);
                        runForEntity(le, () -> le.setHealth(Math.max(0.0, Math.min(maxHealth(le), amt))));
                    }
                }
            }
            case "shield" -> {
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        double amt = executor.evalNumeric(eff, "amount", 4.0, ctx, e) * power;
                        double max = executor.evalNumeric(eff, "max", 40.0, ctx, e);
                        runForEntity(le, () -> le.setAbsorptionAmount(Math.min(max, le.getAbsorptionAmount() + Math.max(0.0, amt))));
                    }
                }
            }
            case "shieldpercent" -> {
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        double pct = executor.evalNumeric(eff, "percent", executor.evalNumeric(eff, "amount", 0.2, ctx, e), ctx, e);
                        if (pct > 1.0) pct /= 100.0;
                        double add = maxHealth(le) * pct * power;
                        runForEntity(le, () -> le.setAbsorptionAmount(Math.min(40.0, le.getAbsorptionAmount() + add)));
                    }
                }
            }
            case "feed" -> {
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) {
                        int amt = (int) Math.round(executor.evalNumeric(eff, "amount", 4.0, ctx, e));
                        float sat = (float) executor.evalNumeric(eff, "saturation", 2.0, ctx, e);
                        runForEntity(pl, () -> {
                            pl.setFoodLevel(Math.max(0, Math.min(20, pl.getFoodLevel() + amt)));
                            pl.setSaturation(Math.min(20f, pl.getSaturation() + sat));
                        });
                    }
                }
            }

            // --- Status ---
            case "potion" -> {
                PotionEffectType pet = MinecraftRegistryHelper.resolvePotion(p.getOrDefault("type", ""));
                if (pet == null) return;
                int dur = (int) Math.max(1, executor.evalNumeric(eff, "duration", 100, ctx, null));
                int lvl = (int) Math.max(0, executor.evalNumeric(eff, "level", 1, ctx, null) - 1);
                boolean particles = Boolean.parseBoolean(p.getOrDefault("hasparticles", "true"));
                boolean icon = Boolean.parseBoolean(p.getOrDefault("hasicon", "true"));
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        runForEntity(le, () -> le.addPotionEffect(new PotionEffect(pet, dur, lvl, false, particles, icon)));
                    }
                }
            }
            case "potionclear" -> {
                String rawType = p.getOrDefault("type", "ALL");
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        runForEntity(le, () -> {
                            if ("ALL".equalsIgnoreCase(rawType)) {
                                for (PotionEffect pe : le.getActivePotionEffects()) le.removePotionEffect(pe.getType());
                            } else {
                                PotionEffectType pet = MinecraftRegistryHelper.resolvePotion(rawType);
                                if (pet != null) le.removePotionEffect(pet);
                            }
                        });
                    }
                }
            }
            case "ignite" -> {
                int ticks = (int) Math.max(1, executor.evalNumeric(eff, "ticks", executor.evalNumeric(eff, "duration", 60, ctx, null), ctx, null));
                for (Entity e : batch.entities()) {
                    runForEntity(e, () -> e.setFireTicks(Math.max(e.getFireTicks(), ticks)));
                }
            }
            case "extinguish" -> {
                for (Entity e : batch.entities()) runForEntity(e, () -> e.setFireTicks(0));
            }
            case "freeze" -> {
                int ticks = (int) Math.max(1, executor.evalNumeric(eff, "ticks", executor.evalNumeric(eff, "duration", 100, ctx, null), ctx, null));
                for (Entity e : batch.entities()) runForEntity(e, () -> e.setFreezeTicks(ticks));
            }
            case "glow" -> {
                int ticks = (int) Math.max(1, executor.evalNumeric(eff, "duration", 100, ctx, null));
                for (Entity e : batch.entities()) {
                    runForEntity(e, () -> {
                        e.setGlowing(true);
                        plugin.getPlatformScheduler().runEntityDelayed(e, () -> {
                            if (e.isValid()) e.setGlowing(false);
                        }, ticks);
                    });
                }
            }
            case "setnodamageticks" -> {
                int ticks = (int) Math.max(0, executor.evalNumeric(eff, "ticks", executor.evalNumeric(eff, "amount", 0, ctx, null), ctx, null));
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) runForEntity(le, () -> le.setNoDamageTicks(ticks));
                }
            }

            // --- Movement ---
            case "velocity", "directionalvelocity" -> {
                double vx = executor.evalNumeric(eff, "x", 0, ctx, null);
                double vy = executor.evalNumeric(eff, "y", 0, ctx, null);
                double vz = executor.evalNumeric(eff, "z", 0, ctx, null);
                String mode = p.getOrDefault("mode", "SET").toUpperCase(Locale.ROOT);
                for (Entity e : batch.entities()) {
                    Vector v = new Vector(vx, vy, vz);
                    if ("directionalvelocity".equals(m)) {
                        double fwd = executor.evalNumeric(eff, "forward", 1.0, ctx, e);
                        double up = executor.evalNumeric(eff, "upward", vy, ctx, e);
                        v = e.getLocation().getDirection().setY(0).normalize().multiply(fwd).setY(up);
                    }
                    Vector finalV = v;
                    runForEntity(e, () -> e.setVelocity("ADD".equals(mode) ? e.getVelocity().add(finalV) : finalV));
                }
            }
            case "leap", "lunge" -> {
                double vel = executor.evalNumeric(eff, "velocity", 1.2, ctx, null);
                double yVel = executor.evalNumeric(eff, "noise", executor.evalNumeric(eff, "y", 0.4, ctx, null), ctx, null);
                Location dest = !batch.locations().isEmpty() ? batch.locations().get(0)
                        : (!batch.entities().isEmpty() ? batch.entities().get(0).getLocation() : caster.getLocation().add(caster.getLocation().getDirection().multiply(5)));
                Vector dir = dest.toVector().subtract(caster.getLocation().toVector());
                if (dir.lengthSquared() < 0.01) dir = caster.getLocation().getDirection();
                Vector v = dir.normalize().multiply(vel).setY(yVel);
                runForEntity(caster, () -> caster.setVelocity(v));
            }
            case "propel" -> {
                double vel = executor.evalNumeric(eff, "velocity", 1.2, ctx, null);
                for (Entity e : batch.entities()) {
                    Vector v = e.getLocation().getDirection().normalize().multiply(vel);
                    runForEntity(e, () -> e.setVelocity(v));
                }
            }
            case "pull", "forcepull" -> {
                double vel = executor.evalNumeric(eff, "velocity", 1.0, ctx, null);
                Location to = caster.getLocation();
                for (Entity e : batch.entities()) {
                    if (e.equals(caster)) continue;
                    Vector v = to.toVector().subtract(e.getLocation().toVector()).normalize().multiply(vel);
                    runForEntity(e, () -> e.setVelocity(v));
                }
            }
            case "throw" -> {
                double vel = executor.evalNumeric(eff, "velocity", 1.2, ctx, null);
                double vy = executor.evalNumeric(eff, "velocityy", 0.5, ctx, null);
                Location from = caster.getLocation();
                for (Entity e : batch.entities()) {
                    Vector v = e.getLocation().toVector().subtract(from.toVector());
                    if (v.lengthSquared() < 0.01) v = from.getDirection();
                    Vector push = v.normalize().multiply(vel).setY(vy);
                    runForEntity(e, () -> e.setVelocity(push));
                }
            }
            case "jump" -> {
                double vel = executor.evalNumeric(eff, "velocity", 0.6, ctx, null);
                for (Entity e : batch.entities()) {
                    runForEntity(e, () -> e.setVelocity(e.getVelocity().setY(vel)));
                }
            }
            case "disengage" -> {
                double vel = executor.evalNumeric(eff, "velocity", 1.2, ctx, null);
                double vy = executor.evalNumeric(eff, "velocityy", 0.4, ctx, null);
                Vector back = caster.getLocation().getDirection().setY(0).normalize().multiply(-vel).setY(vy);
                runForEntity(caster, () -> caster.setVelocity(back));
            }
            case "teleport" -> {
                Location dest = !batch.locations().isEmpty() ? batch.locations().get(0)
                        : (!batch.entities().isEmpty() ? batch.entities().get(0).getLocation() : null);
                if (dest != null) runForEntity(caster, () -> caster.teleportAsync(dest));
            }
            case "teleportto" -> {
                Location dest = caster.getLocation();
                for (Entity e : batch.entities()) {
                    runForEntity(e, () -> e.teleportAsync(dest));
                }
            }
            case "teleportin" -> {
                double f = executor.evalNumeric(eff, "forward", 3.0, ctx, null);
                Location dest = caster.getLocation().add(caster.getLocation().getDirection().normalize().multiply(f));
                runForEntity(caster, () -> caster.teleportAsync(dest));
            }
            case "teleporty" -> {
                double y = executor.evalNumeric(eff, "y", 5.0, ctx, null);
                for (Entity e : batch.entities()) {
                    Location dest = e.getLocation().clone().add(0, y, 0);
                    runForEntity(e, () -> e.teleportAsync(dest));
                }
            }
            case "swap" -> {
                if (!batch.entities().isEmpty()) {
                    Entity target = batch.entities().get(0);
                    if (!target.equals(caster)) {
                        Location l1 = caster.getLocation().clone();
                        Location l2 = target.getLocation().clone();
                        runForEntity(caster, () -> caster.teleportAsync(l2));
                        runForEntity(target, () -> target.teleportAsync(l1));
                    }
                }
            }

            // --- Messages, Titles, Sounds & Visuals ---
            case "message" -> {
                String msg = p.getOrDefault("message", "");
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) {
                        String resolved = ctx.resolvePlaceholders(msg, pl, variableStore);
                        pl.sendMessage(TextUtility.formatMessage(resolved));
                    }
                }
            }
            case "sendactionmessage" -> {
                String msg = p.getOrDefault("message", "");
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) {
                        pl.sendActionBar(TextUtility.formatMessage(ctx.resolvePlaceholders(msg, pl, variableStore)));
                    }
                }
            }
            case "sendtitle" -> {
                String t = p.getOrDefault("title", "");
                String st = p.getOrDefault("subtitle", "");
                long fi = Math.round(executor.evalNumeric(eff, "fadein", 10, ctx, null)) * 50L;
                long stay = Math.round(executor.evalNumeric(eff, "stay", 40, ctx, null)) * 50L;
                long fo = Math.round(executor.evalNumeric(eff, "fadeout", 10, ctx, null)) * 50L;
                Title.Times times = Title.Times.times(Duration.ofMillis(fi), Duration.ofMillis(stay), Duration.ofMillis(fo));
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) {
                        Component tc = TextUtility.formatMessage(ctx.resolvePlaceholders(t, pl, variableStore));
                        Component sc = TextUtility.formatMessage(ctx.resolvePlaceholders(st, pl, variableStore));
                        pl.showTitle(Title.title(tc, sc, times));
                    }
                }
            }
            case "sendtoast" -> {
                String msg = p.getOrDefault("message", p.getOrDefault("title", ""));
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) {
                        pl.sendActionBar(TextUtility.formatMessage(ctx.resolvePlaceholders(msg, pl, variableStore)));
                    }
                }
            }
            case "jsonmessage" -> {
                String msg = p.getOrDefault("message", "");
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) {
                        pl.sendMessage(TextUtility.formatMessage(ctx.resolvePlaceholders(msg, pl, variableStore)));
                    }
                }
            }
            case "randommessage" -> {
                String raw = p.getOrDefault("messages", p.getOrDefault("message", ""));
                String[] parts = raw.split("\\|");
                if (parts.length > 0) {
                    String picked = parts[ThreadLocalRandom.current().nextInt(parts.length)];
                    for (Entity e : batch.entities()) {
                        if (e instanceof Player pl) {
                            pl.sendMessage(TextUtility.formatMessage(ctx.resolvePlaceholders(picked, pl, variableStore)));
                        }
                    }
                }
            }
            case "sound" -> {
                Sound sound = MinecraftRegistryHelper.resolveSound(p.getOrDefault("sound", p.getOrDefault("type", "")));
                if (sound == null) return;
                float vol = (float) executor.evalNumeric(eff, "volume", 1.0, ctx, null);
                float pitch = (float) executor.evalNumeric(eff, "pitch", 1.0, ctx, null);
                for (Location l : allTargetLocations(batch)) {
                    if (l.getWorld() != null) l.getWorld().playSound(l, sound, vol, pitch);
                }
            }
            case "stopsound" -> {
                Sound sound = MinecraftRegistryHelper.resolveSound(p.getOrDefault("sound", p.getOrDefault("type", "")));
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) {
                        if (sound != null) pl.stopSound(sound);
                        else pl.stopAllSounds();
                    }
                }
            }
            case "particle" -> {
                Particle pt = MinecraftRegistryHelper.resolveParticle(p.getOrDefault("particle", p.getOrDefault("type", "FLAME")));
                if (pt == null) return;
                int amt = (int) executor.evalNumeric(eff, "amount", 10, ctx, null);
                double hs = executor.evalNumeric(eff, "hspread", executor.evalNumeric(eff, "spread", 0.3, ctx, null), ctx, null);
                double vs = executor.evalNumeric(eff, "vspread", executor.evalNumeric(eff, "spread", 0.3, ctx, null), ctx, null);
                double spd = executor.evalNumeric(eff, "speed", 0.05, ctx, null);
                double yo = executor.evalNumeric(eff, "yoffset", 0.5, ctx, null);
                for (Location l : allTargetLocations(batch)) {
                    executor.spawnParticleOptimized(l.clone().add(0, yo, 0), pt, amt, hs, vs, hs, spd, null);
                }
            }
            case "particleline" -> {
                Particle pt = MinecraftRegistryHelper.resolveParticle(p.getOrDefault("particle", "FLAME"));
                if (pt == null) return;
                Location from = caster.getEyeLocation();
                for (Location to : allTargetLocations(batch)) {
                    if (!from.getWorld().equals(to.getWorld())) continue;
                    double dist = Math.min(32.0, from.distance(to));
                    int steps = (int) Math.max(2, Math.min(30, dist * 2));
                    Vector step = to.toVector().subtract(from.toVector()).multiply(1.0 / steps);
                    Location cur = from.clone();
                    for (int i = 0; i <= steps; i++) {
                        executor.spawnParticleOptimized(cur, pt, 1, 0, 0, 0, 0, null);
                        cur.add(step);
                    }
                }
            }
            case "particlering" -> {
                Particle pt = MinecraftRegistryHelper.resolveParticle(p.getOrDefault("particle", "FLAME"));
                if (pt == null) return;
                double r = executor.evalNumeric(eff, "radius", 3.0, ctx, null);
                int pts = (int) Math.max(4, Math.min(36, executor.evalNumeric(eff, "points", 16, ctx, null)));
                for (Location c : allTargetLocations(batch)) {
                    for (int i = 0; i < pts; i++) {
                        double a = (2 * Math.PI * i) / pts;
                        executor.spawnParticleOptimized(c.clone().add(Math.cos(a) * r, 0.2, Math.sin(a) * r), pt, 1, 0, 0, 0, 0, null);
                    }
                }
            }
            case "particlesphere" -> {
                Particle pt = MinecraftRegistryHelper.resolveParticle(p.getOrDefault("particle", "FLAME"));
                if (pt == null) return;
                double r = executor.evalNumeric(eff, "radius", 3.0, ctx, null);
                int pts = (int) Math.max(6, Math.min(36, executor.evalNumeric(eff, "points", 20, ctx, null)));
                double golden = Math.PI * (3 - Math.sqrt(5));
                for (Location c : allTargetLocations(batch)) {
                    for (int i = 0; i < pts; i++) {
                        double y = 1 - (i / (double) (pts - 1)) * 2;
                        double rad = Math.sqrt(Math.max(0, 1 - y * y));
                        double th = golden * i;
                        executor.spawnParticleOptimized(c.clone().add(Math.cos(th) * rad * r, y * r, Math.sin(th) * rad * r), pt, 1, 0, 0, 0, 0, null);
                    }
                }
            }
            case "particlebox" -> {
                Particle pt = MinecraftRegistryHelper.resolveParticle(p.getOrDefault("particle", "FLAME"));
                if (pt == null) return;
                double r = executor.evalNumeric(eff, "radius", 2.0, ctx, null);
                for (Location c : allTargetLocations(batch)) {
                    executor.spawnParticleOptimized(c.clone().add(0, 0.5, 0), pt, 16, r, r, r, 0, null);
                }
            }
            case "smoke" -> {
                for (Location c : allTargetLocations(batch)) {
                    executor.spawnParticleOptimized(c.clone().add(0, 0.5, 0), Particle.LARGE_SMOKE, 12, 0.4, 0.4, 0.4, 0.02, null);
                }
            }
            case "flames" -> {
                for (Location c : allTargetLocations(batch)) {
                    executor.spawnParticleOptimized(c.clone().add(0, 0.5, 0), Particle.FLAME, 14, 0.4, 0.4, 0.4, 0.03, null);
                }
            }
            case "firework" -> {
                for (Location l : allTargetLocations(batch)) {
                    if (l.getWorld() == null) continue;
                    plugin.getPlatformScheduler().runLocation(l, () -> l.getWorld().spawn(l, Firework.class, fw -> {
                        FireworkMeta meta = fw.getFireworkMeta();
                        meta.addEffect(FireworkEffect.builder().withColor(Color.ORANGE, Color.YELLOW).withFade(Color.RED).build());
                        meta.setPower(0);
                        fw.setFireworkMeta(meta);
                        fw.detonate();
                    }));
                }
            }
            case "lightning" -> {
                for (Location l : allTargetLocations(batch)) {
                    if (l.getWorld() != null) plugin.getPlatformScheduler().runLocation(l, () -> {
                        var strike = l.getWorld().strikeLightning(l);
                        if (caster != null) {
                            SkillDamageHelper.tagSkillEntity(plugin, strike, caster.getUniqueId());
                        }
                    });
                }
            }
            case "fakelightning" -> {
                for (Location l : allTargetLocations(batch)) {
                    if (l.getWorld() != null) plugin.getPlatformScheduler().runLocation(l, () -> l.getWorld().strikeLightningEffect(l));
                }
            }
            case "explosion" -> {
                float yield = (float) Math.min(6.0, Math.max(0.0, executor.evalNumeric(eff, "yield", 2.0, ctx, null)));
                boolean fire = Boolean.parseBoolean(p.getOrDefault("fire", "false"));
                boolean breakBlocks = Boolean.parseBoolean(p.getOrDefault("blockdamage", "false"));
                for (Location l : allTargetLocations(batch)) {
                    if (l.getWorld() != null) plugin.getPlatformScheduler().runLocation(l, () -> l.getWorld().createExplosion(l, yield, fire, breakBlocks, caster));
                }
            }
            case "fakeexplosion" -> {
                for (Location l : allTargetLocations(batch)) {
                    executor.spawnParticleOptimized(l, Particle.EXPLOSION_EMITTER, 1, 0, 0, 0, 0, null);
                    if (l.getWorld() != null) l.getWorld().playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 1.0f);
                }
            }

            // --- Control Flow ---
            case "skill" -> {
                String subId = p.getOrDefault("skill", "");
                executor.executeSubSkill(subId, ctx, power);
            }
            case "mythicmobskills" -> {
                String mmSkill = p.getOrDefault("skill", p.getOrDefault("s", "")).trim();
                if (mmSkill.isEmpty()) break;
                var mmHook = plugin.getIntegrationManager() != null ? plugin.getIntegrationManager().getMythicMobsHook() : null;
                if (mmHook == null || !mmHook.isAvailable() || mmHook.isSkillBridgeDisabled()) break;
                if (ctx.getRecursionDepth() >= executor.getConfig().maxRecursionDepth()) break;
                if (!mmHook.hasSkill(mmSkill)) {
                    if (mmHook.shouldWarnRateLimited("missing_mm_skill:" + mmSkill, 30_000L)) {
                        plugin.getLogger().warning("[CustomSkills] MythicMobs skill '" + mmSkill + "' does not exist; skipping.");
                    }
                    break;
                }
                float mmPower = (float) Math.max(0.0, executor.evalNumeric(eff, "power", 1.0, ctx, ctx.getPrimaryTarget()) * power);
                List<Entity> eTargets = new ArrayList<>(batch.entities());
                List<Location> lTargets = eTargets.isEmpty() ? allTargetLocations(batch) : List.of();
                int nextDepth = ctx.getRecursionDepth() + 1;
                plugin.getPlatformScheduler().runEntity(caster, () -> mmHook.castMythicSkill(
                        caster, mmSkill, ctx.getTriggerEntity(), ctx.getOrigin(),
                        eTargets, lTargets, mmPower, ctx.getLevel(), nextDepth
                ));
            }
            case "randomskill" -> {
                String raw = p.getOrDefault("skills", p.getOrDefault("skill", ""));
                String[] opts = raw.split(",");
                if (opts.length > 0) {
                    String pick = opts[ThreadLocalRandom.current().nextInt(opts.length)].trim();
                    executor.executeSubSkill(pick, ctx, power);
                }
            }
            case "cancelevent" -> {
                if (ctx.getSourceEvent() instanceof Cancellable canc) {
                    canc.setCancelled(true);
                }
            }

            // --- Variables ---
            case "setvariable" -> {
                var target = parseScopedVar(p.getOrDefault("var", ""), p.getOrDefault("scope", "caster"));
                String valStr = ctx.resolvePlaceholders(p.getOrDefault("value", "0"), ctx.getPrimaryTarget(), variableStore);
                Object val = parseVarValue(p.getOrDefault("type", "DOUBLE"), valStr);
                setScopedVar(target[0], target[1], val, ctx);
            }
            case "variableadd", "variablesubtract" -> {
                var target = parseScopedVar(p.getOrDefault("var", ""), p.getOrDefault("scope", "caster"));
                double delta = executor.evalNumeric(eff, "amount", 1.0, ctx, ctx.getPrimaryTarget());
                if ("variablesubtract".equals(m)) delta = -delta;
                double cur = getScopedDouble(target[0], target[1], ctx);
                setScopedVar(target[0], target[1], cur + delta, ctx);
            }
            case "variablemath" -> {
                var target = parseScopedVar(p.getOrDefault("var", ""), p.getOrDefault("scope", "caster"));
                String eq = p.getOrDefault("equation", p.getOrDefault("value", "0"));
                try {
                    double res = CompiledExpression.compile(eq).evaluate(ctx.mathLookup(ctx.getPrimaryTarget(), variableStore));
                    setScopedVar(target[0], target[1], res, ctx);
                } catch (Exception ignored) {}
            }
            case "variableunset" -> {
                var target = parseScopedVar(p.getOrDefault("var", ""), p.getOrDefault("scope", "caster"));
                if ("skill".equals(target[0])) ctx.getSkillVariables().remove(target[1]);
                else variableStore.unset(target[0], resolveScopeId(target[0], ctx), target[1]);
            }
            default -> {}
        }
    }

    private void runForEntity(Entity e, Runnable action) {
        if (e == null || !e.isValid()) return;
        plugin.getPlatformScheduler().runEntityNowOrSchedule(e, action);
    }

    private List<Location> allTargetLocations(TargetResolver.TargetBatch batch) {
        List<Location> out = new ArrayList<>(batch.locations().size() + batch.entities().size());
        out.addAll(batch.locations());
        for (Entity e : batch.entities()) {
            if (e != null && e.isValid()) out.add(e.getLocation());
        }
        return out;
    }

    private static double maxHealth(LivingEntity le) {
        var attr = le.getAttribute(Attribute.MAX_HEALTH);
        return attr != null && attr.getValue() > 0 ? attr.getValue() : 20.0;
    }

    private String[] parseScopedVar(String raw, String defaultScope) {
        String[] parts = raw.trim().split("\\.", 2);
        if (parts.length == 2) return new String[]{parts[0].toLowerCase(Locale.ROOT), parts[1].toLowerCase(Locale.ROOT)};
        return new String[]{defaultScope.toLowerCase(Locale.ROOT), parts[0].toLowerCase(Locale.ROOT)};
    }

    private UUID resolveScopeId(String scope, SkillExecutionContext ctx) {
        return switch (scope) {
            case "world" -> ctx.getCaster() != null ? ctx.getCaster().getWorld().getUID() : null;
            case "target" -> ctx.getPrimaryTarget() != null ? ctx.getPrimaryTarget().getUniqueId() : null;
            default -> ctx.getCaster() != null ? ctx.getCaster().getUniqueId() : null;
        };
    }

    private void setScopedVar(String scope, String name, Object val, SkillExecutionContext ctx) {
        if ("skill".equals(scope)) ctx.getSkillVariables().put(name, val);
        else variableStore.set(scope, resolveScopeId(scope, ctx), name, val);
    }

    private double getScopedDouble(String scope, String name, SkillExecutionContext ctx) {
        if ("skill".equals(scope)) {
            Object v = ctx.getSkillVariables().get(name);
            return v instanceof Number n ? n.doubleValue() : 0.0;
        }
        return variableStore.getDouble(scope, resolveScopeId(scope, ctx), name, 0.0);
    }

    private Object parseVarValue(String type, String raw) {
        return switch (type.toUpperCase(Locale.ROOT)) {
            case "STRING" -> raw;
            case "BOOLEAN" -> Boolean.parseBoolean(raw);
            case "INTEGER", "INT" -> { try { yield Integer.parseInt(raw); } catch (NumberFormatException e) { yield 0; } }
            default -> { try { yield Double.parseDouble(raw); } catch (NumberFormatException e) { yield raw; } }
        };
    }
}
