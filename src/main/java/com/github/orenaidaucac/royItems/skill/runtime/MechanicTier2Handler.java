package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.platform.PlatformScheduler;
import com.github.orenaidaucac.royItems.skill.model.EffectLineSpec;
import com.github.orenaidaucac.royItems.skill.model.SkillConfig;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.util.Vector;

import java.util.*;

/**
 * Executes all Tier 2 (Group B) mechanics cleanly with TPS/FPS caps and scheduler cleanup.
 */
public final class MechanicTier2Handler {

    private final RoyItems plugin;
    private final SkillExecutor executor;
    private final SkillVariableStore variableStore;
    private final SkillCooldownManager cooldownManager;

    public MechanicTier2Handler(RoyItems plugin, SkillExecutor executor, SkillVariableStore variableStore, SkillCooldownManager cooldownManager) {
        this.plugin = plugin;
        this.executor = executor;
        this.variableStore = variableStore;
        this.cooldownManager = cooldownManager;
    }

    public void execute(String m, EffectLineSpec eff, SkillExecutionContext ctx, TargetResolver.TargetBatch batch, double power) {
        Player caster = ctx.getCaster();
        Map<String, String> p = eff.params();
        SkillConfig cfg = executor.getRegistry().getConfig();

        switch (m) {
            // --- Advanced Visuals ---
            case "particleorbital", "particletornado", "particleequation", "particlelinehelix", "particlelinering", "atom", "smokeswirl" -> {
                Particle pt = MinecraftRegistryHelper.resolveParticle(p.getOrDefault("particle", "ENCHANT"));
                if (pt == null) return;
                double r = executor.evalNumeric(eff, "radius", 2.0, ctx, null);
                int pts = (int) Math.max(6, Math.min(28, executor.evalNumeric(eff, "points", 16, ctx, null)));
                for (Location c : allLocations(batch)) {
                    for (int i = 0; i < pts; i++) {
                        double a = (2 * Math.PI * i) / pts;
                        double yOff = ("particletornado".equals(m) || "particlelinehelix".equals(m)) ? (i / (double) pts) * 2.5 : 0.5;
                        executor.spawnParticleOptimized(c.clone().add(Math.cos(a) * r, yOff, Math.sin(a) * r), pt, 1, 0, 0, 0, 0, null);
                    }
                }
            }
            case "guardianbeam", "enderbeam", "beam" -> {
                Particle pt = MinecraftRegistryHelper.resolveParticle(p.getOrDefault("particle", "guardianbeam".equals(m) ? "ELECTRIC_SPARK" : "DRAGON_BREATH"));
                if (pt == null) pt = Particle.END_ROD;
                Location from = caster.getEyeLocation();
                for (Location to : allLocations(batch)) {
                    if (!from.getWorld().equals(to.getWorld())) continue;
                    double dist = Math.min(24.0, from.distance(to));
                    int steps = (int) Math.max(4, Math.min(24, dist * 2));
                    Vector step = to.toVector().subtract(from.toVector()).multiply(1.0 / steps);
                    Location cur = from.clone();
                    for (int i = 0; i <= steps; i++) {
                        executor.spawnParticleOptimized(cur, pt, 1, 0, 0, 0, 0, null);
                        cur.add(step);
                    }
                }
            }
            case "blackscreen", "bloodyscreen" -> {
                int dur = (int) Math.max(10, executor.evalNumeric(eff, "duration", 40, ctx, null));
                PotionEffectType effect = "blackscreen".equals(m) ? PotionEffectType.BLINDNESS : PotionEffectType.NAUSEA;
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) pl.addPotionEffect(new PotionEffect(effect, dur, 0, false, false, false));
                }
            }
            case "recoil" -> {
                double pitch = executor.evalNumeric(eff, "pitch", -4.0, ctx, null);
                Location l = caster.getLocation().clone();
                l.setPitch((float) Math.max(-90, Math.min(90, l.getPitch() + pitch)));
                caster.teleportAsync(l);
            }
            case "spin" -> {
                float angle = (float) executor.evalNumeric(eff, "angle", 45.0, ctx, null);
                for (Entity e : batch.entities()) {
                    Location l = e.getLocation().clone();
                    l.setYaw(l.getYaw() + angle);
                    e.teleportAsync(l);
                }
            }
            case "look", "setrotation" -> {
                float yaw = (float) executor.evalNumeric(eff, "yaw", caster.getLocation().getYaw(), ctx, null);
                float pitch = (float) executor.evalNumeric(eff, "pitch", caster.getLocation().getPitch(), ctx, null);
                for (Entity e : batch.entities()) {
                    Location l = e.getLocation().clone();
                    l.setYaw(yaw);
                    l.setPitch(pitch);
                    e.teleportAsync(l);
                }
            }

