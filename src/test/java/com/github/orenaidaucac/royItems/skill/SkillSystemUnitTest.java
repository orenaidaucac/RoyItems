package com.github.orenaidaucac.royItems.skill;

import com.github.orenaidaucac.royItems.skill.math.CompiledExpression;
import com.github.orenaidaucac.royItems.skill.model.*;
import com.github.orenaidaucac.royItems.skill.parser.SkillLineParser;
import com.github.orenaidaucac.royItems.skill.runtime.MechanicCatalog;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SkillSystemUnitTest {

    @Test
    void compiledExpressionEvaluatesOperatorsFunctionsAndSafeZeroDivision() {
        var expr = CompiledExpression.compile("clamp(10 + #level# * 2.5 + max(2, 5) - (10 / 0), 0, 100)");
        assertEquals(22.5, expr.evaluate(3), 1e-6);

        var cmp = CompiledExpression.compile("(#level# >= 5) * 50");
        assertEquals(0.0, cmp.evaluate(3), 1e-6);
        assertEquals(50.0, cmp.evaluate(5), 1e-6);

        var trig = CompiledExpression.compile("abs(-4) + sqrt(16) + floor(2.9) + ceil(2.1) + signum(-9)");
        assertEquals(4 + 4 + 2 + 3 - 1, trig.evaluate(1), 1e-6);

        assertThrows(IllegalArgumentException.class, () -> CompiledExpression.compile("10 + * 5"));
        assertThrows(IllegalArgumentException.class, () -> CompiledExpression.compile("unknownfunc(5)"));
    }

    @Test
    void skillLineParserParsesAliasesTargetersInlineConditionsAndCompositeConditions() {
        EffectLineSpec spec = SkillLineParser.parseEffectLine(
                1,
                "- dmg{a=\"10 + #level# * 3\";cd=2.5;delay=10;repeat=3;repeatI=4;splitPower=true} @PIR{r=12;sort=NEAREST;limit=4;fallback=@Self} ?crouching ?@health{health=<50}",
                SkillConfig.defaults()
        );
        assertEquals("dmg", spec.mechanic());
        assertEquals("damage", MechanicCatalog.canonicalize(spec.mechanic()));
        assertEquals(1, MechanicCatalog.getTier("damage"));
        assertEquals(10, spec.delayTicks());
        assertEquals(3, spec.repeat());
        assertEquals(4, spec.repeatIntervalTicks());
        assertTrue(spec.splitPower());
        assertEquals(19.0, spec.compiledNumericParams().get("amount").evaluate(3), 1e-6);

        assertEquals("pir", spec.targeter().type());
        assertEquals(TargeterSpec.SortMode.NEAREST, spec.targeter().sort());
        assertEquals(4, spec.targeter().limit());
        assertNotNull(spec.targeter().fallback());
        assertEquals("self", spec.targeter().fallback().type());
        assertEquals(2, spec.inlineConditions().size());

        ConditionSpec comp = SkillLineParser.parseConditionLine("(health{health=10to50} && crouching) || !burning power 1.5");
        assertInstanceOf(ConditionSpec.Composite.class, comp);
        assertEquals(ConditionAction.Type.POWER, comp.action().type());
        assertEquals(1.5, comp.action().powerMultiplier(), 1e-6);
    }

    @Test
    void numericRangeAndTriggerAndCatalogValidation() {
        NumericRange r = NumericRange.parse("-5to10");
        assertTrue(r.matches(-5));
        assertTrue(r.matches(0));
        assertFalse(r.matches(11));

        assertEquals(SkillTriggerType.ON_ATTACK, SkillTriggerType.fromName("~onHit"));
        assertTrue(SkillTriggerType.fromName("onJump").isPaperRequired());
        assertTrue(SkillTriggerType.fromName("onPressQ").isProtocolLibRequired());
        assertNull(SkillTriggerType.fromName("onFurnitureSit"));

        assertEquals(1, MechanicCatalog.getTier("damage"));
        assertEquals(2, MechanicCatalog.getTier("projectile"));
        assertEquals(3, MechanicCatalog.getTier("prison"));
        assertEquals(0, MechanicCatalog.getTier("summon"));
        assertEquals(0, MechanicCatalog.getTier("disguise"));
    }
}
