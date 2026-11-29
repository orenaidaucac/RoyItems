package com.github.orenaidaucac.royItems.skill.model;

import java.util.List;
import java.util.Map;

/**
 * Compiled condition tree (supports single condition, negation, AND/OR groups, and inline scope).
 */
public sealed interface ConditionSpec permits ConditionSpec.Atom, ConditionSpec.Composite {

    enum Scope { CASTER, TARGET, TRIGGER }
    enum Logic { AND, OR }

    ConditionAction action();

    record Atom(
            String name,
            Map<String, String> params,
            boolean negated,
            Scope scope,
            ConditionAction action
    ) implements ConditionSpec {}

    record Composite(
            Logic logic,
            List<ConditionSpec> children,
            boolean negated,
            ConditionAction action
    ) implements ConditionSpec {}
}
