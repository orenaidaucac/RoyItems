package com.github.orenaidaucac.royItems;

import com.github.orenaidaucac.royItems.socket.GemRemovalConfig;
import com.github.orenaidaucac.royItems.stat.StatType;
import com.github.orenaidaucac.royItems.statsinv.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for RoyItems v2026.1.16:
 * - StatsInventoryConfigManager recursive loading & validation
 * - YAML & SQLite storage roundtrips (unlocked slots, username updates)
 * - GemRemovalConfig parsing & whitelist rules
 * - 7-language parity for new statsinv-* and gem-removal-* keys
 */
class StatsInventoryAndGemRemovalTest {

    @Test
    @DisplayName("StatsInventoryConfigManager: recursive scan, slot validation, alias deduplication, caps, resonance")
    void testConfigManagerValidation(@TempDir Path tempDir) throws Exception {
        Path bagDir = tempDir.resolve("stats-inventories").resolve("sub");
        Files.createDirectories(bagDir);

        String bagA = """
                id: accessories
                title: "&8Accessories (#used#/#max#)"
                rows: 3
                aliases: [acc, bag]
                item-slots:
                  "10-12":
                    allowed-types: [TALISMAN, PET]
                  "99":
                    allowed-types: [TALISMAN]
                  "10":
                    allowed-types: [PET]
                  "14":
                    allowed-types: [PET]
                    unlock:
                      type: EXCELLENTECONOMY_COINS
                      cost: 500
                stat-caps:
                  CRIT_RATE: 25.0
                resonance-bonuses:
                  test_set:
                    display-name: "&6Test Pact"
                    required-ids: [t1, p1]
                    required-count: 2
                    stats:
                      DEFENSE: 10
                """;
        Files.writeString(bagDir.resolve("accessories.yml"), bagA);

        String bagB = """
                id: pets_only
                rows: 2
                aliases: [acc, pets]
                item-slots:
                  "0":
                    allowed-types: [PET]
                """;
        Files.writeString(bagDir.resolve("pets.yml"), bagB);

        StatsInventoryConfigManager mgr = new StatsInventoryConfigManager(
                tempDir, Logger.getLogger("Test"), null, null);
        mgr.loadAll();

        assertEquals(2, mgr.getAllDefinitions().size());
        StatsInventoryDefinition acc = mgr.getDefinition("accessories");
        assertNotNull(acc);
        assertEquals(4, acc.getItemSlots().size()); // 10,11,12,14 (99 skipped as OOB, 10 duplicate skipped)
        assertEquals(StatsInventoryDefinition.UnlockType.EXCELLENTECONOMY,
                acc.getItemSlots().get(14).getUnlock().getType());
        assertEquals("coins", acc.getItemSlots().get(14).getUnlock().getCurrencyId());
        assertEquals(25.0, acc.getStatCaps().get(StatType.CRIT_RATE));
        assertEquals(1, acc.getResonanceBonuses().size());

        // Alias 'acc' remains claimed by 'accessories', while 'pets' maps to 'pets_only'
        assertEquals("accessories", mgr.getByAlias("acc").getId());
        assertEquals("pets_only", mgr.getByAlias("pets").getId());
        assertTrue(mgr.getValidationWarnings().size() >= 3);
    }

    @Test
    @DisplayName("StatsInventoryStorage: YAML & SQLite roundtrip unlocked slots & username lookup")
    void testYamlAndSqliteStorageRoundtrip(@TempDir Path tempDir) throws Exception {
        UUID uuid = UUID.randomUUID();
        StatsInventoryData data = new StatsInventoryData(uuid, "OldName", "accessories");
        data.unlockSlot(16);
        data.unlockSlot(21);
        data.markDirty();

        YamlStatsInventoryStorage yamlStorage = new YamlStatsInventoryStorage(
                tempDir.resolve("yaml-data"), null, null, null, Logger.getLogger("YamlTest"));
        yamlStorage.initialize();
        assertTrue(yamlStorage.saveInventory(data));

        var loadedYaml = yamlStorage.loadPlayer(uuid, "NewName");
        assertTrue(loadedYaml.containsKey("accessories"));
        assertTrue(loadedYaml.get("accessories").isSlotUnlocked(16));
        assertTrue(loadedYaml.get("accessories").isSlotUnlocked(21));
        assertEquals(uuid, yamlStorage.findUuidByName("NewName"));
        yamlStorage.shutdown();

        // SQLite storage test
        Path dbFile = tempDir.resolve("test.db");
        SqlStatsInventoryStorage sqlite = new SqlStatsInventoryStorage(
                false, dbFile, null, null, null, null, Logger.getLogger("SqliteTest"));
        try {
            sqlite.initialize();
            data.markDirty();
            assertTrue(sqlite.saveInventory(data));
            var loadedSql = sqlite.loadPlayer(uuid, "RenamedUser");
            assertTrue(loadedSql.containsKey("accessories"));
            assertTrue(loadedSql.get("accessories").isSlotUnlocked(16));
            assertEquals(uuid, sqlite.findUuidByName("RenamedUser"));
            assertEquals(1, sqlite.loadAllRecords().size());
        } finally {
            sqlite.shutdown();
        }
    }

