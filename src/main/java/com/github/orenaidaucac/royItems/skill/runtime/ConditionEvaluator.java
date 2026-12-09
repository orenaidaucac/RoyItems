package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.skill.math.CompiledExpression;
import com.github.orenaidaucac.royItems.skill.model.ConditionAction;
import com.github.orenaidaucac.royItems.skill.model.ConditionSpec;
import com.github.orenaidaucac.royItems.skill.model.NumericRange;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.Cancellable;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Evaluates MythicMobs-style conditions, composite boolean groups, and condition actions.
 */
public final class ConditionEvaluator {

    private final RoyItems plugin;
    private final SkillVariableStore variableStore;
    private final SkillCooldownManager cooldownManager;
    private final SkillTickCache tickCache;
    private final Set<String> warnedMissingPlugins = ConcurrentHashMap.newKeySet();

    public record EvaluationOutcome(boolean passed, double powerMultiplier, String castSkill, boolean replaceSkill) {}

    public ConditionEvaluator(RoyItems plugin, SkillVariableStore variableStore, SkillCooldownManager cooldownManager) {
        this(plugin, variableStore, cooldownManager, null);
    }

    public ConditionEvaluator(
            RoyItems plugin,
            SkillVariableStore variableStore,
            SkillCooldownManager cooldownManager,
            SkillTickCache tickCache
    ) {
        this.plugin = plugin;
        this.variableStore = variableStore;
        this.cooldownManager = cooldownManager;
        this.tickCache = tickCache;
    }

    public EvaluationOutcome evaluateAll(
            List<ConditionSpec> conditions,
            SkillExecutionContext ctx,
            Entity explicitTarget,
            int inheritedTargetCount,
            SkillExecutor executor
    ) {
        if (conditions == null || conditions.isEmpty()) {
            return new EvaluationOutcome(true, 1.0, null, false);
        }
        List<ConditionSpec> ordered = conditions;
        if (conditions.size() > 1 && executor != null && executor.getConfig().cache().reorderPureConditions() && isPureBooleanChain(conditions)) {
            List<ConditionSpec> sorted = new ArrayList<>(conditions);
            sorted.sort(Comparator.comparingInt(ConditionEvaluator::estimateCost));
            ordered = sorted;
        }
        double power = 1.0;
        for (ConditionSpec spec : ordered) {
            boolean result = evaluateSpec(spec, ctx, explicitTarget, inheritedTargetCount);
            ConditionAction action = spec.action();
            switch (action.type()) {
                case TRUE -> {
                    if (!result) return new EvaluationOutcome(false, power, null, false);
                }
                case FALSE -> {
                    if (result) return new EvaluationOutcome(false, power, null, false);
                }
                case POWER -> {
                    if (result) power *= action.powerMultiplier();
                }
                case CAST -> {
                    if (result && executor != null && action.argument() != null) {
                        executor.executeSubSkill(action.argument(), ctx, 1.0);
                    }
                }
                case CAST_INSTEAD -> {
                    if (result && action.argument() != null) {
                        return new EvaluationOutcome(false, power, action.argument(), true);
                    }
                }
                case OR_ELSE_CAST -> {
                    if (!result && action.argument() != null) {
                        return new EvaluationOutcome(false, power, action.argument(), true);
                    }
                }
            }
        }
        return new EvaluationOutcome(true, power, null, false);
    }

    public boolean evaluateSpec(ConditionSpec spec, SkillExecutionContext ctx, Entity explicitTarget, int inheritedTargetCount) {
        if (spec instanceof ConditionSpec.Composite comp) {
            boolean res;
            if (comp.logic() == ConditionSpec.Logic.AND) {
                res = true;
                for (ConditionSpec child : comp.children()) {
                    if (!evaluateSpec(child, ctx, explicitTarget, inheritedTargetCount)) {
                        res = false;
                        break;
                    }
                }
            } else {
                res = false;
                for (ConditionSpec child : comp.children()) {
                    if (evaluateSpec(child, ctx, explicitTarget, inheritedTargetCount)) {
                        res = true;
                        break;
                    }
                }
            }
            return comp.negated() ? !res : res;
        }

        if (spec instanceof ConditionSpec.Atom atom) {
            Entity subject = switch (atom.scope()) {
                case CASTER -> ctx.getCaster();
                case TARGET -> explicitTarget != null ? explicitTarget : ctx.getPrimaryTarget();
                case TRIGGER -> ctx.getTriggerEntity();
            };
            int ttl = tickCache != null && plugin != null && plugin.getSkillManager() != null
                    ? plugin.getSkillManager().getConfig().cache().conditionTtlTicks()
                    : 0;
            boolean cacheable = ttl > 0 && subject != null && isCacheableExpensiveCondition(atom.name());
            if (cacheable) {
                UUID casterId = ctx.getCaster() != null ? ctx.getCaster().getUniqueId() : null;
                Boolean cached = tickCache.getCachedCondition(casterId, subject.getUniqueId(), atom.hashCode(), ttl);
                if (cached != null) {
                    return atom.negated() ? !cached : cached;
                }
            }
            boolean raw = evaluateAtom(atom, subject, ctx, inheritedTargetCount);
            if (cacheable) {
                UUID casterId = ctx.getCaster() != null ? ctx.getCaster().getUniqueId() : null;
                tickCache.putCachedCondition(casterId, subject.getUniqueId(), atom.hashCode(), raw, ttl);
            }
            return atom.negated() ? !raw : raw;
        }
        return false;
    }

