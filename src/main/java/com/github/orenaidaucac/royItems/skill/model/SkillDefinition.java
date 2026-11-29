package com.github.orenaidaucac.royItems.skill.model;

import com.github.orenaidaucac.royItems.skill.math.CompiledExpression;
import com.github.orenaidaucac.royItems.skill.runtime.SkillExecutionContext;

import java.nio.file.Path;
import java.util.List;

/**
 * Compiled Custom Skill loaded from {@code custom-skills/**&#47;*.yml}.
 */
public record SkillDefinition(
        String id,
        Path sourceFile,
        String relativePath,
        String displayName,
        List<String> description,
        CompiledExpression chancesExpr,
        CompiledExpression cooldownExpr,
        List<ConditionSpec> conditions,
        List<ConditionSpec> targetConditions,
        List<ConditionSpec> triggerConditions,
        List<TriggerBinding> triggers,
        List<EffectLineSpec> effects,
        boolean valid
) {
    public record TriggerBinding(SkillTriggerType type, int timerIntervalTicks) {}

    public double evaluateChance(double level) {
        if (chancesExpr == null) return 100.0;
        double v = chancesExpr.evaluate(level);
        return Math.max(0.0, Math.min(100.0, v));
    }

    public double evaluateChance(SkillExecutionContext ctx) {
        if (chancesExpr == null) return 100.0;
        if (ctx == null) return evaluateChance(1.0);
        double v = chancesExpr.evaluate(ctx.mathLookup(ctx.getPrimaryTarget(), null));
        return Math.max(0.0, Math.min(100.0, v));
    }

    public double evaluateCooldownSeconds(double level) {
        if (cooldownExpr == null) return 0.0;
        return Math.max(0.0, cooldownExpr.evaluate(level));
    }
}
