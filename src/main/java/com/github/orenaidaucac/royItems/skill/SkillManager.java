package com.github.orenaidaucac.royItems.skill;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.config.RecursiveYamlScanner;
import com.github.orenaidaucac.royItems.core.platform.PlatformScheduler;
import com.github.orenaidaucac.royItems.item.ItemDefinition;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.skill.math.CompiledExpression;
import com.github.orenaidaucac.royItems.skill.model.*;
import com.github.orenaidaucac.royItems.skill.parser.SkillLineParser;
import com.github.orenaidaucac.royItems.skill.runtime.*;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Central manager for Custom Skills: recursive YAML loading, load-time validation,
 * per-player trigger indexing, timer scheduling, and clean reload/shutdown lifecycle.
 */
public final class SkillManager implements SkillExecutor.SkillRegistryProvider {

    public static final String EXAMPLE_DOC_FILENAME = "_example-skill.yml";
    private static final String EXAMPLE_DOC_RESOURCE = "custom-skills/_example-skill.yml";
    private static final Pattern VALID_SKILL_ID = Pattern.compile("^[a-zA-Z0-9_-]+$");

    private final RoyItems plugin;
    private final Map<String, SkillDefinition> skills = new ConcurrentHashMap<>();
    private final SkillVariableStore variableStore = new SkillVariableStore();
    private final SkillCooldownManager cooldownManager = new SkillCooldownManager();
    private final PlayerSkillIndex playerIndex = new PlayerSkillIndex();
    private final TemporaryBlockTracker tempBlockTracker;
    private final SkillExecutor executor;

    private volatile SkillConfig config = SkillConfig.defaults();
    private PlatformScheduler.TaskHandle timerTask;
    private long timerTickCounter = 0L;
    private volatile boolean warnedExampleDocWriteFailure = false;
    private volatile byte[] cachedExampleDocBytes = null;

    private final boolean paperSupported;
    private final boolean protocolLibAvailable;

    public SkillManager(RoyItems plugin) {
        this.plugin = plugin;
        this.tempBlockTracker = new TemporaryBlockTracker(plugin);
        this.executor = new SkillExecutor(plugin, this, variableStore, cooldownManager, tempBlockTracker);
        this.paperSupported = checkClass("com.destroystokyo.paper.event.player.PlayerJumpEvent");
        this.protocolLibAvailable = Bukkit.getPluginManager().isPluginEnabled("ProtocolLib");
    }

    public void initialize() {
        File folder = new File(plugin.getDataFolder(), "custom-skills");
        if (!folder.exists()) {
            folder.mkdirs();
        }
        ensureExampleSkillDoc();
        var initialScan = RecursiveYamlScanner.scan(folder.toPath(), getConfig().maxScanDepth(), plugin.getLogger());
        boolean hasUserSkillFiles = initialScan.files().stream().anyMatch(f -> !isExampleDocFile(f));
        if (!hasUserSkillFiles) {
            saveResourceIfNotExists("custom-skills/examples/warrior_skills.yml");
            saveResourceIfNotExists("custom-skills/examples/utility_skills.yml");
        }
        applyPreparedSkills(prepareSkills());
        startTimerLoop();
    }

