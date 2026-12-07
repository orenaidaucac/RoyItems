package com.github.orenaidaucac.royItems.statsinv;

import com.github.orenaidaucac.royItems.core.config.RecursiveYamlScanner;
import com.github.orenaidaucac.royItems.item.ItemRegistry;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.stat.StatModifier;
import com.github.orenaidaucac.royItems.stat.StatType;
import com.github.orenaidaucac.royItems.statsinv.StatsInventoryDefinition.*;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Loads, validates, and indexes all virtual accessory bag definitions from
 * {@code plugins/RoyItems/stats-inventories/} (recursively).
 */
public class StatsInventoryConfigManager {

    private final Path rootDir;
    private final Logger logger;
    private final ItemRegistry itemRegistry;
    private final Supplier<InputStream> sampleResourceSupplier;

    private final Map<String, StatsInventoryDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, String> aliasToId = new LinkedHashMap<>();
    private final List<String> validationWarnings = new ArrayList<>();

    public StatsInventoryConfigManager(Path dataDir,
                                       Logger logger,
                                       ItemRegistry itemRegistry,
                                       Supplier<InputStream> sampleResourceSupplier) {
        this.rootDir = dataDir.resolve("stats-inventories");
        this.logger = logger;
        this.itemRegistry = itemRegistry;
        this.sampleResourceSupplier = sampleResourceSupplier;
    }

    public void loadAll() {
        definitions.clear();
        aliasToId.clear();
        validationWarnings.clear();

        boolean dirExisted = Files.exists(rootDir);
        RecursiveYamlScanner.ScanResult scan = RecursiveYamlScanner.scan(
                rootDir, RecursiveYamlScanner.DEFAULT_MAX_DEPTH, logger);
        validationWarnings.addAll(scan.warnings());

        if ((!dirExisted || scan.files().isEmpty()) && sampleResourceSupplier != null) {
            copySampleIfMissing();
            scan = RecursiveYamlScanner.scan(
                    rootDir, RecursiveYamlScanner.DEFAULT_MAX_DEPTH, logger);
        }

        for (RecursiveYamlScanner.ScannedFile file : scan.files()) {
            loadSingleFile(file);
        }

        logger.info("Loaded " + definitions.size() + " stats-inventory configuration(s).");
    }

    private void copySampleIfMissing() {
        Path sampleTarget = rootDir.resolve("accessories.yml");
        if (Files.exists(sampleTarget)) return;
        try (InputStream in = sampleResourceSupplier.get()) {
            if (in != null) {
                Files.createDirectories(rootDir);
                Files.copy(in, sampleTarget);
            }
        } catch (IOException e) {
            logger.log(Level.WARNING, "Failed to write default stats-inventories/accessories.yml", e);
        }
    }