    @Test
    @DisplayName("GemRemovalConfig: parsing, item whitelist, and gem whitelist")
    void testGemRemovalConfig() {
        YamlConfiguration yaml = new YamlConfiguration();
        var sec = yaml.createSection("remove-gems");
        sec.set("enabled", true);
        sec.set("chance", 75.5);
        sec.set("return-gem", true);
        sec.set("protect-default-gems", true);
        sec.set("item-whitelist", List.of("ROYITEM:SWORD:dragon_blade", "DIAMOND_SWORD"));
        sec.set("gem-whitelist", List.of("ruby_gem"));

        GemRemovalConfig cfg = GemRemovalConfig.fromConfig(sec);
        assertNotNull(cfg);
        assertTrue(cfg.isEnabled());
        assertEquals(75.5, cfg.getChance(), 0.001);
        assertTrue(cfg.isReturnGem());
        assertEquals(Boolean.TRUE, cfg.getProtectDefaultGems());
        assertTrue(cfg.isItemAllowed("NETHERITE_SWORD", "SWORD", "dragon_blade"));
        assertTrue(cfg.isItemAllowed("DIAMOND_SWORD", null, null));
        assertFalse(cfg.isItemAllowed("IRON_SWORD", "SWORD", "wooden_stick"));
        assertTrue(cfg.isGemAllowed("ruby_gem", "A"));
        assertFalse(cfg.isGemAllowed("sapphire_gem", "B"));
    }

    @Test
    @DisplayName("GemRemovalGuiConfig & CONSUMABLE sample: load gui/remove-gems-gui.yml and item/CONSUMABLE.yml")
    void testGemRemovalGuiAndSampleResources() {
        Path guiFile = Path.of("src/main/resources/gui/remove-gems-gui.yml");
        assertTrue(Files.exists(guiFile), "Missing gui/remove-gems-gui.yml");
        YamlConfiguration guiYaml = YamlConfiguration.loadConfiguration(guiFile.toFile());
        com.github.orenaidaucac.royItems.socket.GemRemovalGuiConfig guiCfg =
                new com.github.orenaidaucac.royItems.socket.GemRemovalGuiConfig();
        guiCfg.load(guiYaml);
        assertEquals(5, guiCfg.getRows());
        assertEquals(4, guiCfg.getTargetSlot());
        assertEquals(14, guiCfg.getGemSlots().size());
        assertFalse(guiCfg.getDecorations().isEmpty());
        assertNotNull(guiCfg.getCloseButton());
        assertNotNull(guiCfg.getSuccessSound());

        Path consumableFile = Path.of("src/main/resources/item/CONSUMABLE.yml");
        assertTrue(Files.exists(consumableFile), "Missing item/CONSUMABLE.yml");
        YamlConfiguration consYaml = YamlConfiguration.loadConfiguration(consumableFile.toFile());
        assertTrue(consYaml.isConfigurationSection("gem_extraction_chisel.remove-gems"));
        GemRemovalConfig sampleCfg = GemRemovalConfig.fromConfig(
                consYaml.getConfigurationSection("gem_extraction_chisel.remove-gems"));
        assertNotNull(sampleCfg);
        assertTrue(sampleCfg.isEnabled());
        assertEquals(100.0, sampleCfg.getChance(), 0.001);
        assertTrue(sampleCfg.isReturnGem());
    }

    @Test
    @DisplayName("Gem Socketing Lore: #sockets# rendering and base-stat-filtered #base# (+#gem#) display")
    void testGemSocketLoreAndMatchingBaseStats() {
        var registry = new com.github.orenaidaucac.royItems.item.ItemRegistry();

        var sword = new com.github.orenaidaucac.royItems.item.ItemDefinition(
                com.github.orenaidaucac.royItems.item.ItemType.SWORD, "test_sword");
        sword.setName("&6Test Sword");
        sword.getStats().put(StatType.ATTACK_DAMAGE, new com.github.orenaidaucac.royItems.stat.StatModifier(10.0, 0.0));
        sword.setGemSockets(List.of("1", "A"));
        sword.setLoreFormat("default");
        registry.register(sword);

        var gem = new com.github.orenaidaucac.royItems.item.ItemDefinition(
                com.github.orenaidaucac.royItems.item.ItemType.GEM_STONE, "power_ruby");
        gem.setName("&c&lPower Ruby");
        gem.setGemId("A");
        gem.getGemStats().put(StatType.ATTACK_DAMAGE, new com.github.orenaidaucac.royItems.stat.StatModifier(5.0, 0.0));
        gem.getGemStats().put(StatType.MAX_HEALTH, new com.github.orenaidaucac.royItems.stat.StatModifier(20.0, 0.0));
        registry.register(gem);

        var engine = new com.github.orenaidaucac.royItems.lore.DynamicLoreEngine(null);
        engine.setItemRegistry(registry);

        var lf = com.github.orenaidaucac.royItems.lore.LoreFormat.fromConfig(
                "default", YamlConfiguration.loadConfiguration(Path.of("src/main/resources/lore-format/default.yml").toFile()));
        engine.applyPreparedFormats(new com.github.orenaidaucac.royItems.lore.DynamicLoreEngine.PreparedLoreFormats(
                lf, java.util.Map.of("default", lf)));

        List<String> lore = engine.buildLore(sword, List.of("power_ruby", ""), 0L);
        String joined = String.join("\n", lore);

        // 1. Stat line shows base 10 (+5) from gem
        assertTrue(joined.contains("10 &a(+5)"), "Expected '10 &a(+5)' in lore:\n" + joined);
        // 2. MAX_HEALTH on gem is ignored because test_sword has no base MAX_HEALTH
        assertFalse(joined.contains("20"), "Unexpected MAX_HEALTH bonus in lore:\n" + joined);
        // 3. #sockets# shows filled gem display name and empty socket
        assertTrue(joined.contains("&c&lPower Ruby"), "Expected filled gem name in #sockets#:\n" + joined);
        assertTrue(joined.contains("Empty Socket (A)"), "Expected empty socket (A) in #sockets#:\n" + joined);
    }