    public Map<String, SkillDefinition> prepareSkills() {
        SkillConfig latestCfg = SkillConfig.fromConfig(plugin.getConfig());
        this.config = latestCfg;

        Map<String, SkillDefinition> loaded = new LinkedHashMap<>();
        Map<String, String> loadedPaths = new HashMap<>();
        File folder = new File(plugin.getDataFolder(), "custom-skills");
        if (!folder.exists()) folder.mkdirs();

        ensureExampleSkillDoc();

        var scan = RecursiveYamlScanner.scan(folder.toPath(), latestCfg.maxScanDepth(), plugin.getLogger());
        for (var scanned : scan.files()) {
            if (isExampleDocFile(scanned)) {
                continue;
            }
            try {
                FileConfiguration yaml = YamlConfiguration.loadConfiguration(scanned.path().toFile());
                for (String rawKey : yaml.getKeys(false)) {
                    ConfigurationSection sec = yaml.getConfigurationSection(rawKey);
                    if (sec == null) continue;
                    String cleanId = rawKey.trim();
                    if (!VALID_SKILL_ID.matcher(cleanId).matches()) {
                        plugin.getLogger().warning("[CustomSkills] Invalid skill ID '" + cleanId + "' in '"
                                + scanned.relativePath() + "'. Only letters, numbers, '_', '-' are allowed.");
                        continue;
                    }
                    String lowerId = cleanId.toLowerCase(Locale.ROOT);
                    if (loaded.containsKey(lowerId)) {
                        plugin.getLogger().warning("[CustomSkills] Duplicate skill ID '" + cleanId + "' found at '"
                                + loadedPaths.get(lowerId) + "' and '" + scanned.relativePath()
                                + "'. Keeping '" + loadedPaths.get(lowerId) + "' and skipping '" + scanned.relativePath() + "'.");
                        continue;
                    }
                    SkillDefinition def = parseSkill(cleanId, scanned, sec, latestCfg);
                    loaded.put(lowerId, def);
                    loadedPaths.put(lowerId, scanned.relativePath());
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "[CustomSkills] Failed to load '" + scanned.relativePath() + "': " + e.getMessage(), e);
            }
        }
        return loaded;
    }

    public synchronized void applyPreparedSkills(Map<String, SkillDefinition> prepared) {
        executor.cancelAllTasks();
        cooldownManager.clearAll();
        variableStore.clearAll();
        skills.clear();
        if (prepared != null) {
            skills.putAll(prepared);
        }
        plugin.getLogger().info("[CustomSkills] Loaded " + skills.size() + " custom skills.");
        for (Player p : Bukkit.getOnlinePlayers()) {
            rebuildPlayerIndex(p);
        }
    }

    public void shutdown() {
        if (timerTask != null) {
            timerTask.cancel();
            timerTask = null;
        }
        executor.cancelAllTasks();
        cooldownManager.clearAll();
        variableStore.clearAll();
        playerIndex.clearAll();
        SkillDamageHelper.clear();
    }

    private SkillDefinition parseSkill(String id, RecursiveYamlScanner.ScannedFile file, ConfigurationSection sec, SkillConfig cfg) {
        String rel = file.relativePath();
        String displayName = sec.getString("display-name", id);
        List<String> description = sec.getStringList("description");

        CompiledExpression chancesExpr = CompiledExpression.constant(100.0);
        if (sec.contains("chances")) {
            try {
                chancesExpr = CompiledExpression.compile(String.valueOf(sec.get("chances")));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ") Invalid 'chances' formula: " + e.getMessage());
                return invalidSkill(id, file);
            }
        }