    private void loadSingleFile(RecursiveYamlScanner.ScannedFile file) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.path().toFile());
        String rawId = yaml.getString("id", file.baseName());
        String id = normalizeId(rawId);
        if (id.isEmpty()) {
            warn("Skipping stats-inventory with empty ID: " + file.relativePath());
            return;
        }
        if (definitions.containsKey(id)) {
            warn("Duplicate stats-inventory ID '" + id + "' in " + file.relativePath() + "; skipping.");
            return;
        }

        StatsInventoryDefinition def = new StatsInventoryDefinition();
        def.setId(id);
        def.setRelativePath(file.relativePath());
        def.setTitle(yaml.getString("title", "&8Accessory Bag (#used#/#max#)"));

        int rows = yaml.getInt("rows", 5);
        if (rows < 1 || rows > 6) {
            warn("Inventory '" + id + "' has invalid rows=" + rows + "; clamping to 1..6.");
            rows = Math.max(1, Math.min(6, rows));
        }
        def.setRows(rows);
        int size = def.getSize();

        def.setPermission(yaml.getString("permission", "royitems.statsinv.use"));
        def.setMaxTotalItems(yaml.getInt("limits.max-total-items", yaml.getInt("max-total-items", -1)));
        def.setAllowDuplicateId(yaml.getBoolean("limits.allow-duplicate-id", yaml.getBoolean("allow-duplicate-id", false)));
        def.setDefaultMaxAmountPerSlot(Math.max(1, yaml.getInt("limits.max-amount-per-slot",
                yaml.getInt("max-amount-per-slot", 1))));

        ConfigurationSection perTypeSec = yaml.getConfigurationSection("limits.max-per-type");
        if (perTypeSec == null) perTypeSec = yaml.getConfigurationSection("max-per-type");
        if (perTypeSec != null) {
            for (String key : perTypeSec.getKeys(false)) {
                ItemType type = parseItemType(key);
                if (type != null) {
                    def.getMaxPerType().put(type, perTypeSec.getInt(key));
                } else {
                    warn("Inventory '" + id + "' unknown max-per-type key: " + key);
                }
            }
        }

        if (yaml.contains("drop-on-death")) {
            def.setDropOnDeathOverride(yaml.getBoolean("drop-on-death"));
        }
        if (yaml.contains("combat-cooldown-seconds")) {
            def.setCombatCooldownOverride(yaml.getInt("combat-cooldown-seconds"));
        }
        if (yaml.contains("swap-cooldown-ms")) {
            def.setSwapCooldownOverride(yaml.getLong("swap-cooldown-ms"));
        }
        for (String world : yaml.getStringList("disabled-worlds")) {
            if (world != null && !world.isBlank()) {
                def.getDisabledWorlds().add(world.trim().toLowerCase(Locale.ROOT));
            }
        }

        // Aliases
        for (String rawAlias : yaml.getStringList("aliases")) {
            if (rawAlias == null || rawAlias.isBlank()) continue;
            String alias = rawAlias.trim().toLowerCase(Locale.ROOT);
            if (alias.startsWith("/")) alias = alias.substring(1);
            if (alias.isEmpty()) continue;
            String existingOwner = aliasToId.get(alias);
            if (existingOwner != null) {
                warn("Duplicate command alias '/" + alias + "' in '" + id
                        + "' (already claimed by '" + existingOwner + "'); ignoring.");
                continue;
            }
            aliasToId.put(alias, id);
            def.getAliases().add(alias);
        }

        Set<Integer> occupiedSlots = new HashSet<>();

        // Item slots
        ConfigurationSection itemSlotsSec = yaml.getConfigurationSection("item-slots");
        if (itemSlotsSec == null) itemSlotsSec = yaml.getConfigurationSection("slots");
        if (itemSlotsSec != null) {
            parseItemSlots(def, itemSlotsSec, size, occupiedSlots);
        } else if (yaml.isList("item-slots")) {
            for (int slot : yaml.getIntegerList("item-slots")) {
                registerItemSlot(def, slot, null, size, occupiedSlots);
            }
        }

        // Decorative icons
        ConfigurationSection decoSec = yaml.getConfigurationSection("decorative-icons");
        if (decoSec != null) {
            parseIconGroup(def.getId(), "decorative-icons", decoSec, size, occupiedSlots, def.getDecorativeIcons(), false);
        }

        // Info, stats-summary, set-bonus special icons
        parseSpecialIconSection(def.getId(), "info-slot", yaml, size, occupiedSlots, def.getInfoSlots());
        parseSpecialIconSection(def.getId(), "stats-summary-slot", yaml, size, occupiedSlots, def.getStatsSummarySlots());
        parseSpecialIconSection(def.getId(), "set-bonus-slot", yaml, size, occupiedSlots, def.getSetBonusSlots());

        // Stat caps
        ConfigurationSection capSec = yaml.getConfigurationSection("stat-caps");
        if (capSec != null) {
            for (String statKey : capSec.getKeys(false)) {
                StatType st = StatType.fromKey(statKey);
                if (st != null) {
                    def.getStatCaps().put(st, capSec.getDouble(statKey));
                } else {
                    warn("Inventory '" + id + "' unknown stat in stat-caps: " + statKey);
                }
            }
        }

        // Resonance / Set Bonuses
        ConfigurationSection resSec = yaml.getConfigurationSection("resonance-bonuses");
        if (resSec != null) {
            for (String resId : resSec.getKeys(false)) {
                ConfigurationSection entry = resSec.getConfigurationSection(resId);
                if (entry == null) continue;
                ResonanceBonus bonus = new ResonanceBonus();
                bonus.setId(resId);
                bonus.setDisplayName(entry.getString("display-name", resId));
                bonus.setRequiredCount(Math.max(1, entry.getInt("required-count", 2)));
                for (String reqId : entry.getStringList("required-ids")) {
                    if (reqId != null && !reqId.isBlank()) {
                        bonus.getRequiredIds().add(reqId.trim().toLowerCase(Locale.ROOT));
                    }
                }
                ConfigurationSection statsSec = entry.getConfigurationSection("stats");
                if (statsSec != null) {
                    for (String statKey : statsSec.getKeys(false)) {
                        StatType st = StatType.fromKey(statKey);
                        if (st != null) {
                            StatModifier mod = parseStatModifier(statsSec.get(statKey));
                            if (mod != null) {
                                bonus.getStats().put(st, mod);
                            }
                        } else {
                            warn("Inventory '" + id + "' resonance '" + resId + "' unknown stat: " + statKey);
                        }
                    }
                }
                def.getResonanceBonuses().add(bonus);
            }
        }

        // Sounds & Particles
        def.setPlaceSound(parseSound(yaml.getConfigurationSection("sounds.place"), id));
        def.setTakeSound(parseSound(yaml.getConfigurationSection("sounds.take"), id));
        def.setRejectSound(parseSound(yaml.getConfigurationSection("sounds.reject"), id));
        def.setUnlockSound(parseSound(yaml.getConfigurationSection("sounds.unlock"), id));
        def.setPlaceParticle(parseParticle(yaml.getString("particles.place"), id));
        def.setRejectParticle(parseParticle(yaml.getString("particles.reject"), id));

        definitions.put(id, def);
    }

    private void parseItemSlots(StatsInventoryDefinition def,
                                ConfigurationSection sec,
                                int size,
                                Set<Integer> occupiedSlots) {
        for (String key : sec.getKeys(false)) {
            ConfigurationSection slotSec = sec.getConfigurationSection(key);
            List<Integer> slots = parseSlotKeys(key);
            if (slots.isEmpty()) {
                warn("Inventory '" + def.getId() + "' invalid slot specification '" + key + "' in item-slots.");
                continue;
            }
            for (int slot : slots) {
                registerItemSlot(def, slot, slotSec, size, occupiedSlots);
            }
        }
    }

    private void registerItemSlot(StatsInventoryDefinition def,
                                  int slot,
                                  ConfigurationSection slotSec,
                                  int size,
                                  Set<Integer> occupiedSlots) {
        if (slot < 0 || slot >= size) {
            warn("Inventory '" + def.getId() + "' slot " + slot + " is out of bounds (0-" + (size - 1) + "); skipping.");
            return;
        }
        if (!occupiedSlots.add(slot)) {
            warn("Inventory '" + def.getId() + "' duplicate slot " + slot + "; skipping duplicate.");
            return;
        }

        SlotConfig cfg = new SlotConfig();
        cfg.setSlot(slot);
        cfg.setMaxAmount(def.getDefaultMaxAmountPerSlot());

        if (slotSec != null) {
            List<String> rawTypes = slotSec.getStringList("allowed-types");
            if (!rawTypes.isEmpty()) {
                Set<ItemType> types = EnumSet.noneOf(ItemType.class);
                for (String t : rawTypes) {
                    ItemType parsed = parseItemType(t);
                    if (parsed != null) {
                        types.add(parsed);
                    } else {
                        warn("Inventory '" + def.getId() + "' slot " + slot + " unknown allowed-type: " + t);
                    }
                }
                if (!types.isEmpty()) {
                    cfg.setAllowedTypes(types);
                }
            }

            for (String rawItemId : slotSec.getStringList("allowed-ids")) {
                if (rawItemId == null || rawItemId.isBlank()) continue;
                String itemId = rawItemId.trim().toLowerCase(Locale.ROOT);
                cfg.getAllowedIds().add(itemId);
                if (itemRegistry != null) {
                    boolean found = false;
                    for (ItemType allowedType : cfg.getAllowedTypes()) {
                        if (itemRegistry.get(allowedType, itemId) != null) {
                            found = true;
                            break;
                        }
                    }
                    if (!found) {
                        warn("Inventory '" + def.getId() + "' slot " + slot
                                + " references allowed-id '" + itemId + "' which is not currently registered.");
                    }
                }
            }

            if (slotSec.contains("max-amount")) {
                cfg.setMaxAmount(Math.max(1, slotSec.getInt("max-amount", 1)));
            }

            ConfigurationSection unlockSec = slotSec.getConfigurationSection("unlock");
            if (unlockSec != null) {
                cfg.setUnlock(parseUnlockConfig(def.getId(), slot, unlockSec));
            }
        }

        def.getItemSlots().put(slot, cfg);
    }

    private SlotUnlockConfig parseUnlockConfig(String invId, int slot, ConfigurationSection sec) {
        SlotUnlockConfig unlock = new SlotUnlockConfig();
        String rawType = sec.getString("type", "NONE").trim().toUpperCase(Locale.ROOT);
        if (rawType.startsWith("EXCELLENTECONOMY_")) {
            unlock.setType(UnlockType.EXCELLENTECONOMY);
            unlock.setCurrencyId(rawType.substring("EXCELLENTECONOMY_".length()).toLowerCase(Locale.ROOT));
        } else {
            try {
                unlock.setType(UnlockType.valueOf(rawType));
            } catch (IllegalArgumentException e) {
                warn("Inventory '" + invId + "' slot " + slot + " unknown unlock type '" + rawType + "'; using NONE.");
                unlock.setType(UnlockType.NONE);
            }
        }
        if (sec.contains("currency-id")) {
            unlock.setCurrencyId(sec.getString("currency-id", "").trim().toLowerCase(Locale.ROOT));
        }
        unlock.setPermission(sec.getString("permission", ""));
        unlock.setCost(Math.max(0.0, sec.getDouble("cost", 0.0)));
        unlock.setItemType(sec.getString("item-type", "MATERIAL").trim().toUpperCase(Locale.ROOT));
        unlock.setItemId(sec.getString("item-id", "").trim().toLowerCase(Locale.ROOT));
        unlock.setItemAmount(Math.max(1, sec.getInt("item-amount", 1)));
        ConfigurationSection lockedIconSec = sec.getConfigurationSection("locked-icon");
        if (lockedIconSec != null) {
            unlock.setLockedIcon(parseIconConfig(invId, "slot-" + slot + "-locked", lockedIconSec));
        }
        return unlock;
    }

    private void parseIconGroup(String invId,
                                String sectionName,
                                ConfigurationSection sec,
                                int size,
                                Set<Integer> occupiedSlots,
                                Map<Integer, GuiIconConfig> target,
                                boolean singleIconDefinition) {
        if (singleIconDefinition) {
            GuiIconConfig icon = parseIconConfig(invId, sectionName, sec);
            List<Integer> slots = new ArrayList<>();
            if (sec.contains("slot")) slots.add(sec.getInt("slot"));
            if (sec.isList("slots")) slots.addAll(sec.getIntegerList("slots"));
            for (int slot : slots) {
                if (slot < 0 || slot >= size) {
                    warn("Inventory '" + invId + "' " + sectionName + " slot " + slot + " out of bounds.");
                    continue;
                }
                if (!occupiedSlots.add(slot)) {
                    warn("Inventory '" + invId + "' " + sectionName + " slot " + slot + " overlaps existing slot.");
                    continue;
                }
                target.put(slot, icon);
            }
            return;
        }

        for (String key : sec.getKeys(false)) {
            ConfigurationSection iconSec = sec.getConfigurationSection(key);
            if (iconSec == null) continue;
            GuiIconConfig icon = parseIconConfig(invId, sectionName + "." + key, iconSec);
            List<Integer> slots = new ArrayList<>();
            if (iconSec.isList("slots")) {
                slots.addAll(iconSec.getIntegerList("slots"));
            } else if (iconSec.contains("slot")) {
                slots.add(iconSec.getInt("slot"));
            } else {
                slots.addAll(parseSlotKeys(key));
            }
            for (int slot : slots) {
                if (slot < 0 || slot >= size) {
                    warn("Inventory '" + invId + "' " + sectionName + " slot " + slot + " out of bounds.");
                    continue;
                }
                if (!occupiedSlots.add(slot)) {
                    warn("Inventory '" + invId + "' " + sectionName + " slot " + slot + " overlaps existing slot.");
                    continue;
                }
                target.put(slot, icon);
            }
        }
    }

    private void parseSpecialIconSection(String invId,
                                         String key,
                                         YamlConfiguration yaml,
                                         int size,
                                         Set<Integer> occupiedSlots,
                                         Map<Integer, GuiIconConfig> target) {
        ConfigurationSection sec = yaml.getConfigurationSection(key);
        if (sec == null) return;
        parseIconGroup(invId, key, sec, size, occupiedSlots, target, true);
    }

    private GuiIconConfig parseIconConfig(String invId, String path, ConfigurationSection sec) {
        GuiIconConfig icon = new GuiIconConfig();
        String rawMat = sec.getString("material", "GRAY_STAINED_GLASS_PANE");
        Material mat = Material.matchMaterial(rawMat != null ? rawMat.trim() : "GRAY_STAINED_GLASS_PANE");
        if (mat == null) {
            warn("Inventory '" + invId + "' invalid material '" + rawMat + "' at " + path + "; using GRAY_STAINED_GLASS_PANE.");
            mat = Material.GRAY_STAINED_GLASS_PANE;
        }
        icon.setMaterial(mat);
        icon.setName(sec.getString("name", " "));
        icon.setLore(new ArrayList<>(sec.getStringList("lore")));
        icon.setGlow(sec.getBoolean("glow", false));
        icon.setCustomModelData(sec.getInt("custom-model-data", 0));
        icon.setItemModel(sec.getString("item-model", ""));
        icon.setPlayerHead(sec.getBoolean("player-head", false));
        return icon;
    }

    private List<Integer> parseSlotKeys(String key) {
        List<Integer> slots = new ArrayList<>();
        if (key == null || key.isBlank()) return slots;
        for (String part : key.split(",")) {
            String trimmed = part.trim();
            if (trimmed.contains("-")) {
                String[] bounds = trimmed.split("-", 2);
                try {
                    int start = Integer.parseInt(bounds[0].trim());
                    int end = Integer.parseInt(bounds[1].trim());
                    int step = start <= end ? 1 : -1;
                    for (int i = start; step > 0 ? i <= end : i >= end; i += step) {
                        slots.add(i);
                    }
                } catch (NumberFormatException ignored) {}
            } else {
                try {
                    slots.add(Integer.parseInt(trimmed));
                } catch (NumberFormatException ignored) {}
            }
        }
        return slots;
    }

    private ItemType parseItemType(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return ItemType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private StatModifier parseStatModifier(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number num) {
            return new StatModifier(num.doubleValue(), 0.0);
        }
        String text = String.valueOf(raw).trim();
        if (text.isEmpty()) return null;
        boolean percent = text.endsWith("%");
        if (percent) {
            text = text.substring(0, text.length() - 1).trim();
        }
        try {
            double val = Double.parseDouble(text);
            return percent ? new StatModifier(0.0, val / 100.0) : new StatModifier(val, 0.0);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private SoundEffect parseSound(ConfigurationSection sec, String invId) {
        if (sec == null) return null;
        String raw = sec.getString("sound", "");
        if (raw == null || raw.isBlank()) return null;
        try {
            Sound sound = Sound.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            SoundEffect effect = new SoundEffect();
            effect.setSound(sound);
            effect.setVolume((float) sec.getDouble("volume", 1.0));
            effect.setPitch((float) sec.getDouble("pitch", 1.0));
            return effect;
        } catch (IllegalArgumentException e) {
            warn("Inventory '" + invId + "' unknown sound: " + raw);
            return null;
        }
    }

    private Particle parseParticle(String raw, String invId) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Particle.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            warn("Inventory '" + invId + "' unknown particle: " + raw);
            return null;
        }
    }

    private String normalizeId(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private void warn(String message) {
        validationWarnings.add(message);
        logger.warning("[StatsInventories] " + message);
    }

    public StatsInventoryDefinition getDefinition(String id) {
        if (id == null) return null;
        return definitions.get(normalizeId(id));
    }

    public StatsInventoryDefinition getByAlias(String alias) {
        if (alias == null) return null;
        String clean = alias.trim().toLowerCase(Locale.ROOT);
        if (clean.startsWith("/")) clean = clean.substring(1);
        String id = aliasToId.get(clean);
        return id != null ? definitions.get(id) : null;
    }

    public Map<String, StatsInventoryDefinition> getAllDefinitions() {
        return Collections.unmodifiableMap(definitions);
    }

    public Map<String, String> getAliasToId() {
        return Collections.unmodifiableMap(aliasToId);
    }

    public List<String> getValidationWarnings() {
        return Collections.unmodifiableList(validationWarnings);
    }
}
