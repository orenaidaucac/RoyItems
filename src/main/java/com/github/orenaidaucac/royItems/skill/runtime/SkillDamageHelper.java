package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.stat.DefenseManager;
import com.github.orenaidaucac.royItems.stat.PlayerStatCache;
import com.github.orenaidaucac.royItems.stat.StatType;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Deals skill damage cleanly through RoyItems' {@link DefenseManager} without double-mitigating
 * or triggering infinite {@code onAttack}/{@code onDamaged} recursion.
 */
public final class SkillDamageHelper {

    public record ActiveSkillHit(int recursionDepth, boolean ignoreDefense) {}

    private static final Map<UUID, ActiveSkillHit> ACTIVE_SKILL_HITS = new ConcurrentHashMap<>();

    private SkillDamageHelper() {}

    public static ActiveSkillHit consumeActiveSkillHit(UUID targetId) {
        return targetId != null ? ACTIVE_SKILL_HITS.remove(targetId) : null;
    }

    public static ActiveSkillHit peekActiveSkillHit(UUID targetId) {
        return targetId != null ? ACTIVE_SKILL_HITS.get(targetId) : null;
    }

    public static void dealSkillDamage(
            RoyItems plugin,
            Player caster,
            LivingEntity target,
            double rawDamage,
            boolean ignoreArmor,
            boolean preventImmunity,
            int nextRecursionDepth
    ) {
        if (plugin == null || caster == null || target == null || !target.isValid() || target.isDead()) return;
        if (rawDamage <= 0.0) return;

        // PvP protection check
        if (target instanceof Player targetPlayer) {
            if (!targetPlayer.equals(caster)) {
                if (target.getWorld() != null && !target.getWorld().getPVP()) return;
                if (plugin.getIntegrationManager() != null && plugin.getIntegrationManager().getWorldGuardHook() != null) {
                    if (!plugin.getIntegrationManager().getWorldGuardHook().canUseItem(caster, targetPlayer.getLocation())) return;
                }
            }
        }

        double finalDamage = rawDamage;
        if (!ignoreArmor && target instanceof Player victim && plugin.getDefenseManager() != null) {
            boolean isPvP = !caster.equals(victim);
            boolean isPvE = !isPvP;
            double effDef = plugin.getDefenseManager().calculateEffectiveDefense(victim, isPvP, isPvE);
            finalDamage = plugin.getDefenseManager().applyDefense(finalDamage, effDef);
            finalDamage = plugin.getDefenseManager().applyDamageReduction(victim, finalDamage);
        }

        if (preventImmunity) {
            target.setNoDamageTicks(0);
        }

        ACTIVE_SKILL_HITS.put(target.getUniqueId(), new ActiveSkillHit(nextRecursionDepth, true));
        try {
            target.damage(Math.max(0.0, finalDamage), caster);
        } finally {
            ACTIVE_SKILL_HITS.remove(target.getUniqueId());
        }
    }

    public static double computeBaseAttackDamage(RoyItems plugin, Player caster, double eventDamage) {
        if (eventDamage > 0.0) {
            return eventDamage;
        }
        if (caster == null) return 1.0;
        double base = 1.0;
        AttributeInstance attr = caster.getAttribute(Attribute.ATTACK_DAMAGE);
        if (attr != null) {
            base = attr.getValue();
        }
        if (plugin != null && plugin.getStatManager() != null) {
            PlayerStatCache cache = plugin.getStatManager().getCache(caster);
            if (cache != null) {
                return Math.max(1.0, cache.calculateTotal(StatType.ATTACK_DAMAGE, base));
            }
        }
        return Math.max(1.0, base);
    }

    public static void clear() {
        ACTIVE_SKILL_HITS.clear();
    }
}