    private boolean evaluateAtom(ConditionSpec.Atom atom, Entity subject, SkillExecutionContext ctx, int inheritedTargetCount) {
        String name = atom.name();
        Map<String, String> p = atom.params();
        Player caster = ctx.getCaster();
        Location loc = subject != null ? subject.getLocation() : ctx.getOrigin();

        return switch (name) {
            // --- Entity State ---
            case "health" -> subject instanceof LivingEntity le && matchRange(p, "health", "amount", le.getHealth(), ctx, subject);
            case "healthpercent" -> {
                if (!(subject instanceof LivingEntity le)) yield false;
                var attr = le.getAttribute(Attribute.MAX_HEALTH);
                double max = attr != null && attr.getValue() > 0 ? attr.getValue() : 20.0;
                double pct = (le.getHealth() / max) * 100.0;
                yield matchRange(p, "percent", "amount", pct, ctx, subject);
            }
            case "foodlevel" -> subject instanceof Player pl && matchRange(p, "level", "amount", pl.getFoodLevel(), ctx, subject);
            case "foodsaturation" -> subject instanceof Player pl && matchRange(p, "level", "amount", pl.getSaturation(), ctx, subject);
            case "gamemode" -> subject instanceof Player pl && pl.getGameMode().name().equalsIgnoreCase(p.getOrDefault("mode", p.getOrDefault("type", "")));
            case "crouching", "sneaking" -> subject instanceof Player pl && pl.isSneaking();
            case "sprinting" -> subject instanceof Player pl && pl.isSprinting();
            case "onground" -> subject != null && subject.isOnGround();
            case "gliding" -> subject instanceof LivingEntity le && le.isGliding();
            case "isflying", "flying" -> subject instanceof Player pl && pl.isFlying();
            case "moving" -> subject != null && subject.getVelocity().lengthSquared() > 0.002;
            case "mounted" -> subject != null && subject.isInsideVehicle();
            case "blocking" -> subject instanceof Player pl && pl.isBlocking();
            case "burning" -> subject != null && subject.getFireTicks() > 0;
            case "isfrozen" -> subject != null && subject.isFrozen();
            case "isinvulnerable" -> subject != null && subject.isInvulnerable();
            case "isbaby" -> subject instanceof Ageable ag && !ag.isAdult();
            case "haspotioneffect" -> {
                if (!(subject instanceof LivingEntity le)) yield false;
                PotionEffectType pet = MinecraftRegistryHelper.resolvePotion(p.getOrDefault("type", ""));
                yield pet != null && le.hasPotionEffect(pet);
            }
            case "hastag" -> subject != null && subject.getScoreboardTags().contains(ctx.resolvePlaceholders(p.getOrDefault("tag", ""), subject, variableStore));
            case "haspermission" -> subject != null && subject.hasPermission(ctx.resolvePlaceholders(p.getOrDefault("permission", p.getOrDefault("perm", "")), subject, variableStore));
            case "altitude" -> loc != null && matchRange(p, "height", "amount", heightAboveGround(loc), ctx, subject);
            case "fallspeed" -> subject != null && matchRange(p, "speed", "amount", Math.max(0.0, -subject.getVelocity().getY()), ctx, subject);
            case "velocity" -> subject != null && matchRange(p, "speed", "amount", subject.getVelocity().length(), ctx, subject);
            case "motionx" -> subject != null && matchRange(p, "amount", "x", subject.getVelocity().getX(), ctx, subject);
            case "motiony" -> subject != null && matchRange(p, "amount", "y", subject.getVelocity().getY(), ctx, subject);
            case "motionz" -> subject != null && matchRange(p, "amount", "z", subject.getVelocity().getZ(), ctx, subject);
            case "pitch" -> loc != null && matchRange(p, "pitch", "amount", loc.getPitch(), ctx, subject);
            case "yaw" -> loc != null && matchRange(p, "yaw", "amount", loc.getYaw(), ctx, subject);
            case "name" -> subject != null && subject.getName().equalsIgnoreCase(ctx.resolvePlaceholders(p.getOrDefault("name", ""), subject, variableStore));
            case "entitytype" -> {
                if (subject == null) yield false;
                EntityType et = MinecraftRegistryHelper.resolveEntityType(p.getOrDefault("type", ""));
                yield et != null && subject.getType() == et;
            }
            case "isplayer" -> subject instanceof Player;
            case "ismonster" -> subject instanceof Monster;
            case "isliving" -> subject instanceof LivingEntity;
            case "ismythicmob" -> plugin.getIntegrationManager() != null && plugin.getIntegrationManager().getMythicMobsHook() != null
                    && subject != null && plugin.getIntegrationManager().getMythicMobsHook().isMythicMob(subject);
            case "mythicmobtype" -> plugin.getIntegrationManager() != null && plugin.getIntegrationManager().getMythicMobsHook() != null
                    && subject != null && plugin.getIntegrationManager().getMythicMobsHook().isMythicMob(subject)
                    && subject.getName().equalsIgnoreCase(p.getOrDefault("type", ""));
            case "level" -> subject instanceof Player pl && matchRange(p, "level", "amount", pl.getLevel(), ctx, subject);
            case "enchantinglevel" -> subject instanceof Player pl && matchRange(p, "level", "amount", pl.getLevel(), ctx, subject);
            case "enchantingexperience" -> subject instanceof Player pl && matchRange(p, "amount", "exp", pl.getTotalExperience(), ctx, subject);
            case "hasfreeinventoryslot" -> subject instanceof Player pl && pl.getInventory().firstEmpty() >= 0;
            case "hasoffhand" -> {
                if (!(subject instanceof LivingEntity le) || le.getEquipment() == null) yield false;
                ItemStack off = le.getEquipment().getItemInOffHand();
                yield off != null && !off.getType().isAir();
            }

            // --- Equipment & Items ---
            case "holding" -> checkEquipmentMaterial(subject, true, p.getOrDefault("material", p.getOrDefault("m", "")));
            case "wearing" -> checkWearingMaterial(subject, p.getOrDefault("material", p.getOrDefault("m", "")));
            case "hasitem" -> {
                if (!(subject instanceof Player pl)) yield false;
                Material mat = Material.matchMaterial(p.getOrDefault("material", p.getOrDefault("type", "")).toUpperCase(Locale.ROOT));
                int reqAmt = (int) evalParam(p.getOrDefault("amount", "1"), ctx, subject, 1.0);
                yield mat != null && pl.getInventory().contains(mat, reqAmt);
            }
            case "hasenchantment" -> {
                if (!(subject instanceof LivingEntity le) || le.getEquipment() == null) yield false;
                ItemStack hand = le.getEquipment().getItemInMainHand();
                Enchantment ench = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(p.getOrDefault("enchantment", p.getOrDefault("type", "")).toLowerCase(Locale.ROOT)));
                yield ench != null && hand.containsEnchantment(ench);
            }
            case "itemissimilar" -> {
                if (!(subject instanceof LivingEntity le) || le.getEquipment() == null || caster == null) yield false;
                yield le.getEquipment().getItemInMainHand().isSimilar(caster.getInventory().getItemInMainHand());
            }
            case "itemtype" -> checkRoyItemType(subject, p.getOrDefault("type", ""));
            case "triggeritemtype" -> checkRoyItemType(ctx.getTriggerEntity(), p.getOrDefault("type", ""));
            case "materialisoncooldown" -> {
                if (!(subject instanceof Player pl)) yield false;
                Material mat = Material.matchMaterial(p.getOrDefault("material", "").toUpperCase(Locale.ROOT));
                yield mat != null && pl.hasCooldown(mat);
            }
            case "skilloncooldown" -> {
                if (caster == null) yield false;
                String sId = p.getOrDefault("skill", "");
                yield cooldownManager.isSkillOnCooldown(caster.getUniqueId(), sId);
            }

            // --- Environment & Location ---
            case "day" -> loc != null && loc.getWorld() != null && loc.getWorld().getTime() < 12300;
            case "night" -> loc != null && loc.getWorld() != null && loc.getWorld().getTime() >= 13000;
            case "dawn" -> loc != null && loc.getWorld() != null && (loc.getWorld().getTime() >= 23000 || loc.getWorld().getTime() < 1000);
            case "dusk" -> loc != null && loc.getWorld() != null && loc.getWorld().getTime() >= 12000 && loc.getWorld().getTime() < 13500;
            case "worldtime" -> loc != null && loc.getWorld() != null && matchRange(p, "time", "amount", loc.getWorld().getTime(), ctx, subject);
            case "raining" -> loc != null && loc.getWorld() != null && loc.getWorld().hasStorm();
            case "thundering" -> loc != null && loc.getWorld() != null && loc.getWorld().isThundering();
            case "sunny" -> loc != null && loc.getWorld() != null && !loc.getWorld().hasStorm() && !loc.getWorld().isThundering();
            case "lunarphase" -> loc != null && loc.getWorld() != null && matchRange(p, "phase", "amount", (loc.getWorld().getFullTime() / 24000L) % 8L, ctx, subject);
            case "biome" -> loc != null && loc.getBlock().getBiome().getKey().getKey().equalsIgnoreCase(p.getOrDefault("biome", p.getOrDefault("type", "")));
            case "biometype" -> loc != null && loc.getBlock().getBiome().getKey().getKey().toUpperCase(Locale.ROOT).contains(p.getOrDefault("type", "").toUpperCase(Locale.ROOT));
            case "blocktype" -> loc != null && loc.getBlock().getType().name().equalsIgnoreCase(p.getOrDefault("type", ""));
            case "onblock" -> loc != null && loc.clone().subtract(0, 1, 0).getBlock().getType().name().equalsIgnoreCase(p.getOrDefault("type", ""));
            case "blocktypeinradius" -> checkBlockInRadius(loc, p, ctx, subject);
            case "world" -> loc != null && loc.getWorld() != null && loc.getWorld().getName().equalsIgnoreCase(p.getOrDefault("world", p.getOrDefault("name", "")));
            case "dimension" -> loc != null && loc.getWorld() != null && loc.getWorld().getEnvironment().name().equalsIgnoreCase(p.getOrDefault("dimension", p.getOrDefault("type", "")));
            case "lightlevel" -> loc != null && matchRange(p, "level", "amount", loc.getBlock().getLightLevel(), ctx, subject);
            case "skylightlevel" -> loc != null && matchRange(p, "level", "amount", loc.getBlock().getLightFromSky(), ctx, subject);
            case "height" -> loc != null && matchRange(p, "height", "amount", loc.getY(), ctx, subject);
            case "heightabove" -> loc != null && loc.getY() > evalParam(p.getOrDefault("height", "0"), ctx, subject, 0);
            case "heightbelow" -> loc != null && loc.getY() < evalParam(p.getOrDefault("height", "320"), ctx, subject, 320);
            case "inside" -> loc != null && loc.getWorld() != null && loc.getBlock().getLightFromSky() < 15;
            case "outside" -> loc != null && loc.getWorld() != null && loc.getBlock().getLightFromSky() >= 15;
            case "structure" -> false; // Paper async-safe structure lookup requires async chunk; conservative false
            case "localdifficulty" -> loc != null && loc.getWorld() != null && matchRange(p, "difficulty", "amount", loc.getWorld().getDifficulty().ordinal(), ctx, subject);
            case "distancefromspawn" -> loc != null && loc.getWorld() != null && matchRange(p, "distance", "amount", loc.distance(loc.getWorld().getSpawnLocation()), ctx, subject);

            // --- Relation ---
            case "distance" -> caster != null && subject != null && caster.getWorld().equals(subject.getWorld())
                    && matchRange(p, "distance", "amount", caster.getLocation().distance(subject.getLocation()), ctx, subject);
            case "distancefromlocation" -> {
                if (loc == null || loc.getWorld() == null) yield false;
                double x = evalParam(p.getOrDefault("x", "0"), ctx, subject, 0);
                double y = evalParam(p.getOrDefault("y", "0"), ctx, subject, 0);
                double z = evalParam(p.getOrDefault("z", "0"), ctx, subject, 0);
                yield matchRange(p, "distance", "amount", loc.distance(new Location(loc.getWorld(), x, y, z)), ctx, subject);
            }
            case "fieldofview" -> checkFov(caster, subject, evalParam(p.getOrDefault("angle", "60"), ctx, subject, 60));
            case "lineofsight" -> caster != null && subject != null && caster.hasLineOfSight(subject);
            case "targetwithin" -> caster != null && ctx.getPrimaryTarget() != null && caster.getWorld().equals(ctx.getPrimaryTarget().getWorld())
                    && caster.getLocation().distance(ctx.getPrimaryTarget().getLocation()) <= evalParam(p.getOrDefault("distance", "10"), ctx, subject, 10);
            case "targetnotwithin" -> caster != null && (ctx.getPrimaryTarget() == null || !caster.getWorld().equals(ctx.getPrimaryTarget().getWorld())
                    || caster.getLocation().distance(ctx.getPrimaryTarget().getLocation()) > evalParam(p.getOrDefault("distance", "10"), ctx, subject, 10));
            case "iscaster" -> caster != null && subject != null && caster.getUniqueId().equals(subject.getUniqueId());
            case "samefaction" -> false;
            case "xdiff" -> caster != null && subject != null && matchRange(p, "diff", "amount", Math.abs(caster.getLocation().getX() - subject.getLocation().getX()), ctx, subject);
            case "ydiff" -> caster != null && subject != null && matchRange(p, "diff", "amount", Math.abs(caster.getLocation().getY() - subject.getLocation().getY()), ctx, subject);
            case "zdiff" -> caster != null && subject != null && matchRange(p, "diff", "amount", Math.abs(caster.getLocation().getZ() - subject.getLocation().getZ()), ctx, subject);
            case "lookingat" -> caster != null && subject != null && caster.getTargetEntity(16) == subject;
            case "boundingboxesoverlap" -> caster != null && subject != null && caster.getBoundingBox().overlaps(subject.getBoundingBox());
            case "cuboid", "inbounds" -> checkCuboid(loc, p, ctx, subject);

            // --- Counting ---
            case "playersinradius" -> countEntities(loc, evalParam(p.getOrDefault("radius", "10"), ctx, subject, 10), e -> e instanceof Player, p, ctx, subject);
            case "livinginradius" -> countEntities(loc, evalParam(p.getOrDefault("radius", "10"), ctx, subject, 10), e -> e instanceof LivingEntity, p, ctx, subject);
            case "mobsinradius" -> countEntities(loc, evalParam(p.getOrDefault("radius", "10"), ctx, subject, 10), e -> e instanceof Mob, p, ctx, subject);
            case "playerwithin" -> loc != null && loc.getWorld() != null && loc.getWorld().getNearbyEntities(loc,
                    evalParam(p.getOrDefault("distance", "10"), ctx, subject, 10),
                    evalParam(p.getOrDefault("distance", "10"), ctx, subject, 10),
                    evalParam(p.getOrDefault("distance", "10"), ctx, subject, 10), e -> e instanceof Player && !e.equals(caster)).size() > 0;
            case "playernotwithin" -> loc == null || loc.getWorld() == null || loc.getWorld().getNearbyEntities(loc,
                    evalParam(p.getOrDefault("distance", "10"), ctx, subject, 10),
                    evalParam(p.getOrDefault("distance", "10"), ctx, subject, 10),
                    evalParam(p.getOrDefault("distance", "10"), ctx, subject, 10), e -> e instanceof Player && !e.equals(caster)).isEmpty();
            case "playersinworld" -> loc != null && loc.getWorld() != null && matchRange(p, "amount", "players", loc.getWorld().getPlayers().size(), ctx, subject);
            case "playersonline" -> matchRange(p, "amount", "players", Bukkit.getOnlinePlayers().size(), ctx, subject);

            // --- Combat Meta ---
            case "damageamount" -> matchRange(p, "amount", "damage", ctx.getEventDamage(), ctx, subject);
            case "damagecause", "damagetag" -> ctx.getSourceEvent() instanceof EntityDamageEvent ede
                    && ede.getCause().name().equalsIgnoreCase(p.getOrDefault("cause", p.getOrDefault("type", "")));
            case "lastdamagecause" -> subject != null && subject.getLastDamageCause() != null
                    && subject.getLastDamageCause().getCause().name().equalsIgnoreCase(p.getOrDefault("cause", ""));
            case "iscancelled" -> ctx.getSourceEvent() instanceof Cancellable canc && canc.isCancelled();
            case "bowtension" -> ctx.getSourceEvent() instanceof EntityShootBowEvent bow
                    && matchRange(p, "tension", "amount", bow.getForce(), ctx, subject);

            // --- Variables & Comparison ---
            case "chance" -> {
                double c = evalParam(p.getOrDefault("chance", p.getOrDefault("amount", "1.0")), ctx, subject, 1.0);
                double roll = ThreadLocalRandom.current().nextDouble();
                yield c > 1.0 ? (roll * 100.0 < c) : (roll < c);
            }
            case "comparevalues" -> {
                double a = evalParam(p.getOrDefault("val1", p.getOrDefault("a", "0")), ctx, subject, 0);
                double b = evalParam(p.getOrDefault("val2", p.getOrDefault("b", "0")), ctx, subject, 0);
                String op = p.getOrDefault("op", "==").trim();
                yield switch (op) {
                    case ">" -> a > b;
                    case ">=" -> a >= b;
                    case "<" -> a < b;
                    case "<=" -> a <= b;
                    case "!=" -> Math.abs(a - b) >= 1e-6;
                    default -> Math.abs(a - b) < 1e-6;
                };
            }
            case "stringequals" -> {
                String a = ctx.resolvePlaceholders(p.getOrDefault("val1", p.getOrDefault("a", "")), subject, variableStore);
                String b = ctx.resolvePlaceholders(p.getOrDefault("val2", p.getOrDefault("b", "")), subject, variableStore);
                yield a.equalsIgnoreCase(b);
            }
            case "stringempty" -> ctx.resolvePlaceholders(p.getOrDefault("val", p.getOrDefault("value", "")), subject, variableStore).isEmpty();
            case "stringnotempty" -> !ctx.resolvePlaceholders(p.getOrDefault("val", p.getOrDefault("value", "")), subject, variableStore).isEmpty();
            case "variableequals" -> {
                Object v = lookupVar(p.getOrDefault("var", ""), ctx, subject);
                String target = ctx.resolvePlaceholders(p.getOrDefault("value", ""), subject, variableStore);
                yield v != null && v.toString().equalsIgnoreCase(target);
            }
            case "variablecontains" -> {
                Object v = lookupVar(p.getOrDefault("var", ""), ctx, subject);
                String target = ctx.resolvePlaceholders(p.getOrDefault("value", ""), subject, variableStore);
                yield v != null && v.toString().toLowerCase(Locale.ROOT).contains(target.toLowerCase(Locale.ROOT));
            }
            case "variableinrange" -> {
                Object v = lookupVar(p.getOrDefault("var", ""), ctx, subject);
                if (v instanceof Number n) yield matchRange(p, "value", "amount", n.doubleValue(), ctx, subject);
                yield false;
            }
            case "variableisset" -> lookupVar(p.getOrDefault("var", ""), ctx, subject) != null;
            case "score", "globalscore" -> checkScore(p, subject, name.equals("globalscore"), ctx);
            case "targets" -> matchRange(p, "amount", "targets", inheritedTargetCount, ctx, subject);

            // --- Plugin-dependent ---
            case "region" -> checkRegion(loc, p.getOrDefault("region", p.getOrDefault("regions", "")), true);
            case "notinregion" -> checkRegion(loc, p.getOrDefault("region", p.getOrDefault("regions", "")), false);
            case "hascurrency" -> checkCurrency(subject, p, ctx);
            case "plugin" -> Bukkit.getPluginManager().isPluginEnabled(p.getOrDefault("plugin", p.getOrDefault("name", "")));
            case "inclaim", "nearclaim" -> {
                warnMissingPluginOnce("ClaimPlugin", "Condition '" + name + "' requires a supported claim plugin (not hooked); returning false.");
                yield false;
            }
            default -> false;
        };
    }

    private boolean matchRange(Map<String, String> p, String k1, String k2, double value, SkillExecutionContext ctx, Entity target) {
        String raw = p.getOrDefault(k1, p.get(k2));
        if (raw == null) return false;
        try {
            return NumericRange.parse(raw).matches(value);
        } catch (NumberFormatException e) {
            try {
                double compiled = CompiledExpression.compile(raw).evaluate(ctx.mathLookup(target, variableStore));
                return Math.abs(value - compiled) < 1e-6;
            } catch (Exception ignored) {
                return false;
            }
        }
    }

    private double evalParam(String raw, SkillExecutionContext ctx, Entity target, double def) {
        if (raw == null || raw.isBlank()) return def;
        try {
            return CompiledExpression.compile(raw).evaluate(ctx.mathLookup(target, variableStore));
        } catch (Exception e) {
            return def;
        }
    }

    private double heightAboveGround(Location loc) {
        Location scan = loc.clone();
        while (scan.getY() > loc.getWorld().getMinHeight() && !scan.getBlock().getType().isSolid()) {
            scan.subtract(0, 1, 0);
        }
        return Math.max(0.0, loc.getY() - scan.getY());
    }

    private boolean checkEquipmentMaterial(Entity e, boolean mainHand, String matName) {
        if (!(e instanceof LivingEntity le) || le.getEquipment() == null || matName.isEmpty()) return false;
        ItemStack stack = mainHand ? le.getEquipment().getItemInMainHand() : le.getEquipment().getItemInOffHand();
        Material m = Material.matchMaterial(matName.toUpperCase(Locale.ROOT));
        return m != null && stack.getType() == m;
    }

    private boolean checkWearingMaterial(Entity e, String matName) {
        if (!(e instanceof LivingEntity le) || le.getEquipment() == null || matName.isEmpty()) return false;
        Material m = Material.matchMaterial(matName.toUpperCase(Locale.ROOT));
        if (m == null) return false;
        EntityEquipment eq = le.getEquipment();
        for (ItemStack armor : eq.getArmorContents()) {
            if (armor != null && armor.getType() == m) return true;
        }
        return false;
    }

    private boolean checkRoyItemType(Entity e, String rawType) {
        if (!(e instanceof LivingEntity le) || le.getEquipment() == null) return false;
        ItemType expected = ItemType.fromString(rawType);
        if (expected == null || plugin.getItemPDCManager() == null) return false;
        ItemStack hand = le.getEquipment().getItemInMainHand();
        String id = plugin.getItemPDCManager().getId(hand);
        ItemType actual = plugin.getItemPDCManager().getType(hand);
        return id != null && actual == expected;
    }

    private boolean checkBlockInRadius(Location loc, Map<String, String> p, SkillExecutionContext ctx, Entity subject) {
        if (loc == null || loc.getWorld() == null) return false;
        Material mat = Material.matchMaterial(p.getOrDefault("type", "").toUpperCase(Locale.ROOT));
        if (mat == null) return false;
        int r = (int) Math.min(8, Math.max(1, evalParam(p.getOrDefault("radius", "3"), ctx, subject, 3)));
        Block center = loc.getBlock();
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (center.getRelative(dx, dy, dz).getType() == mat) return true;
                }
            }
        }
        return false;
    }

    private boolean checkFov(Player caster, Entity subject, double angleDeg) {
        if (caster == null || subject == null || !caster.getWorld().equals(subject.getWorld())) return false;
        Vector dir = caster.getEyeLocation().getDirection().normalize();
        Vector toTarget = subject.getLocation().toVector().subtract(caster.getEyeLocation().toVector()).normalize();
        double dot = Math.max(-1.0, Math.min(1.0, dir.dot(toTarget)));
        double deg = Math.toDegrees(Math.acos(dot));
        return deg <= angleDeg / 2.0;
    }

    private boolean checkCuboid(Location loc, Map<String, String> p, SkillExecutionContext ctx, Entity subject) {
        if (loc == null) return false;
        double x1 = evalParam(p.getOrDefault("x1", "0"), ctx, subject, 0);
        double y1 = evalParam(p.getOrDefault("y1", "0"), ctx, subject, 0);
        double z1 = evalParam(p.getOrDefault("z1", "0"), ctx, subject, 0);
        double x2 = evalParam(p.getOrDefault("x2", "0"), ctx, subject, 0);
        double y2 = evalParam(p.getOrDefault("y2", "0"), ctx, subject, 0);
        double z2 = evalParam(p.getOrDefault("z2", "0"), ctx, subject, 0);
        return loc.getX() >= Math.min(x1, x2) && loc.getX() <= Math.max(x1, x2)
                && loc.getY() >= Math.min(y1, y2) && loc.getY() <= Math.max(y1, y2)
                && loc.getZ() >= Math.min(z1, z2) && loc.getZ() <= Math.max(z1, z2);
    }

    private boolean countEntities(Location loc, double r, java.util.function.Predicate<Entity> pred,
                                  Map<String, String> p, SkillExecutionContext ctx, Entity subject) {
        if (loc == null || loc.getWorld() == null) return false;
        int count = loc.getWorld().getNearbyEntities(loc, r, r, r, pred).size();
        return matchRange(p, "amount", "count", count, ctx, subject);
    }

    private Object lookupVar(String rawVar, SkillExecutionContext ctx, Entity subject) {
        if (rawVar == null || rawVar.isBlank()) return null;
        String[] parts = rawVar.trim().split("\\.", 2);
        String scope = parts.length == 2 ? parts[0].toLowerCase(Locale.ROOT) : "caster";
        String name = parts.length == 2 ? parts[1].toLowerCase(Locale.ROOT) : parts[0].toLowerCase(Locale.ROOT);
        if ("skill".equals(scope)) return ctx.getSkillVariables().get(name);
        if ("global".equals(scope)) return variableStore.get("global", null, name);
        if ("world".equals(scope) && ctx.getCaster() != null) return variableStore.get("world", ctx.getCaster().getWorld().getUID(), name);
        if ("target".equals(scope) && subject != null) return variableStore.get("target", subject.getUniqueId(), name);
        return ctx.getCaster() != null ? variableStore.get("caster", ctx.getCaster().getUniqueId(), name) : null;
    }

    private boolean checkScore(Map<String, String> p, Entity subject, boolean global, SkillExecutionContext ctx) {
        Scoreboard sb = Bukkit.getScoreboardManager() != null ? Bukkit.getScoreboardManager().getMainScoreboard() : null;
        if (sb == null) return false;
        Objective obj = sb.getObjective(p.getOrDefault("objective", ""));
        if (obj == null) return false;
        String entry = global ? p.getOrDefault("entry", "global") : (subject != null ? subject.getName() : "");
        int score = obj.getScore(entry).getScore();
        return matchRange(p, "value", "amount", score, ctx, subject);
    }

    private boolean checkRegion(Location loc, String regionList, boolean mustBeIn) {
        if (plugin.getIntegrationManager() == null || plugin.getIntegrationManager().getWorldGuardHook() == null) {
            warnMissingPluginOnce("WorldGuard", "Condition 'region'/'notinregion' requires WorldGuard.");
            return false;
        }
        // WorldGuardHook currently exposes canAttack/canBuild; if region name check is unavailable, log once
        warnMissingPluginOnce("WorldGuardRegion", "WorldGuard region-name lookup is not exposed in WorldGuardHook; treating region condition as false.");
        return !mustBeIn;
    }

    private boolean checkCurrency(Entity subject, Map<String, String> p, SkillExecutionContext ctx) {
        if (!(subject instanceof Player pl) || plugin.getIntegrationManager() == null || plugin.getIntegrationManager().getVaultHook() == null) {
            warnMissingPluginOnce("Vault", "Condition 'hascurrency' requires Vault.");
            return false;
        }
        double req = evalParam(p.getOrDefault("amount", "0"), ctx, subject, 0);
        return plugin.getIntegrationManager().getVaultHook().getBalance(pl) >= req;
    }

    private void warnMissingPluginOnce(String key, String message) {
        if (warnedMissingPlugins.add(key)) {
            plugin.getLogger().warning("[CustomSkills] " + message);
        }
    }

    private static boolean isPureBooleanChain(List<ConditionSpec> conditions) {
        for (ConditionSpec spec : conditions) {
            var type = spec.action().type();
            if (type != ConditionAction.Type.TRUE && type != ConditionAction.Type.FALSE) {
                return false;
            }
        }
        return true;
    }

    private static int estimateCost(ConditionSpec spec) {
        if (spec instanceof ConditionSpec.Composite comp) {
            int max = 1;
            for (ConditionSpec child : comp.children()) {
                max = Math.max(max, estimateCost(child));
            }
            return max + 1;
        }
        if (spec instanceof ConditionSpec.Atom atom) {
            return switch (atom.name()) {
                case "playersinradius", "livinginradius", "mobsinradius", "playerwithin", "playernotwithin",
                        "region", "notinregion", "inclaim", "nearclaim", "lookingat", "lineofsight" -> 10;
                case "hascurrency", "score", "globalscore", "playersinworld", "haspotioneffect",
                        "biome", "altitude" -> 4;
                default -> 1;
            };
        }
        return 2;
    }

    private static boolean isCacheableExpensiveCondition(String name) {
        return switch (name) {
            case "playersinradius", "livinginradius", "mobsinradius", "playerwithin", "playernotwithin",
                    "region", "notinregion", "inclaim", "nearclaim", "haspermission", "biome" -> true;
            default -> false;
        };
    }
}