        CompiledExpression cooldownExpr = CompiledExpression.constant(0.0);
        if (sec.contains("cooldown")) {
            try {
                cooldownExpr = CompiledExpression.compile(String.valueOf(sec.get("cooldown")));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ") Invalid 'cooldown' formula: " + e.getMessage());
                return invalidSkill(id, file);
            }
        }

        List<ConditionSpec> conditions = parseConditionList(sec.getStringList("conditions"), rel, id, "conditions");
        List<ConditionSpec> targetConds = parseConditionList(sec.getStringList("target-conditions"), rel, id, "target-conditions");
        List<ConditionSpec> triggerConds = parseConditionList(sec.getStringList("trigger-conditions"), rel, id, "trigger-conditions");

        List<SkillDefinition.TriggerBinding> triggers = new ArrayList<>();
        for (String rawTrig : sec.getStringList("triggers")) {
            String t = rawTrig.trim();
            int colon = t.indexOf(':');
            String namePart = colon > 0 ? t.substring(0, colon) : t;
            int interval = 20;
            if (colon > 0) {
                try { interval = Math.max(1, Integer.parseInt(t.substring(colon + 1).trim())); }
                catch (NumberFormatException e) {
                    plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ") Invalid timer ticks in trigger '" + rawTrig + "'.");
                    continue;
                }
            }
            SkillTriggerType type = SkillTriggerType.fromName(namePart);
            if (type == null) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ") Unsupported trigger '" + rawTrig + "'.");
                continue;
            }
            if (type.isPaperRequired() && !paperSupported) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ") Trigger '" + rawTrig + "' requires Paper+ and is disabled on this server.");
                continue;
            }
            if (type.isProtocolLibRequired() && !protocolLibAvailable) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ") Trigger '" + rawTrig + "' requires ProtocolLib and is disabled.");
                continue;
            }
            triggers.add(new SkillDefinition.TriggerBinding(type, interval));
        }

        List<EffectLineSpec> effects = new ArrayList<>();
        List<String> rawEffects = sec.getStringList("effects");
        for (int i = 0; i < rawEffects.size(); i++) {
            int lineNo = i + 1;
            String line = rawEffects.get(i);
            try {
                EffectLineSpec spec = SkillLineParser.parseEffectLine(lineNo, line, cfg);
                String canonical = MechanicCatalog.canonicalize(spec.mechanic());
                if (!MechanicCatalog.isSupported(canonical)) {
                    plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo + ") Unsupported effect '" + spec.mechanic() + "'.");
                    continue;
                }
                if (!validateResourceEnums(spec, canonical, rel, id, lineNo)) {
                    continue;
                }
                effects.add(spec);
            } catch (Exception e) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo + ") Syntax error: " + e.getMessage());
            }
        }

        return new SkillDefinition(
                id, file.path(), rel, displayName, List.copyOf(description),
                chancesExpr, cooldownExpr, conditions, targetConds, triggerConds,
                List.copyOf(triggers), List.copyOf(effects), true
        );
    }

    private boolean validateResourceEnums(EffectLineSpec spec, String canonical, String rel, String id, int lineNo) {
        Map<String, String> p = spec.params();
        if ("sound".equals(canonical)) {
            String s = p.getOrDefault("sound", p.getOrDefault("type", ""));
            if (!s.isBlank() && MinecraftRegistryHelper.resolveSound(s) == null) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo + ") Unknown Sound '" + s + "'.");
            }
        } else if (canonical.contains("particle")) {
            String pt = p.getOrDefault("particle", p.getOrDefault("type", ""));
            if (!pt.isBlank() && MinecraftRegistryHelper.resolveParticle(pt) == null) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo + ") Unknown Particle '" + pt + "'.");
            }
        } else if ("potion".equals(canonical)) {
            String pot = p.getOrDefault("type", "");
            if (!pot.isBlank() && MinecraftRegistryHelper.resolvePotion(pot) == null) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo + ") Unknown PotionEffectType '" + pot + "'.");
            }
        } else if ("mythicmobskills".equals(canonical)) {
            String mmSkill = p.getOrDefault("skill", p.getOrDefault("s", "")).trim();
            if (mmSkill.isEmpty()) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo
                        + ") Missing required 'skill' parameter for mythicmobskills.");
                return false;
            }
            var mmHook = plugin.getIntegrationManager() != null ? plugin.getIntegrationManager().getMythicMobsHook() : null;
            if (mmHook == null || !mmHook.isAvailable()) {
                if (mmHook == null || mmHook.shouldWarnRateLimited("missing_mm_plugin", 60_000L)) {
                    plugin.getLogger().warning("[CustomSkills] MythicMobs is not installed/enabled; mythicmobskills effects will be disabled until MythicMobs is available.");
                }
            } else if (!mmHook.hasSkill(mmSkill)) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo
                        + ") MythicMobs skill '" + mmSkill + "' is not currently loaded (will re-check at runtime).");
            }
        }
        if (config != null && config.heavySkillWarnings()) {
            warnIfHeavyEffect(spec, canonical, rel, id, lineNo);
        }
        return true;
    }

    private void warnIfHeavyEffect(EffectLineSpec eff, String canonical, String rel, String id, int lineNo) {
        Map<String, String> p = eff.params();
        double pts = parseStaticDouble(p.get("points"));
        if (pts > 32) {
            plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo
                    + ") Heavy particle 'points=" + (int) pts + "' (>32); will be clamped/scaled under load.");
        }
        double amt = parseStaticDouble(p.get("amount"));
        if (SkillExecutor.isCosmeticMechanic(canonical) && amt > 40) {
            plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo
                    + ") Heavy particle 'amount=" + (int) amt + "' (>40); consider lowering for client FPS.");
        }
        if (eff.targeter() != null) {
            double rad = parseStaticDouble(eff.targeter().params().get("radius"));
            if (rad > 20) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo
                        + ") Large targeter 'radius=" + rad + "' (>20) may increase entity scan cost in crowded fights.");
            }
        }
        if (eff.repeat() > 15) {
            plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", effect #" + lineNo
                    + ") High 'repeat=" + eff.repeat() + "' (>15); spawns sustained repeating tasks.");
        }
    }

    private static double parseStaticDouble(String raw) {
        if (raw == null || raw.isBlank()) return -1;
        try { return Double.parseDouble(raw.trim()); } catch (NumberFormatException e) { return -1; }
    }

    private List<ConditionSpec> parseConditionList(List<String> lines, String rel, String id, String sectionName) {
        List<ConditionSpec> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            try {
                out.add(SkillLineParser.parseConditionLine(lines.get(i)));
            } catch (Exception e) {
                plugin.getLogger().warning("[CustomSkills] (" + rel + " -> " + id + ", " + sectionName + " #" + (i + 1) + ") " + e.getMessage());
            }
        }
        return List.copyOf(out);
    }

    private SkillDefinition invalidSkill(String id, RecursiveYamlScanner.ScannedFile file) {
        return new SkillDefinition(id, file.path(), file.relativePath(), id, List.of(),
                CompiledExpression.constant(0.0), CompiledExpression.constant(0.0),
                List.of(), List.of(), List.of(), List.of(), List.of(), false);
    }

    public void rebuildPlayerIndex(Player player) {
        if (player == null || !player.isOnline() || plugin.getItemPDCManager() == null || plugin.getItemRegistry() == null) {
            return;
        }
        Map<String, Integer> highestLevels = new HashMap<>();
        PlayerInventory inv = player.getInventory();

        // Equipment slots matching StatManager slot rules
        collectItemSkills(player, inv.getItemInMainHand(), EquipmentSlot.HAND, false, false, highestLevels);
        collectItemSkills(player, inv.getItemInOffHand(), EquipmentSlot.OFF_HAND, false, false, highestLevels);
        collectItemSkills(player, inv.getHelmet(), EquipmentSlot.HEAD, false, false, highestLevels);
        collectItemSkills(player, inv.getChestplate(), EquipmentSlot.CHEST, false, false, highestLevels);
        collectItemSkills(player, inv.getLeggings(), EquipmentSlot.LEGS, false, false, highestLevels);
        collectItemSkills(player, inv.getBoots(), EquipmentSlot.FEET, false, false, highestLevels);

        // Passive inventory items (TALISMAN & PET)
        int maxMainPets = plugin.getConfig().getInt("pet-stats.max-active-in-main-inventory", -1);
        boolean allowDupMainPetId = plugin.getConfig().getBoolean("pet-stats.allow-duplicate-id-in-main-inventory", false);
        Set<String> mainPassiveIds = new HashSet<>();
        Set<String> seenMainPetIds = new HashSet<>();
        int activeMainPets = 0;

        for (ItemStack item : inv.getStorageContents()) {
            if (item == null || item.getType().isAir()) continue;
            String id = plugin.getItemPDCManager().getId(item);
            ItemType type = plugin.getItemPDCManager().getType(item);
            if (id == null || type == null || !type.isInventoryPassive()) continue;

            if (type == ItemType.PET) {
                String lowerId = id.toLowerCase(Locale.ROOT);
                if (!allowDupMainPetId && !seenMainPetIds.add(lowerId)) {
                    continue;
                }
                if (maxMainPets >= 0 && activeMainPets >= maxMainPets) {
                    continue;
                }
                activeMainPets++;
            }

            collectItemSkills(player, item, null, true, false, highestLevels);
            mainPassiveIds.add(id.toLowerCase(Locale.ROOT));
        }

        // Virtual Stats Inventories (TALISMAN & PET bags)
        var statsInvMgr = plugin.getStatsInventoryManager();
        if (statsInvMgr != null && statsInvMgr.isEnabled()) {
            boolean allowDupMain = statsInvMgr.isAllowDuplicateWithMainInventory();
            for (ItemStack vItem : statsInvMgr.getAllCachedItems(player.getUniqueId())) {
                if (vItem == null || vItem.getType().isAir()) continue;
                String vId = plugin.getItemPDCManager().getId(vItem);
                if (!allowDupMain && vId != null && mainPassiveIds.contains(vId.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                collectItemSkills(player, vItem, null, false, true, highestLevels);
            }
        }

        EnumMap<SkillTriggerType, Map<String, PlayerSkillIndex.ActiveSkillEntry>> byTrigger = new EnumMap<>(SkillTriggerType.class);
        for (var entry : highestLevels.entrySet()) {
            SkillDefinition def = skills.get(entry.getKey());
            if (def == null || !def.valid()) continue;
            int lvl = entry.getValue();
            for (var tb : def.triggers()) {
                byTrigger.computeIfAbsent(tb.type(), k -> new LinkedHashMap<>())
                        .put(entry.getKey(), new PlayerSkillIndex.ActiveSkillEntry(def.id(), lvl, tb.timerIntervalTicks()));
            }
        }
        playerIndex.updatePlayer(player.getUniqueId(), byTrigger, Collections.unmodifiableMap(highestLevels));
    }

    private void collectItemSkills(Player player, ItemStack item, EquipmentSlot slot, boolean passiveOnly, boolean allowVirtual, Map<String, Integer> out) {
        if (item == null || item.getType().isAir()) return;
        if (com.github.orenaidaucac.royItems.mechanics.ExpirationManager.isExpired(plugin.getItemPDCManager(), item)) return;
        String id = plugin.getItemPDCManager().getId(item);
        ItemType type = plugin.getItemPDCManager().getType(item);
        if (id == null || type == null) return;
        if (allowVirtual) {
            if (type != ItemType.TALISMAN && type != ItemType.PET) return;
        } else if (passiveOnly) {
            if (!type.isInventoryPassive()) return;
        } else {
            if (!type.isValidEquipmentSlot(slot, item.getType()) && type != ItemType.CONSUMABLE) return;
        }
        ItemDefinition def = plugin.getItemRegistry().get(type, id);
        if (def == null || def.getSkills().isEmpty()) return;
        if (plugin.getRequirementChecker() != null && !plugin.getRequirementChecker().canUse(player, def)) return;

        for (var sk : def.getSkills().entrySet()) {
            String key = sk.getKey().toLowerCase(Locale.ROOT);
            int lvl = sk.getValue();
            out.merge(key, lvl, Math::max);
        }
    }

    private void startTimerLoop() {
        if (timerTask != null) timerTask.cancel();
        timerTask = plugin.getPlatformScheduler().runGlobalTimerHandle(taskHandle -> {
            timerTickCounter += 5L;
            if (!config.enabled() || skills.isEmpty()) return;
            for (UUID uid : playerIndex.getPlayersWithTimer()) {
                Player p = Bukkit.getPlayer(uid);
                if (p == null || !p.isOnline()) continue;
                for (var entry : playerIndex.getSkillsForTrigger(uid, SkillTriggerType.ON_TIMER)) {
                    int interval = Math.max(5, entry.timerIntervalTicks());
                    if (timerTickCounter % interval == 0) {
                        SkillDefinition def = skills.get(entry.skillId().toLowerCase(Locale.ROOT));
                        if (def != null) {
                            plugin.getPlatformScheduler().runEntity(p, () -> executor.executeSkill(def,
                                    new SkillExecutionContext(p, entry.level(), p, p, p.getLocation(), 0.0, null, 1.0, 0, Set.of(def.id().toLowerCase(Locale.ROOT)))));
                        }
                    }
                }
            }
        }, 5L, 5L);
    }

    public static boolean isExampleDocFile(RecursiveYamlScanner.ScannedFile file) {
        if (file == null || file.path() == null || file.path().getFileName() == null) return false;
        return EXAMPLE_DOC_FILENAME.equalsIgnoreCase(file.path().getFileName().toString());
    }

    public void ensureExampleSkillDoc() {
        byte[] canonical = getCanonicalExampleDocBytes();
        if (canonical == null) return;
        Path customSkillsDir = new File(plugin.getDataFolder(), "custom-skills").toPath();
        boolean ok = ensureExampleSkillDoc(customSkillsDir, canonical, plugin.getLogger(),
                plugin.getMessageManager(), warnedExampleDocWriteFailure);
        if (!ok) {
            warnedExampleDocWriteFailure = true;
        } else {
            warnedExampleDocWriteFailure = false;
        }
    }

    /**
     * Ensures {@code custom-skills/_example-skill.yml} exists and matches the canonical SHA-256 hash.
     * Skips disk writes when unchanged; writes atomically via a temp file when missing or modified.
     *
     * @return {@code true} if up-to-date or successfully written, {@code false} on I/O failure.
     */
    public static boolean ensureExampleSkillDoc(
            Path customSkillsDir,
            byte[] canonicalBytes,
            java.util.logging.Logger logger,
            com.github.orenaidaucac.royItems.core.message.MessageManager messageManager,
            boolean alreadyWarned
    ) {
        if (customSkillsDir == null || canonicalBytes == null) return true;
        Path target = customSkillsDir.resolve(EXAMPLE_DOC_FILENAME);
        try {
            Files.createDirectories(customSkillsDir);
            byte[] expectedHash = sha256(canonicalBytes);
            if (Files.isRegularFile(target)) {
                byte[] existingHash = sha256(Files.readAllBytes(target));
                if (MessageDigest.isEqual(expectedHash, existingHash)) {
                    return true;
                }
            }
            Path tmp = Files.createTempFile(customSkillsDir, ".example-skill-", ".tmp");
            try {
                Files.write(tmp, canonicalBytes);
                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
            return true;
        } catch (Exception e) {
            if (!alreadyWarned && logger != null) {
                String msg = null;
                if (messageManager != null) {
                    msg = messageManager.getRawMessage("custom-skills-example-write-failed",
                            "[CustomSkills] Failed to write fixed documentation file '#path#': #reason#");
                }
                if (msg == null) {
                    msg = "[CustomSkills] Failed to write fixed documentation file '#path#': #reason#";
                }
                msg = msg.replace("#path#", target.toString())
                        .replace("#reason#", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                logger.warning(msg);
            }
            return false;
        }
    }

    private byte[] getCanonicalExampleDocBytes() {
        byte[] cached = cachedExampleDocBytes;
        if (cached != null) return cached;
        try (InputStream in = plugin.getResource(EXAMPLE_DOC_RESOURCE)) {
            if (in == null) return null;
            byte[] bytes = in.readAllBytes();
            cachedExampleDocBytes = bytes;
            return bytes;
        } catch (IOException e) {
            return null;
        }
    }

    private static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    private void saveResourceIfNotExists(String path) {
        File target = new File(plugin.getDataFolder(), path);
        if (!target.exists()) {
            try {
                if (target.getParentFile() != null) target.getParentFile().mkdirs();
                plugin.saveResource(path, false);
            } catch (Exception ignored) {}
        }
    }

    private static boolean checkClass(String fqcn) {
        try {
            Class.forName(fqcn);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    @Override
    public SkillDefinition getSkill(String id) {
        return id != null ? skills.get(id.toLowerCase(Locale.ROOT)) : null;
    }

    @Override
    public SkillConfig getConfig() {
        return config;
    }

    @Override
    public Collection<SkillDefinition> getAllSkills() {
        return Collections.unmodifiableCollection(skills.values());
    }

    public PlayerSkillIndex getPlayerIndex() { return playerIndex; }
    public SkillExecutor getExecutor() { return executor; }
    public SkillCooldownManager getCooldownManager() { return cooldownManager; }
    public SkillVariableStore getVariableStore() { return variableStore; }
}
