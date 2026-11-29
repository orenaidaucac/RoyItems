package com.github.orenaidaucac.royItems.skill;

import com.github.orenaidaucac.royItems.core.config.RecursiveYamlScanner;
import com.github.orenaidaucac.royItems.skill.math.CompiledExpression;
import com.github.orenaidaucac.royItems.skill.model.SkillConfig;
import com.github.orenaidaucac.royItems.skill.model.SkillTriggerType;
import com.github.orenaidaucac.royItems.skill.parser.SkillLineParser;
import com.github.orenaidaucac.royItems.skill.runtime.MechanicCatalog;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class ExampleSkillParityTest {

    private byte[] loadCanonicalBytes() throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("custom-skills/_example-skill.yml")) {
            assertNotNull(in, "custom-skills/_example-skill.yml resource must exist");
            return in.readAllBytes();
        }
    }

    @Test
    void exampleDocIsCommentOnlyValidYamlWithoutBom() throws Exception {
        byte[] bytes = loadCanonicalBytes();
        assertFalse(bytes.length >= 3 && bytes[0] == (byte) 0xEF && bytes[1] == (byte) 0xBB && bytes[2] == (byte) 0xBF,
                "_example-skill.yml must be UTF-8 without BOM");

        String content = new String(bytes, StandardCharsets.UTF_8);
        for (String line : content.split("\\R")) {
            String trimmed = line.trim();
            assertTrue(trimmed.isEmpty() || trimmed.startsWith("#"),
                    "Every non-empty line in _example-skill.yml must be a comment: " + line);
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new StringReader(content));
        assertTrue(yaml.getKeys(false).isEmpty(), "_example-skill.yml must register zero skill keys");
    }

    @Test
    void parityCheckAllImplementedMechanicsTriggersConditionsTargetersPlaceholders() throws Exception {
        String lower = new String(loadCanonicalBytes(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);

        // 1. All Mechanics (Tier 1, 2, 3)
        List<String> allMechanics = new ArrayList<>();
        allMechanics.addAll(MechanicCatalog.TIER_1);
        allMechanics.addAll(MechanicCatalog.TIER_2);
        allMechanics.addAll(MechanicCatalog.TIER_3_COMMAND);
        allMechanics.addAll(MechanicCatalog.TIER_3_WORLD);
        for (String m : allMechanics) {
            assertTrue(lower.contains(m), "Missing mechanic in _example-skill.yml: " + m);
        }

        // 2. All Triggers
        String lowerNoUnderscore = lower.replace("_", "");
        for (SkillTriggerType t : SkillTriggerType.values()) {
            String name = t.name().toLowerCase(Locale.ROOT).replace("_", "");
            assertTrue(lowerNoUnderscore.contains(name),
                    "Missing trigger in _example-skill.yml: " + t.name());
        }

        // 3. All Conditions from ConditionEvaluator.java
        Path condSrc = Path.of("src/main/java/com/github/orenaidaucac/royItems/skill/runtime/ConditionEvaluator.java");
        if (Files.exists(condSrc)) {
            String src = Files.readString(condSrc, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("case\\s+([^->:]+)\\s*(?:->|:)").matcher(src);
            while (m.find()) {
                Matcher q = Pattern.compile("\"([a-z0-9_]+)\"").matcher(m.group(1));
                while (q.find()) {
                    String cName = q.group(1);
                    if (Set.of("true", "false", "power", "cast", "cast_instead", "or_else_cast").contains(cName)) continue;
                    if (Set.of("caster", "target", "trigger", "world", "global", "skill").contains(cName)) continue;
                    assertTrue(lower.contains(cName), "Missing condition in _example-skill.yml: " + cName);
                }
            }
        }

        // 4. All Targeters from TargetResolver.java
        Path targSrc = Path.of("src/main/java/com/github/orenaidaucac/royItems/skill/runtime/TargetResolver.java");
        if (Files.exists(targSrc)) {
            String src = Files.readString(targSrc, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("case\\s+([^->:]+)\\s*->").matcher(src);
            while (m.find()) {
                Matcher q = Pattern.compile("\"([a-z0-9_]+)\"").matcher(m.group(1));
                while (q.find()) {
                    String tName = q.group(1);
                    assertTrue(lower.contains("@" + tName) || lower.contains(tName),
                            "Missing targeter/filter in _example-skill.yml: " + tName);
                }
            }
        }

        // 5. Placeholders, Math functions & Config keys
        for (String token : List.of(
                "#level#", "#skill-", "skill-format", "#calc:", "#chance#", "#cooldown#",
                "custom-skills.limits.max-targets-per-targeter",
                "custom-skills.limits.max-repeat",
                "custom-skills.limits.max-active-tasks-per-player",
                "custom-skills.particles.max-per-effect",
                "custom-skills.particles.quality",
                "custom-skills.dangerous-mechanics.command",
                "custom-skills.dangerous-mechanics.world-modification"
        )) {
            assertTrue(lower.contains(token), "Missing placeholder/config key in _example-skill.yml: " + token);
        }
    }

    @Test
    void commentedExamplesUncommentAndParseCleanly() throws Exception {
        String content = new String(loadCanonicalBytes(), StandardCharsets.UTF_8);
        int sec12 = content.indexOf("# 12. COMPLETE COMMENTED EXAMPLES");
        assertTrue(sec12 > 0);
        String tail = content.substring(sec12);

        StringBuilder yamlBuf = new StringBuilder();
        boolean inSkillsSection = false;
        for (String line : tail.split("\\R")) {
            if (line.startsWith("# --- Attaching to an item")) break;
            if (line.startsWith("# ember_strike:")) inSkillsSection = true;
            if (!inSkillsSection) continue;
            if (line.startsWith("# ---")) continue;
            if (line.startsWith("# ")) {
                yamlBuf.append(line.substring(2)).append('\n');
            } else if (line.equals("#")) {
                yamlBuf.append('\n');
            }
        }

        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(new StringReader(yamlBuf.toString()));
        assertEquals(Set.of("ember_strike", "frost_nova", "thunder_cleave"), cfg.getKeys(false));

        SkillConfig skillCfg = SkillConfig.defaults();
        for (String id : cfg.getKeys(false)) {
            ConfigurationSection sec = cfg.getConfigurationSection(id);
            assertNotNull(sec);
            CompiledExpression.compile(String.valueOf(sec.get("chances")));
            CompiledExpression.compile(String.valueOf(sec.get("cooldown")));
            assertFalse(sec.getStringList("triggers").isEmpty());
            for (String trig : sec.getStringList("triggers")) {
                assertNotNull(SkillTriggerType.fromName(trig), "Invalid trigger in example: " + trig);
            }
            for (String cond : sec.getStringList("conditions")) {
                SkillLineParser.parseConditionLine(cond);
            }
            for (String tcond : sec.getStringList("target-conditions")) {
                SkillLineParser.parseConditionLine(tcond);
            }
            for (int i = 0; i < sec.getStringList("effects").size(); i++) {
                var eff = SkillLineParser.parseEffectLine(i + 1, sec.getStringList("effects").get(i), skillCfg);
                assertTrue(MechanicCatalog.isSupported(eff.mechanic()), "Unsupported example mechanic: " + eff.mechanic());
            }
        }
    }

    @Test
    void selfHealingSkipsUnchangedRestoresTamperedAndIgnoresMovedCopies(@TempDir Path tempDir) throws Exception {
        byte[] canonical = loadCanonicalBytes();
        Path docPath = tempDir.resolve(SkillManager.EXAMPLE_DOC_FILENAME);

        // 1. Creates when missing
        assertTrue(SkillManager.ensureExampleSkillDoc(tempDir, canonical, null, null, false));
        assertTrue(Files.exists(docPath));
        assertArrayEquals(canonical, Files.readAllBytes(docPath));
        FileTime initialMtime = Files.getLastModifiedTime(docPath);

        // 2. Skips disk write when hash matches
        Thread.sleep(20);
        assertTrue(SkillManager.ensureExampleSkillDoc(tempDir, canonical, null, null, false));
        assertEquals(initialMtime, Files.getLastModifiedTime(docPath), "Unchanged file must not be rewritten");

        // 3. Restores canonical content when tampered
        Files.writeString(docPath, "tampered_skill:\n  effects: []\n", StandardCharsets.UTF_8);
        assertTrue(SkillManager.ensureExampleSkillDoc(tempDir, canonical, null, null, false));
        assertArrayEquals(canonical, Files.readAllBytes(docPath));

        // 4. Recreates at root even if moved to a subfolder, and scanner ignore filter catches both
        Path sub = Files.createDirectories(tempDir.resolve("moved"));
        Path movedPath = sub.resolve(SkillManager.EXAMPLE_DOC_FILENAME);
        Files.move(docPath, movedPath);
        assertTrue(SkillManager.ensureExampleSkillDoc(tempDir, canonical, null, null, false));
        assertTrue(Files.exists(docPath));

        var scan = RecursiveYamlScanner.scan(tempDir, 10, null);
        for (var scanned : scan.files()) {
            assertTrue(SkillManager.isExampleDocFile(scanned), "Only _example-skill.yml files exist and all must be ignored");
        }
    }
}