            // --- Advanced Flow ---
            case "variableskill" -> {
                String sId = ctx.resolvePlaceholders(p.getOrDefault("skill", ""), ctx.getPrimaryTarget(), variableStore);
                executor.executeSubSkill(sId, ctx, power);
            }
            case "foreach", "foreachvalue" -> {
                String subId = p.getOrDefault("skill", "");
                for (Entity e : batch.entities()) {
                    SkillExecutionContext subCtx = new SkillExecutionContext(
                            caster, ctx.getLevel(), e, e, e.getLocation(), ctx.getEventDamage(), ctx.getSourceEvent(),
                            power, ctx.getRecursionDepth() + 1, ctx.getActiveSkillChain());
                    var sub = executor.getRegistry().getSkill(subId);
                    if (sub != null) executor.executeSkill(sub, subCtx);
                }
            }
            case "switch" -> {
                String val = ctx.resolvePlaceholders(p.getOrDefault("condition", ""), ctx.getPrimaryTarget(), variableStore);
                String caseSkill = p.get("case_" + val.toLowerCase(Locale.ROOT));
                if (caseSkill != null) executor.executeSubSkill(caseSkill, ctx, power);
            }
            case "chain" -> {
                String hitSkill = p.getOrDefault("onhit", p.getOrDefault("skill", ""));
                double bounceRange = executor.evalNumeric(eff, "bounceradius", 6.0, ctx, null);
                int maxBounces = (int) Math.min(8, Math.max(1, executor.evalNumeric(eff, "bounces", 3, ctx, null)));
                Set<UUID> hit = new HashSet<>();
                hit.add(caster.getUniqueId());
                Entity cur = !batch.entities().isEmpty() ? batch.entities().get(0) : null;
                for (int i = 0; i < maxBounces && cur != null && cur.isValid(); i++) {
                    hit.add(cur.getUniqueId());
                    if (!hitSkill.isBlank()) {
                        executor.executeSubSkill(hitSkill, new SkillExecutionContext(
                                caster, ctx.getLevel(), cur, cur, cur.getLocation(), ctx.getEventDamage(), ctx.getSourceEvent(),
                                power, ctx.getRecursionDepth() + 1, ctx.getActiveSkillChain()), power);
                    }
                    Entity next = null;
                    for (Entity cand : cur.getWorld().getNearbyEntities(cur.getLocation(), bounceRange, bounceRange, bounceRange)) {
                        if (cand instanceof LivingEntity && !hit.contains(cand.getUniqueId())) { next = cand; break; }
                    }
                    cur = next;
                }
            }
            case "projectile", "missile", "orbital", "totem", "aura", "slash", "polygon" -> runProjectileOrAura(m, eff, ctx, batch, power, cfg);
            case "terminable" -> {
                // Supported no-op marker for Aura/Projectile termination hooks
            }
            case "sudoskill" -> {
                String subId = p.getOrDefault("skill", "");
                executor.executeSubSkill(subId, ctx, power);
            }
            case "globalcooldown" -> {
                String sId = p.getOrDefault("skill", "");
                double cd = executor.evalNumeric(eff, "cooldown", 5.0, ctx, null);
                cooldownManager.setGlobalCooldown(sId, cd);
            }
            case "setskillcooldown" -> {
                String sId = p.getOrDefault("skill", "");
                double cd = executor.evalNumeric(eff, "cooldown", 5.0, ctx, null);
                cooldownManager.setSkillCooldown(caster.getUniqueId(), sId, cd);
            }
            case "setvariablelocation" -> {
                String var = p.getOrDefault("var", "loc");
                Location l = !batch.locations().isEmpty() ? batch.locations().get(0) : caster.getLocation();
                variableStore.set("caster", caster.getUniqueId(), var, l.clone());
            }
            case "variablemove" -> {
                String var = p.getOrDefault("var", "loc");
                Location l = variableStore.getLocation("caster", caster.getUniqueId(), var);
                if (l != null) {
                    l.add(executor.evalNumeric(eff, "x", 0, ctx, null), executor.evalNumeric(eff, "y", 0, ctx, null), executor.evalNumeric(eff, "z", 0, ctx, null));
                    variableStore.set("caster", caster.getUniqueId(), var, l);
                }
            }