    @Test
    @DisplayName("PET Stat Parity: ItemType.PET matches TALISMAN passive & gear rules and loads PET.yml sample")
    void testPetItemTypeAndSample() {
        assertTrue(com.github.orenaidaucac.royItems.item.ItemType.PET.isInventoryPassive());
        assertTrue(com.github.orenaidaucac.royItems.item.ItemType.PET.isGear());
        assertEquals(
                com.github.orenaidaucac.royItems.item.ItemType.TALISMAN.isInventoryPassive(),
                com.github.orenaidaucac.royItems.item.ItemType.PET.isInventoryPassive());

        Path petFile = Path.of("src/main/resources/item/PET.yml");
        assertTrue(Files.exists(petFile), "Missing item/PET.yml");
        YamlConfiguration petYaml = YamlConfiguration.loadConfiguration(petFile.toFile());
        assertEquals(25, petYaml.getInt("guardian_cub.stats.max-health"));
        assertEquals(5, petYaml.getInt("guardian_cub.stats.attack-damage"));

        // Verify PlayerStatCache stacks PET +25 max-health onto base 20 -> 45 (never overwrites to 25)
        var cache = new com.github.orenaidaucac.royItems.stat.PlayerStatCache();
        cache.addStat(StatType.MAX_HEALTH, new com.github.orenaidaucac.royItems.stat.StatModifier(25.0, 0.0));
        assertEquals(45.0, cache.calculateTotal(StatType.MAX_HEALTH, 20.0), 0.001);
    }

    @Test
    @DisplayName("Custom Skill Lore: #calc:...# with nested #level# inside skill description evaluates cleanly")
    void testCustomSkillCalcPlaceholderInDescription() throws Exception {
        var method = com.github.orenaidaucac.royItems.lore.DynamicLoreEngine.class
                .getDeclaredMethod("replaceSkillPlaceholders",
                        String.class, int.class, String.class, String.class, String.class, java.text.DecimalFormat.class);
        method.setAccessible(true);
        java.text.DecimalFormat df = new java.text.DecimalFormat("#,##0.##");
        String rendered = (String) method.invoke(
                null,
                "&7Deals &c#calc:8 + (#level# * 3.5)# &7damage at Lv.#level#",
                2, "Flame Slash", "50", "5", df);
        assertEquals("&7Deals &c15 &7damage at Lv.2", rendered);
    }

    @Test
    @DisplayName("Lang Parity: all 7 language files include v2026.1.16 statsinv & gem-removal keys")
    void testLangKeyParity() throws Exception {
        List<String> requiredKeys = List.of(
                "player-not-found", "statsinv-disabled", "statsinv-not-found",
                "statsinv-world-disabled", "statsinv-combat-blocked", "statsinv-swap-cooldown",
                "statsinv-slot-locked", "statsinv-slot-unlocked", "statsinv-migrate-success",
                "gem-removal-gui-title", "gem-removal-no-gems", "gem-removal-protected",
                "gem-removal-failed", "gem-removal-success"
        );
        List<String> langs = List.of("de-DE.yml", "en-US.yml", "es-ES.yml", "ja-JP.yml", "ko-KR.yml", "ru-RU.yml", "vi-VN.yml");
        Path langDir = Path.of("src/main/resources/lang");
        for (String lang : langs) {
            Path p = langDir.resolve(lang);
            assertTrue(Files.exists(p), "Missing lang file: " + lang);
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(p.toFile());
            var msgSec = yaml.getConfigurationSection("messages");
            assertNotNull(msgSec, "Missing messages section in " + lang);
            for (String key : requiredKeys) {
                assertTrue(msgSec.contains(key), "Lang " + lang + " missing key: " + key);
            }
        }
    }
}
