package com.github.orenaidaucac.royItems.skill.model;

import com.github.orenaidaucac.royItems.skill.math.CompiledExpression;

import java.util.List;
import java.util.Map;

/**
 * Compiled single effect line: {@code <mechanic>{params} @<targeter>{params} ?inlineConds}.
 */
public record EffectLineSpec(
        int lineNumber,
        String rawLine,
        String mechanic,
        Map<String, String> params,
        Map<String, CompiledExpression> compiledNumericParams,
        TargeterSpec targeter,
        List<ConditionSpec> inlineConditions,
        CompiledExpression cooldownExpr,
        int delayTicks,
        int repeat,
        int repeatIntervalTicks,
        int targetIntervalTicks,
        CompiledExpression powerExpr,
        boolean splitPower
) {}