            // --- Advanced Status & Projectiles ---
            case "stun" -> {
                int dur = (int) Math.max(1, executor.evalNumeric(eff, "duration", 40, ctx, null));
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le) {
                        le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, dur, 10, false, false, false));
                        le.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, dur, 128, false, false, false));
                    }
                }
            }
            case "fear" -> {
                int dur = (int) Math.max(1, executor.evalNumeric(eff, "duration", 40, ctx, null));
                for (Entity e : batch.entities()) {
                    Vector away = e.getLocation().toVector().subtract(caster.getLocation().toVector()).normalize().multiply(0.8).setY(0.2);
                    e.setVelocity(away);
                    if (e instanceof LivingEntity le) le.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, dur, 0, false, false, false));
                }
            }
            case "hide" -> {
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl && !pl.equals(caster)) caster.hidePlayer(plugin, pl);
                }
            }
            case "showentity" -> {
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl && !pl.equals(caster)) caster.showPlayer(plugin, pl);
                }
            }
            case "setspeed" -> {
                float spd = (float) Math.max(0.0, Math.min(1.0, executor.evalNumeric(eff, "speed", 0.2, ctx, null)));
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) pl.setWalkSpeed(spd);
                }
            }
            case "attribute", "attributemodifier" -> {
                Attribute attr = MinecraftRegistryHelper.resolveAttribute(p.getOrDefault("attribute", "attack_damage"));
                if (attr == null) return;
                double amt = executor.evalNumeric(eff, "amount", 1.0, ctx, null);
                int dur = (int) executor.evalNumeric(eff, "duration", 100, ctx, null);
                NamespacedKey key = new NamespacedKey(plugin, "skill_mod_" + eff.lineNumber());
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le && le.getAttribute(attr) != null) {
                        var inst = le.getAttribute(attr);
                        inst.removeModifier(key);
                        inst.addTransientModifier(new AttributeModifier(key, amt, AttributeModifier.Operation.ADD_NUMBER));
                        if (dur > 0) {
                            plugin.getPlatformScheduler().runEntityDelayed(le, () -> {
                                if (le.isValid() && le.getAttribute(attr) != null) le.getAttribute(attr).removeModifier(key);
                            }, dur);
                        }
                    }
                }
            }
            case "setgravity" -> {
                boolean g = Boolean.parseBoolean(p.getOrDefault("gravity", "true"));
                for (Entity e : batch.entities()) e.setGravity(g);
            }
            case "shootfireball", "shootpotion", "shootskull", "shootshulkerbullet" -> {
                double spd = executor.evalNumeric(eff, "velocity", 1.5, ctx, null);
                Vector dir = caster.getEyeLocation().getDirection().normalize().multiply(spd);
                switch (m) {
                    case "shootfireball" -> caster.launchProjectile(SmallFireball.class, dir);
                    case "shootskull" -> caster.launchProjectile(WitherSkull.class, dir);
                    case "shootshulkerbullet" -> caster.launchProjectile(ShulkerBullet.class, dir);
                    case "shootpotion" -> caster.launchProjectile(ThrownPotion.class, dir, tp -> {
                        ItemStack pot = new ItemStack(Material.SPLASH_POTION);
                        PotionMeta pm = (PotionMeta) pot.getItemMeta();
                        PotionEffectType pet = MinecraftRegistryHelper.resolvePotion(p.getOrDefault("type", "INSTANT_DAMAGE"));
                        if (pet != null) pm.addCustomEffect(new PotionEffect(pet, 100, 0), true);
                        pot.setItemMeta(pm);
                        tp.setItem(pot);
                    });
                }
            }

            // --- Items, XP, Economy, Tags ---
            case "giveitem" -> {
                Material mat = Material.matchMaterial(p.getOrDefault("material", "").toUpperCase(Locale.ROOT));
                int amt = (int) Math.max(1, executor.evalNumeric(eff, "amount", 1, ctx, null));
                if (mat == null) return;
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) pl.getInventory().addItem(new ItemStack(mat, amt));
                }
            }
            case "takeitem" -> {
                Material mat = Material.matchMaterial(p.getOrDefault("material", "").toUpperCase(Locale.ROOT));
                int amt = (int) Math.max(1, executor.evalNumeric(eff, "amount", 1, ctx, null));
                if (mat == null) return;
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) pl.getInventory().removeItem(new ItemStack(mat, amt));
                }
            }
            case "removehelditem" -> {
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) pl.getInventory().setItemInMainHand(null);
                }
            }
            case "consumeslot" -> {
                int slot = (int) executor.evalNumeric(eff, "slot", 0, ctx, null);
                int amt = (int) Math.max(1, executor.evalNumeric(eff, "amount", 1, ctx, null));
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) {
                        ItemStack st = pl.getInventory().getItem(slot);
                        if (st != null && !st.getType().isAir()) {
                            st.setAmount(Math.max(0, st.getAmount() - amt));
                        }
                    }
                }
            }
            case "setmaterialcooldown" -> {
                Material mat = Material.matchMaterial(p.getOrDefault("material", caster.getInventory().getItemInMainHand().getType().name()).toUpperCase(Locale.ROOT));
                int ticks = (int) Math.max(1, executor.evalNumeric(eff, "ticks", 20, ctx, null));
                if (mat != null) {
                    for (Entity e : batch.entities()) if (e instanceof Player pl) pl.setCooldown(mat, ticks);
                }
            }
            case "giveexperiencelevels" -> {
                int amt = (int) executor.evalNumeric(eff, "amount", 1, ctx, null);
                for (Entity e : batch.entities()) if (e instanceof Player pl) pl.giveExpLevels(amt);
            }
            case "takeexperiencelevels" -> {
                int amt = (int) executor.evalNumeric(eff, "amount", 1, ctx, null);
                for (Entity e : batch.entities()) if (e instanceof Player pl) pl.giveExpLevels(-amt);
            }
            case "clearexperience" -> {
                for (Entity e : batch.entities()) if (e instanceof Player pl) { pl.setExp(0); pl.setTotalExperience(0); }
            }
            case "clearexperiencelevels" -> {
                for (Entity e : batch.entities()) if (e instanceof Player pl) pl.setLevel(0);
            }
            case "currencygive", "currencytake" -> {
                if (plugin.getIntegrationManager() == null || plugin.getIntegrationManager().getVaultHook() == null) {
                    plugin.getLogger().warning("[CustomSkills] Mechanic '" + m + "' requires Vault.");
                    return;
                }
                double amt = executor.evalNumeric(eff, "amount", 10.0, ctx, null);
                for (Entity e : batch.entities()) {
                    if (e instanceof Player pl) {
                        if ("currencygive".equals(m)) plugin.getIntegrationManager().getVaultHook().deposit(pl, amt);
                        else plugin.getIntegrationManager().getVaultHook().withdraw(pl, amt);
                    }
                }
            }
            case "setscore", "modifyscore" -> {
                Scoreboard sb = Bukkit.getScoreboardManager() != null ? Bukkit.getScoreboardManager().getMainScoreboard() : null;
                if (sb == null) return;
                Objective obj = sb.getObjective(p.getOrDefault("objective", ""));
                if (obj == null) return;
                int val = (int) executor.evalNumeric(eff, "value", executor.evalNumeric(eff, "amount", 1, ctx, null), ctx, null);
                for (Entity e : batch.entities()) {
                    var sc = obj.getScore(e.getName());
                    sc.setScore("setscore".equals(m) ? val : sc.getScore() + val);
                }
            }
            case "addtag" -> {
                String tag = ctx.resolvePlaceholders(p.getOrDefault("tag", ""), ctx.getPrimaryTarget(), variableStore);
                if (!tag.isEmpty()) for (Entity e : batch.entities()) e.addScoreboardTag(tag);
            }
            case "removetag" -> {
                String tag = ctx.resolvePlaceholders(p.getOrDefault("tag", ""), ctx.getPrimaryTarget(), variableStore);
                if (!tag.isEmpty()) for (Entity e : batch.entities()) e.removeScoreboardTag(tag);
            }

            // --- Consume (Damage + Heal) ---
            case "consume" -> {
                double dmg = executor.evalNumeric(eff, "damage", executor.evalNumeric(eff, "amount", 4.0, ctx, null), ctx, null) * power;
                double heal = executor.evalNumeric(eff, "heal", dmg * 0.5, ctx, null);
                for (Entity e : batch.entities()) {
                    if (e instanceof LivingEntity le && !e.equals(caster)) {
                        SkillDamageHelper.dealSkillDamage(plugin, caster, le, dmg, false, false, ctx.getRecursionDepth() + 1);
                        var attr = caster.getAttribute(Attribute.MAX_HEALTH);
                        double max = attr != null ? attr.getValue() : 20.0;
                        caster.setHealth(Math.min(max, caster.getHealth() + heal));
                    }
                }
            }
            default -> {}
        }
    }

    private void runProjectileOrAura(String m, EffectLineSpec eff, SkillExecutionContext ctx, TargetResolver.TargetBatch batch, double power, SkillConfig cfg) {
        Player caster = ctx.getCaster();
        if (!executor.canStartPlayerTask(caster.getUniqueId(), cfg)) return;
        Map<String, String> p = eff.params();

        if ("aura".equals(m)) {
            int dur = (int) Math.max(5, executor.evalNumeric(eff, "duration", 100, ctx, null));
            int interval = (int) Math.max(2, executor.evalNumeric(eff, "interval", 10, ctx, null));
            String onStart = p.getOrDefault("onstart", "");
            String onTick = p.getOrDefault("ontick", p.getOrDefault("skill", ""));
            String onEnd = p.getOrDefault("onend", "");
            if (!onStart.isBlank()) executor.executeSubSkill(onStart, ctx, power);

            final int[] elapsed = {0};
            PlatformScheduler.TaskHandle h = plugin.getPlatformScheduler().runEntityTimer(caster, taskHandle -> {
                if (!caster.isOnline() || !plugin.isEnabled() || elapsed[0] >= dur) {
                    taskHandle.cancel();
                    executor.untrackTask(caster.getUniqueId(), taskHandle);
                    if (caster.isOnline() && !onEnd.isBlank()) executor.executeSubSkill(onEnd, ctx, power);
                    return;
                }
                elapsed[0] += interval;
                if (!onTick.isBlank()) executor.executeSubSkill(onTick, ctx, power);
            }, interval, interval);
            executor.trackTask(caster.getUniqueId(), h);
            return;
        }

        // Projectile / Missile / Orbital / Totem / Slash / Polygon
        Location pos = caster.getEyeLocation().clone();
        Vector vel = pos.getDirection().normalize().multiply(executor.evalNumeric(eff, "velocity", 1.2, ctx, null));
        double hitRadius = executor.evalNumeric(eff, "hitradius", 1.5, ctx, null);
        int maxSteps = Math.min(cfg.maxProjectileSteps(), (int) Math.max(4, executor.evalNumeric(eff, "maxrange", 30, ctx, null)));
        Particle pt = MinecraftRegistryHelper.resolveParticle(p.getOrDefault("particle", "FLAME"));
        String onHit = p.getOrDefault("onhit", p.getOrDefault("skill", ""));

        final int[] step = {0};
        PlatformScheduler.TaskHandle h = plugin.getPlatformScheduler().runEntityTimer(caster, taskHandle -> {
            if (!caster.isOnline() || !plugin.isEnabled() || step[0] >= maxSteps) {
                taskHandle.cancel();
                executor.untrackTask(caster.getUniqueId(), taskHandle);
                return;
            }
            step[0]++;
            pos.add(vel);
            if (pt != null) executor.spawnParticleOptimized(pos, pt, 2, 0.05, 0.05, 0.05, 0, null);
            if (pos.getBlock().getType().isSolid()) {
                taskHandle.cancel();
                executor.untrackTask(caster.getUniqueId(), taskHandle);
                return;
            }
            for (Entity e : pos.getWorld().getNearbyEntities(pos, hitRadius, hitRadius, hitRadius)) {
                if (e instanceof LivingEntity && !e.equals(caster)) {
                    if (!onHit.isBlank()) {
                        var sub = executor.getRegistry().getSkill(onHit);
                        if (sub != null) {
                            executor.executeSkill(sub, new SkillExecutionContext(
                                    caster, ctx.getLevel(), e, e, pos, ctx.getEventDamage(), ctx.getSourceEvent(),
                                    power, ctx.getRecursionDepth() + 1, ctx.getActiveSkillChain()));
                        }
                    }
                    taskHandle.cancel();
                    executor.untrackTask(caster.getUniqueId(), taskHandle);
                    return;
                }
            }
        }, 1L, 1L);
        executor.trackTask(caster.getUniqueId(), h);
    }

    private List<Location> allLocations(TargetResolver.TargetBatch batch) {
        List<Location> out = new ArrayList<>(batch.locations().size() + batch.entities().size());
        out.addAll(batch.locations());
        for (Entity e : batch.entities()) if (e != null && e.isValid()) out.add(e.getLocation());
        return out;
    }
}
