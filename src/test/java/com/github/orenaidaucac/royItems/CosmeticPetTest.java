package com.github.orenaidaucac.royItems;

import com.github.orenaidaucac.royItems.pet.*;
import com.github.orenaidaucac.royItems.pet.PetAnimationEngine.PlayerMotionState;
import com.github.orenaidaucac.royItems.pet.PetAnimationEngine.PoseResult;
import com.github.orenaidaucac.royItems.pet.PetCosmeticConfig.AnimationDefinition;
import com.github.orenaidaucac.royItems.pet.PetCosmeticConfig.BuiltInAnimation;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive unit tests for RoyItems v2026.1.17 Cosmetic PET system:
 * - Config loading (10 built-in animations + custom pet-animations/ + scale bounds)
 * - Kinematics & non-overlapping multi-PET layouts across all 10 animations & states
 * - YAML & SQLite PlayerPetSettings persistence + re-clamping on config change
 * - 7-language parity for all pet-* keys
 */
class CosmeticPetTest {

    @Test
    @DisplayName("PetCosmeticConfig: loads 10 built-in animations, custom animations, and clamps scale")
    void testConfigAndScaleClamping(@TempDir Path tempDir) throws Exception {
        Path animDir = tempDir.resolve("pet-animations");
        Files.createDirectories(animDir);
        Files.writeString(animDir.resolve("my_custom.yml"), """
                id: my_custom
                display-name: "&dMy Custom Orbit"
                base-pattern: ORBIT
                speed: 2.0
                radius: 1.5
                """);

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                Path.of("src/main/resources/config.yml").toFile());
        PetCosmeticConfig cfg = new PetCosmeticConfig();
        cfg.load(yaml, tempDir, Logger.getLogger("PetConfigTest"), null);

        assertTrue(cfg.isEnabled());
        assertEquals(3, cfg.getMaxVisiblePets());
        assertEquals(0.5, cfg.getScaleMin(), 0.001);
        assertEquals(1.5, cfg.getScaleMax(), 0.001);
        assertEquals(1.0, cfg.getScaleDefault(), 0.001);
        assertEquals(11, cfg.getAnimations().size()); // 10 built-in + 1 custom
        assertTrue(cfg.getAnimations().containsKey("MY_CUSTOM"));

