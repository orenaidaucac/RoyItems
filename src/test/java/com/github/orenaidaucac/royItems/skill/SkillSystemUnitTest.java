package com.github.orenaidaucac.royItems.skill;

import com.github.orenaidaucac.royItems.integration.MythicMobsHook;
import com.github.orenaidaucac.royItems.skill.math.CompiledExpression;
import com.github.orenaidaucac.royItems.skill.model.*;
import com.github.orenaidaucac.royItems.skill.parser.SkillLineParser;
import com.github.orenaidaucac.royItems.skill.runtime.MechanicCatalog;
import com.github.orenaidaucac.royItems.skill.runtime.SkillExecutionContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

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

    @Test
    void runtimePlaceholdersDamageHealthMaxHealthAndModifySyncWorkSafely() {
        SkillExecutionContext ctx = new SkillExecutionContext(
                null, 2, null, null, null, 24.5, null, 1.0, 0, Set.of()
        );
        var lookup = ctx.mathLookup(null, null);
        assertEquals(24.5, CompiledExpression.compile("#damage#").evaluate(lookup), 1e-6);
        assertEquals(0.0, CompiledExpression.compile("#health#").evaluate(lookup), 1e-6);
        assertEquals(0.0, CompiledExpression.compile("#max-health#").evaluate(lookup), 1e-6);
        assertEquals(0.0, CompiledExpression.compile("#self-health#").evaluate(lookup), 1e-6);
        assertEquals(0.0, CompiledExpression.compile("#target-max-health#").evaluate(lookup), 1e-6);

        // String resolution uses consistent formatting without leaking raw placeholders
        assertEquals("Hit for 24.5 (HP: 0/0)", ctx.resolvePlaceholders("Hit for #damage# (HP: #health#/#max-health#)", null, null));

        // After modifydamage updates eventDamage, subsequent placeholders & chances see new value
        ctx.setEventDamage(40.0);
        assertEquals(40.0, CompiledExpression.compile("#damage#").evaluate(ctx.mathLookup(null, null)), 1e-6);
        SkillDefinition chanceSkill = new SkillDefinition(
                "test_chance", null, "test.yml", "Test", List.of(),
                CompiledExpression.compile("min(100, #damage# * 2)"),
                CompiledExpression.constant(0.0),
                List.of(), List.of(), List.of(), List.of(), List.of(), true
        );
        assertEquals(80.0, chanceSkill.evaluateChance(ctx), 1e-6);
    }

    @Test
    void mythicMobsMechanicAliasesAndSafeSoftDependWorkWithoutPlugin() {
        assertEquals("mythicmobskills", MechanicCatalog.canonicalize("mythicmobskills"));
        assertEquals("mythicmobskills", MechanicCatalog.canonicalize("mmskills"));
        assertTrue(MechanicCatalog.isSupported("mythicmobskills"));

        EffectLineSpec spec = SkillLineParser.parseEffectLine(
                1,
                "- mmskills{s=RoyFireBolt;power=\"1 + #level# * 0.5\"} @Target",
                SkillConfig.defaults()
        );
        assertEquals("mmskills", spec.mechanic());
        assertEquals("RoyFireBolt", spec.params().get("skill"));

        MythicMobsHook hook = new MythicMobsHook();
        assertFalse(hook.setup());
        assertFalse(hook.isAvailable());
        assertFalse(hook.hasSkill("RoyFireBolt"));
        assertFalse(hook.castMythicSkill(null, "RoyFireBolt", null, null, List.of(), List.of(), 1.0f, 1, 1));
        assertEquals(0, MythicMobsHook.getActiveCastDepth(UUID.randomUUID()));
    }
}
