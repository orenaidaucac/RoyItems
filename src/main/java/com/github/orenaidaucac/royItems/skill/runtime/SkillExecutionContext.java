package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.skill.math.CompiledExpression;
import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.entity.EntityDamageEvent;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mutable per-invocation execution context carrying caster, trigger, target,
 * level, recursion depth, skill-scoped variables, and runtime math bindings.
 */
public final class SkillExecutionContext {

    private static final Pattern VAR_PLACEHOLDER = Pattern.compile("<([a-zA-Z]+)\\.var\\.([a-zA-Z0-9_.-]+)(?:\\|([^>]*))?>");
    private static final ThreadLocal<DecimalFormat> NUMBER_FORMAT =
            ThreadLocal.withInitial(() -> new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.US)));

    private final Player caster;
    private final int level;
    private final Entity triggerEntity;
    private final Entity primaryTarget;
    private final Location origin;
    private double eventDamage;
    private final Event sourceEvent;
    private double powerMultiplier;
    private final int recursionDepth;
    private final Set<String> activeSkillChain;
    private final Map<String, Object> skillVariables;
    private int iteration = 1;
    private boolean cancelled = false;
    private boolean cosmeticsAllowed = true;

    public boolean isCosmeticsAllowed() { return cosmeticsAllowed; }
    public void setCosmeticsAllowed(boolean cosmeticsAllowed) { this.cosmeticsAllowed = cosmeticsAllowed; }

    public SkillExecutionContext(
            Player caster,
            int level,
            Entity triggerEntity,
            Entity primaryTarget,
            Location origin,
            double eventDamage,
            Event sourceEvent,
            double powerMultiplier,
            int recursionDepth,
            Set<String> activeSkillChain
    ) {
        this.caster = caster;
        this.level = Math.max(1, level);
        this.triggerEntity = triggerEntity;
        this.primaryTarget = primaryTarget;
        this.origin = origin != null ? origin.clone() : (caster != null ? caster.getLocation() : null);
        this.eventDamage = eventDamage;
        this.sourceEvent = sourceEvent;
        this.powerMultiplier = powerMultiplier;
        this.recursionDepth = recursionDepth;
        this.activeSkillChain = activeSkillChain != null ? activeSkillChain : new HashSet<>();
        this.skillVariables = new ConcurrentHashMap<>();
    }

    public Player getCaster() { return caster; }
    public int getLevel() { return level; }
    public Entity getTriggerEntity() { return triggerEntity; }
    public Entity getPrimaryTarget() { return primaryTarget; }
    public Location getOrigin() { return origin != null ? origin.clone() : null; }
    public double getEventDamage() { return eventDamage; }
    public void setEventDamage(double eventDamage) { this.eventDamage = Math.max(0.0, eventDamage); }
    public double getEffectiveEventDamage() {
        if (sourceEvent instanceof EntityDamageEvent ede) {
            return Math.max(0.0, ede.getDamage());
        }
        return Math.max(0.0, eventDamage);
    }
    public Event getSourceEvent() { return sourceEvent; }
    public double getPowerMultiplier() { return powerMultiplier; }
    public void setPowerMultiplier(double powerMultiplier) { this.powerMultiplier = powerMultiplier; }
    public int getRecursionDepth() { return recursionDepth; }
    public Set<String> getActiveSkillChain() { return activeSkillChain; }
    public Map<String, Object> getSkillVariables() { return skillVariables; }
    public int getIteration() { return iteration; }
    public void setIteration(int iteration) { this.iteration = iteration; }
    public boolean isCancelled() { return cancelled; }
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }

    public SkillExecutionContext childForSkill(String skillId, double extraPower) {
        Set<String> nextChain = new HashSet<>(activeSkillChain);
        nextChain.add(skillId.toLowerCase(Locale.ROOT));
        SkillExecutionContext child = new SkillExecutionContext(
                caster, level, triggerEntity, primaryTarget, origin, eventDamage, sourceEvent,
                powerMultiplier * extraPower, recursionDepth + 1, nextChain
        );
        child.skillVariables.putAll(this.skillVariables);
        return child;
    }

    public CompiledExpression.VariableLookup mathLookup(Entity currentTarget, SkillVariableStore store) {
        return rawName -> {
            String name = rawName.toLowerCase(Locale.ROOT);
            return switch (name) {
                case "level" -> level;
                case "itr", "skill_var_itr" -> iteration;
                case "damage", "event_damage" -> getEffectiveEventDamage();
                case "health" -> safeHealth(resolveHealthEntity(currentTarget));
                case "max_health" -> safeMaxHealth(resolveHealthEntity(currentTarget));
                case "self_health", "caster_health" -> safeHealth(caster);
                case "self_max_health", "caster_max_health" -> safeMaxHealth(caster);
                case "target_health" -> safeHealth(resolveTargetEntity(currentTarget));
                case "target_max_health" -> safeMaxHealth(resolveTargetEntity(currentTarget));
                case "distance" -> (caster != null && currentTarget != null
                        && caster.getWorld().equals(currentTarget.getWorld()))
                        ? caster.getLocation().distance(currentTarget.getLocation())
                        : 0.0;
                default -> {
                    Object sv = skillVariables.get(name);
                    if (sv instanceof Number n) yield n.doubleValue();
                    if (store != null && caster != null) {
                        double cv = store.getDouble("caster", caster.getUniqueId(), name, Double.NaN);
                        if (!Double.isNaN(cv)) yield cv;
                        double gv = store.getDouble("global", null, name, Double.NaN);
                        if (!Double.isNaN(gv)) yield gv;
                    }
                    yield 0.0;
                }
            };
        };
    }

    private Entity resolveTargetEntity(Entity currentTarget) {
        if (currentTarget instanceof LivingEntity) return currentTarget;
        if (primaryTarget instanceof LivingEntity) return primaryTarget;
        return null;
    }

    private Entity resolveHealthEntity(Entity currentTarget) {
        // If triggered by onDamaged (caster is the victim of EntityDamageEvent), #health#/#max-health# refer to caster
        if (sourceEvent instanceof EntityDamageEvent ede && caster != null && caster.equals(ede.getEntity())) {
            return caster;
        }
        if (currentTarget instanceof LivingEntity) return currentTarget;
        if (primaryTarget instanceof LivingEntity) return primaryTarget;
        return caster;
    }

    private static double safeHealth(Entity entity) {
        if (!(entity instanceof LivingEntity le)) return 0.0;
        if (le.isDead()) return 0.0;
        return Math.max(0.0, le.getHealth());
    }

    private static double safeMaxHealth(Entity entity) {
        if (!(entity instanceof LivingEntity le)) return 0.0;
        return getMaxHealth(le);
    }

    private static String formatNumber(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "0";
        return NUMBER_FORMAT.get().format(value);
    }

    public String resolvePlaceholders(String input, Entity currentTarget, SkillVariableStore store) {
        if (input == null || input.isEmpty()) return "";
        String out = input
                .replace("#level#", Integer.toString(level))
                .replace("<skill.var.itr>", Integer.toString(iteration))
                .replace("#itr#", Integer.toString(iteration))
                .replace("#caster#", caster != null ? caster.getName() : "")
                .replace("#caster_name#", caster != null ? caster.getName() : "")
                .replace("<caster.name>", caster != null ? caster.getName() : "")
                .replace("#target#", currentTarget != null ? currentTarget.getName() : "")
                .replace("#target_name#", currentTarget != null ? currentTarget.getName() : "")
                .replace("<target.name>", currentTarget != null ? currentTarget.getName() : "")
                .replace("#trigger#", triggerEntity != null ? triggerEntity.getName() : "")
                .replace("<trigger.name>", triggerEntity != null ? triggerEntity.getName() : "");

        if (out.indexOf('#') >= 0) {
            if (out.contains("#damage#")) {
                out = out.replace("#damage#", formatNumber(getEffectiveEventDamage()));
            }
            if (out.contains("#health#")) {
                out = out.replace("#health#", formatNumber(safeHealth(resolveHealthEntity(currentTarget))));
            }
            if (out.contains("#max-health#")) {
                out = out.replace("#max-health#", formatNumber(safeMaxHealth(resolveHealthEntity(currentTarget))));
            }
            if (out.contains("#self-health#")) {
                out = out.replace("#self-health#", formatNumber(safeHealth(caster)));
            }
            if (out.contains("#self-max-health#")) {
                out = out.replace("#self-max-health#", formatNumber(safeMaxHealth(caster)));
            }
            if (out.contains("#target-health#")) {
                out = out.replace("#target-health#", formatNumber(safeHealth(resolveTargetEntity(currentTarget))));
            }
            if (out.contains("#target-max-health#")) {
                out = out.replace("#target-max-health#", formatNumber(safeMaxHealth(resolveTargetEntity(currentTarget))));
            }
        }

        Matcher m = VAR_PLACEHOLDER.matcher(out);
        if (m.find()) {
            StringBuilder sb = new StringBuilder();
            do {
                String scope = m.group(1).toLowerCase(Locale.ROOT);
                String varName = m.group(2).toLowerCase(Locale.ROOT);
                String fallback = m.group(3) != null ? m.group(3) : "";
                Object val = resolveScopedVar(scope, varName, currentTarget, store);
                m.appendReplacement(sb, Matcher.quoteReplacement(val != null ? val.toString() : fallback));
            } while (m.find());
            m.appendTail(sb);
            out = sb.toString();
        }

        if (caster != null && Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            out = PlaceholderAPI.setPlaceholders(caster, out);
        }
        return out;
    }

    private Object resolveScopedVar(String scope, String varName, Entity currentTarget, SkillVariableStore store) {
        if ("skill".equals(scope)) {
            return skillVariables.get(varName);
        }
        if (store == null) return null;
        return switch (scope) {
            case "global" -> store.get("global", null, varName);
            case "world" -> caster != null ? store.get("world", caster.getWorld().getUID(), varName) : null;
            case "target" -> currentTarget != null ? store.get("target", currentTarget.getUniqueId(), varName) : null;
            default -> caster != null ? store.get("caster", caster.getUniqueId(), varName) : null;
        };
    }

    private static double getMaxHealth(LivingEntity le) {
        if (le == null) return 0.0;
        AttributeInstance attr = le.getAttribute(Attribute.MAX_HEALTH);
        return attr != null ? attr.getValue() : 20.0;
    }
}