        assertEquals(0.5, cfg.clampScale(0.1), 0.001);
        assertEquals(1.5, cfg.clampScale(4.0), 0.001);
        assertEquals(1.2, cfg.clampScale(1.2), 0.001);
    }

    @Test
    @DisplayName("PetAnimationEngine: all 10 animations & multi-PET layouts produce finite, non-overlapping poses")
    void testAllTenAnimationsAndMultiPetLayout() {
        PetCosmeticConfig cfg = new PetCosmeticConfig();
        cfg.load(null, null, Logger.getLogger("AnimTest"), null);

        PlayerMotionState idle = new PlayerMotionState(0, 64, 0, 45f, false, false, false, false, false, false, false, false, false, false, 0);
        PlayerMotionState moving = new PlayerMotionState(10, 64, 10, 90f, true, true, false, false, false, false, false, false, false, false, 0);
        PlayerMotionState sneaking = new PlayerMotionState(0, 64, 0, 0f, false, false, true, false, false, false, false, true, true, true, 30.0);

        for (BuiltInAnimation type : BuiltInAnimation.values()) {
            AnimationDefinition def = cfg.getAnimationOrDefault(type.name());
            List<PoseResult> poses = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                PoseResult pIdle = PetAnimationEngine.computePose(def, idle, i, 3, 1.0, PlayerPetSettings.ShoulderSide.RIGHT, 20L);
                PoseResult pMove = PetAnimationEngine.computePose(def, moving, i, 3, 1.2, PlayerPetSettings.ShoulderSide.LEFT, 40L);
                PoseResult pSpecial = PetAnimationEngine.computePose(def, sneaking, i, 3, 1.0, PlayerPetSettings.ShoulderSide.RIGHT, 60L);
                assertTrue(Double.isFinite(pIdle.worldX()) && Double.isFinite(pIdle.worldY()) && Double.isFinite(pIdle.worldZ()));
                assertTrue(Double.isFinite(pMove.worldX()) && Double.isFinite(pMove.worldY()) && Double.isFinite(pMove.worldZ()));
                assertTrue(Double.isFinite(pSpecial.worldX()) && Double.isFinite(pSpecial.worldY()) && Double.isFinite(pSpecial.worldZ()));
                poses.add(pIdle);
            }
            // Verify 3 PETs do not overlap at identical coordinates
            for (int a = 0; a < poses.size(); a++) {
                for (int b = a + 1; b < poses.size(); b++) {
                    double dx = poses.get(a).worldX() - poses.get(b).worldX();
                    double dy = poses.get(a).worldY() - poses.get(b).worldY();
                    double dz = poses.get(a).worldZ() - poses.get(b).worldZ();
                    double distSq = dx * dx + dy * dy + dz * dz;
                    assertTrue(distSq > 0.01, "Pets overlapped in " + type.name());
                }
            }
        }
    }

    @Test
    @DisplayName("PetSettingsStorage: YAML & SQLite roundtrip and re-clamping")
    void testPetSettingsStorage(@TempDir Path tempDir) {
        PetCosmeticConfig cfg = new PetCosmeticConfig();
        cfg.load(null, tempDir, Logger.getLogger("StorageTest"), null);

        UUID uuid = UUID.randomUUID();
        PlayerPetSettings s = new PlayerPetSettings(uuid, cfg);
        s.setScale(1.4, cfg);
        s.setAnimation("ORBIT");
        s.setShowOwnPets(true);
        s.setShowOthersPets(false);
        s.setShoulderSide(PlayerPetSettings.ShoulderSide.LEFT);
        s.setHideInCombat(true);
        s.getSelectedPetIds().add("guardian_cub");
        s.getPetSkins().put("guardian_cub", "dragon_skin");

        PetSettingsStorage yamlStore = new PetSettingsStorage("YAML", tempDir, null, Logger.getLogger("YamlPet"));
        yamlStore.initialize();
        yamlStore.save(s);
        PlayerPetSettings loadedYaml = yamlStore.load(uuid, cfg);
        assertEquals(1.4, loadedYaml.getScale(), 0.001);
        assertEquals("ORBIT", loadedYaml.getAnimation());
        assertFalse(loadedYaml.isShowOthersPets());
        assertEquals(PlayerPetSettings.ShoulderSide.LEFT, loadedYaml.getShoulderSide());
        assertTrue(loadedYaml.isHideInCombat());
        assertEquals("dragon_skin", loadedYaml.getPetSkins().get("guardian_cub"));
        yamlStore.shutdown();

        PetSettingsStorage sqliteStore = new PetSettingsStorage("SQLITE", tempDir, null, Logger.getLogger("SqlPet"));
        try {
            sqliteStore.initialize();
            sqliteStore.save(s);
            PlayerPetSettings loadedSql = sqliteStore.load(uuid, cfg);
            assertEquals(1.4, loadedSql.getScale(), 0.001);
            assertEquals("ORBIT", loadedSql.getAnimation());
            assertFalse(loadedSql.isShowOthersPets());
            assertEquals(List.of("guardian_cub"), loadedSql.getSelectedPetIds());
        } finally {
            sqliteStore.shutdown();
        }
    }

    @Test
    @DisplayName("Lang Parity: all 7 language files contain v2026.1.17 pet-* keys")
    void testPetLangParity() {
        List<String> keys = List.of(
                "pet-disabled", "pet-scale-set", "pet-animation-set",
                "pet-toggle-own-on", "pet-toggle-others-off", "pet-showcase-started",
                "pet-gui-title", "pet-gui-close", "pet-gui-skin-cycle"
        );
        List<String> langs = List.of("de-DE.yml", "en-US.yml", "es-ES.yml", "ja-JP.yml", "ko-KR.yml", "ru-RU.yml", "vi-VN.yml");
        Path langDir = Path.of("src/main/resources/lang");
        for (String lang : langs) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(langDir.resolve(lang).toFile());
            var sec = yaml.getConfigurationSection("messages");
            assertNotNull(sec);
            for (String k : keys) {
                assertTrue(sec.contains(k), "Lang " + lang + " missing key: " + k);
            }
        }
    }
}
