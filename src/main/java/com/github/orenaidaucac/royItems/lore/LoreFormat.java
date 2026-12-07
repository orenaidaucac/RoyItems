package com.github.orenaidaucac.royItems.lore;

import com.github.orenaidaucac.royItems.stat.StatModifier;
import com.github.orenaidaucac.royItems.stat.StatType;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.text.DecimalFormat;
import java.util.*;

/**
 * Encapsulates dynamic lore formatting rules, templates, and per-stat overrides.
 * Fully configurable without hardcoded text or symbols.
 */
public class LoreFormat {
    private String id;
    private List<String> format = new ArrayList<>();
    private String bar = "&8&m------------------------";

    // Stat formatting templates
    private String posStat = "&7#name#: &a+#value#";
    private String negStat = "&7#name#: &c-#value#";
    private String posPctStat = "&7#name#: &a+#value#%";
    private String negPctStat = "&7#name#: &c-#value#%";

    // Sockets formatting
    private String socketEmpty = "&8[&7◇&8] &7Empty Socket (%type%)";
    private String socketFilled = "&8[&a◆&8] &f%gem%";
    private boolean customSocketEmpty = false;
    private boolean customSocketFilled = false;

    public record GemStatDisplayConfig(
            boolean enabled,
            String flatFormat,
            String negativeFlatFormat,
            String percentFormat,
            String negativePercentFormat
    ) {
        public static GemStatDisplayConfig defaults() {
            return new GemStatDisplayConfig(
                    true,
                    "#base# &a(+#gem#)",
                    "#base# &c(-#gem#)",
                    "#base# &a(+#gem#%)",
                    "#base# &c(-#gem#%)"
            );
        }
    }

    // Requirements formatting
    private String reqLevel = "&cRequires Level: &f%level%";
    private String reqPermission = "&cRequires Permission: &f%permission%";
    private String reqClass = "&cClass: &f%class%";
    private String reqClassWithLevel = "&cClass: &f%class% (Lv.%level%)";
    private String reqAuraSkill = "&cAuraSkill: &f%skill% Lv.%level%";

    // Enchantments formatting
    private String enchantmentFormat = "&7%name% %level%";
    private String enchantmentCurseFormat = "&c%name% %level%";
    private String enchantmentSymbol = "";
    private String enchantmentLevelStyle = "ROMAN";
    private String enchantmentOrder = "VANILLA_FIRST";
    private Map<String, String> enchantmentCustomNames = new HashMap<>();

    // Durability formatting
    private String durabilityUnbreakable = "&aUnbreakable";
    private String durabilityFormat = "%current%/%max%";

    private final Map<String, StatDisplayConfig> customStats = new HashMap<>();

    public static class StatDisplayConfig {
        private final String name;
        private final String symbol;
        private final String positive;
        private final String negative;
        private final String percentagePositive;
        private final String percentageNegative;

        public StatDisplayConfig(String name, String symbol, String positive, String negative, String percentagePositive, String percentageNegative) {
            this.name = name;
            this.symbol = symbol != null ? symbol : "";
            this.positive = positive;
            this.negative = negative;
            this.percentagePositive = percentagePositive;
            this.percentageNegative = percentageNegative;
        }

        public StatDisplayConfig(String name, String positive, String negative, String percentagePositive, String percentageNegative) {
            this(name, "", positive, negative, percentagePositive, percentageNegative);
        }

        public String getName() { return name; }
        public String getSymbol() { return symbol; }
        public String getPositive() { return positive; }
        public String getNegative() { return negative; }
        public String getPercentagePositive() { return percentagePositive; }
        public String getPercentageNegative() { return percentageNegative; }
    }

    public LoreFormat() {}

    public LoreFormat(LoreFormat other) {
        if (other == null) return;
        this.id = other.id;
        this.format = other.format != null ? new ArrayList<>(other.format) : new ArrayList<>();
        this.bar = other.bar;
        this.posStat = other.posStat;
        this.negStat = other.negStat;
        this.posPctStat = other.posPctStat;
        this.negPctStat = other.negPctStat;
        this.reqLevel = other.reqLevel;
        this.reqPermission = other.reqPermission;
        this.reqClass = other.reqClass;
        this.reqClassWithLevel = other.reqClassWithLevel;
        this.reqAuraSkill = other.reqAuraSkill;
        this.enchantmentFormat = other.enchantmentFormat;
        this.enchantmentCurseFormat = other.enchantmentCurseFormat;
        this.enchantmentSymbol = other.enchantmentSymbol;
        this.enchantmentLevelStyle = other.enchantmentLevelStyle;
        this.enchantmentOrder = other.enchantmentOrder;
        this.enchantmentCustomNames = new HashMap<>(other.enchantmentCustomNames);
        this.durabilityUnbreakable = other.durabilityUnbreakable;
        this.durabilityFormat = other.durabilityFormat;
        this.socketEmpty = other.socketEmpty;
        this.socketFilled = other.socketFilled;
        this.customSocketEmpty = other.customSocketEmpty;
        this.customSocketFilled = other.customSocketFilled;
        this.skillDefaultFormat = other.skillDefaultFormat != null ? new ArrayList<>(other.skillDefaultFormat) : new ArrayList<>();
        for (Map.Entry<String, List<String>> e : other.customSkillFormats.entrySet()) {
            this.customSkillFormats.put(e.getKey(), new ArrayList<>(e.getValue()));
        }
        this.expirationActive = other.expirationActive;
        this.expirationExpired = other.expirationExpired;
        this.expirationPermanent = other.expirationPermanent;
        this.expirationUnitDay = other.expirationUnitDay;
        this.expirationUnitDays = other.expirationUnitDays;
        this.expirationUnitHour = other.expirationUnitHour;
        this.expirationUnitHours = other.expirationUnitHours;
        this.expirationUnitMinute = other.expirationUnitMinute;
        this.expirationUnitMinutes = other.expirationUnitMinutes;
        this.expirationUnitSecond = other.expirationUnitSecond;
        this.expirationUnitSeconds = other.expirationUnitSeconds;
        this.expirationUnitSeparator = other.expirationUnitSeparator;
        this.expirationMaxUnits = other.expirationMaxUnits;
        this.expirationShowZeroUnits = other.expirationShowZeroUnits;
        this.expirationDateFormat = other.expirationDateFormat;
        this.expirationTimezone = other.expirationTimezone;
        this.customStats.putAll(other.customStats);
    }

    public LoreFormat(String id, List<String> format, String bar, String posStat, String negStat, String posPctStat, String negPctStat) {
        this.id = id;
        this.format = format;
        this.bar = bar;
        this.posStat = posStat;
        this.negStat = negStat;
        this.posPctStat = posPctStat;
        this.negPctStat = negPctStat;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public List<String> getFormat() { return format; }
    public void setFormat(List<String> format) { this.format = format; }

    public String getBar() { return bar; }
    public void setBar(String bar) { this.bar = bar; }

    public String getPosStat() { return posStat; }
    public void setPosStat(String posStat) { this.posStat = posStat; }

    public String getNegStat() { return negStat; }
    public void setNegStat(String negStat) { this.negStat = negStat; }

    public String getPosPctStat() { return posPctStat; }
    public void setPosPctStat(String posPctStat) { this.posPctStat = posPctStat; }

    public String getNegPctStat() { return negPctStat; }
    public void setNegPctStat(String negPctStat) { this.negPctStat = negPctStat; }

    public String getSocketEmpty() { return socketEmpty; }
    public void setSocketEmpty(String socketEmpty) { this.socketEmpty = socketEmpty; }
    public boolean hasCustomSocketEmpty() { return customSocketEmpty; }

    public String getSocketFilled() { return socketFilled; }
    public void setSocketFilled(String socketFilled) { this.socketFilled = socketFilled; }
    public boolean hasCustomSocketFilled() { return customSocketFilled; }

    public String getReqLevel() { return reqLevel; }
    public void setReqLevel(String reqLevel) { this.reqLevel = reqLevel; }

    public String getReqPermission() { return reqPermission; }
    public void setReqPermission(String reqPermission) { this.reqPermission = reqPermission; }

    public String getReqClass() { return reqClass; }
    public void setReqClass(String reqClass) { this.reqClass = reqClass; }

    public String getReqClassWithLevel() { return reqClassWithLevel; }
    public void setReqClassWithLevel(String reqClassWithLevel) { this.reqClassWithLevel = reqClassWithLevel; }

    public String getReqAuraSkill() { return reqAuraSkill; }
    public void setReqAuraSkill(String reqAuraSkill) { this.reqAuraSkill = reqAuraSkill; }

    public String getEnchantmentFormat() { return enchantmentFormat; }
    public void setEnchantmentFormat(String enchantmentFormat) { this.enchantmentFormat = enchantmentFormat; }

    public String getEnchantmentCurseFormat() { return enchantmentCurseFormat; }
    public void setEnchantmentCurseFormat(String enchantmentCurseFormat) { this.enchantmentCurseFormat = enchantmentCurseFormat; }

    public String getEnchantmentSymbol() { return enchantmentSymbol; }
    public void setEnchantmentSymbol(String enchantmentSymbol) { this.enchantmentSymbol = enchantmentSymbol; }

    public String getEnchantmentLevelStyle() { return enchantmentLevelStyle; }
    public void setEnchantmentLevelStyle(String enchantmentLevelStyle) { this.enchantmentLevelStyle = enchantmentLevelStyle; }

    public String getEnchantmentOrder() { return enchantmentOrder; }
    public void setEnchantmentOrder(String enchantmentOrder) { this.enchantmentOrder = enchantmentOrder; }

    public Map<String, String> getEnchantmentCustomNames() { return enchantmentCustomNames; }
    public void setEnchantmentCustomNames(Map<String, String> enchantmentCustomNames) { this.enchantmentCustomNames = enchantmentCustomNames; }

    public String getDurabilityUnbreakable() { return durabilityUnbreakable; }
    public void setDurabilityUnbreakable(String durabilityUnbreakable) { this.durabilityUnbreakable = durabilityUnbreakable; }

    public String getDurabilityFormat() { return durabilityFormat; }
    public void setDurabilityFormat(String durabilityFormat) { this.durabilityFormat = durabilityFormat; }

    // Custom Skill format (default + per-skill overrides)
    private List<String> skillDefaultFormat = List.of("&6✦ &e#name# &7(Lv.#level#)", "&7  &8Chance: &f#chance#% &8| &8CD: &f#cooldown#s");
    private final Map<String, List<String>> customSkillFormats = new LinkedHashMap<>();

    public List<String> getSkillDefaultFormat() { return skillDefaultFormat; }
    public void setSkillDefaultFormat(List<String> lines) { this.skillDefaultFormat = lines != null ? new ArrayList<>(lines) : new ArrayList<>(); }
    public Map<String, List<String>> getCustomSkillFormats() { return customSkillFormats; }
    public List<String> getSkillFormatLines(String skillId) {
        if (skillId != null) {
            List<String> custom = customSkillFormats.get(skillId.toLowerCase());
            if (custom != null && !custom.isEmpty()) return custom;
        }
        return skillDefaultFormat;
    }

    // Expiration format (fully configurable, defaults match legacy behavior 1:1)
    private String expirationActive = "#time#";
    private String expirationExpired = "Expired";
    private String expirationPermanent = "";
    private String expirationUnitDay = "d";
    private String expirationUnitDays = "d";
    private String expirationUnitHour = "h";
    private String expirationUnitHours = "h";
    private String expirationUnitMinute = "m";
    private String expirationUnitMinutes = "m";
    private String expirationUnitSecond = "s";
    private String expirationUnitSeconds = "s";
    private String expirationUnitSeparator = " ";
    private int expirationMaxUnits = 2;
    private boolean expirationShowZeroUnits = true;
    private String expirationDateFormat = "yyyy-MM-dd HH:mm";
    private String expirationTimezone = "SERVER";

    public String getExpirationActive() { return expirationActive; }
    public void setExpirationActive(String expirationActive) { this.expirationActive = expirationActive != null ? expirationActive : "#time#"; }
    public String getExpirationExpired() { return expirationExpired; }
    public void setExpirationExpired(String expirationExpired) { this.expirationExpired = expirationExpired != null ? expirationExpired : "Expired"; }
    public String getExpirationPermanent() { return expirationPermanent; }
    public void setExpirationPermanent(String expirationPermanent) { this.expirationPermanent = expirationPermanent != null ? expirationPermanent : ""; }
    public String getExpirationUnitDay() { return expirationUnitDay; }
    public void setExpirationUnitDay(String v) { this.expirationUnitDay = v != null ? v : "d"; }
    public String getExpirationUnitDays() { return expirationUnitDays; }
    public void setExpirationUnitDays(String v) { this.expirationUnitDays = v != null ? v : "d"; }
    public String getExpirationUnitHour() { return expirationUnitHour; }
    public void setExpirationUnitHour(String v) { this.expirationUnitHour = v != null ? v : "h"; }
    public String getExpirationUnitHours() { return expirationUnitHours; }
    public void setExpirationUnitHours(String v) { this.expirationUnitHours = v != null ? v : "h"; }
    public String getExpirationUnitMinute() { return expirationUnitMinute; }
    public void setExpirationUnitMinute(String v) { this.expirationUnitMinute = v != null ? v : "m"; }
    public String getExpirationUnitMinutes() { return expirationUnitMinutes; }
    public void setExpirationUnitMinutes(String v) { this.expirationUnitMinutes = v != null ? v : "m"; }
    public String getExpirationUnitSecond() { return expirationUnitSecond; }
    public void setExpirationUnitSecond(String v) { this.expirationUnitSecond = v != null ? v : "s"; }
    public String getExpirationUnitSeconds() { return expirationUnitSeconds; }
    public void setExpirationUnitSeconds(String v) { this.expirationUnitSeconds = v != null ? v : "s"; }
    public String getExpirationUnitSeparator() { return expirationUnitSeparator; }
    public void setExpirationUnitSeparator(String v) { this.expirationUnitSeparator = v != null ? v : " "; }
    public int getExpirationMaxUnits() { return expirationMaxUnits; }
    public void setExpirationMaxUnits(int maxUnits) { this.expirationMaxUnits = Math.max(1, Math.min(4, maxUnits)); }
    public boolean isExpirationShowZeroUnits() { return expirationShowZeroUnits; }
    public void setExpirationShowZeroUnits(boolean showZeroUnits) { this.expirationShowZeroUnits = showZeroUnits; }
    public String getExpirationDateFormat() { return expirationDateFormat; }
    public void setExpirationDateFormat(String v) { this.expirationDateFormat = (v != null && !v.isBlank()) ? v : "yyyy-MM-dd HH:mm"; }
    public String getExpirationTimezone() { return expirationTimezone; }
    public void setExpirationTimezone(String v) { this.expirationTimezone = (v != null && !v.isBlank()) ? v : "SERVER"; }

    public void addCustomStat(String key, StatDisplayConfig cfg) {
        if (key != null && cfg != null) {
            customStats.put(key.toLowerCase().replace('_', '-'), cfg);
        }
    }

    public StatDisplayConfig getCustomStat(String key) {
        if (key == null || key.isEmpty()) return null;

        Set<String> candidates = new LinkedHashSet<>();
        String normalized = key.toLowerCase().replace('_', '-').trim();
        candidates.add(normalized);
        candidates.add(normalized.replace('.', '-'));
        candidates.add(normalized.replace('-', '.'));
        candidates.add(key.toLowerCase().trim());

        // Prefix variations: vanilla-, generic., player.
        for (String c : new ArrayList<>(candidates)) {
            if (c.startsWith("vanilla-")) {
                candidates.add(c.substring("vanilla-".length()));
            } else {
                candidates.add("vanilla-" + c);
            }
            if (c.startsWith("generic.")) {
                candidates.add(c.substring("generic.".length()));
            } else if (c.startsWith("generic-")) {
                candidates.add(c.substring("generic-".length()));
            } else {
                candidates.add("generic." + c);
                candidates.add("generic-" + c);
            }
            if (c.startsWith("player.")) {
                candidates.add(c.substring("player.".length()));
            } else if (c.startsWith("player-")) {
                candidates.add(c.substring("player-".length()));
            }
        }

        // Mapped StatType
        StatType statType = StatType.fromKey(normalized);
        if (statType != null) {
            candidates.add(statType.getKey().toLowerCase());
            if (statType.getVanillaAttributeKey() != null) {
                String vk = statType.getVanillaAttributeKey().toLowerCase().replace('_', '-');
                candidates.add(vk);
                candidates.add("generic." + vk);
                candidates.add("generic-" + vk);
                candidates.add("vanilla-" + vk);
            }
        }

        // Direct lookup without recursion
        for (String candidate : candidates) {
            StatDisplayConfig cfg = customStats.get(candidate);
            if (cfg != null) {
                return cfg;
            }
        }

        return null;
    }

    public Map<String, StatDisplayConfig> getCustomStats() {
        return Collections.unmodifiableMap(customStats);
    }

    /**
     * Formats an entire stat line (e.g. for #stats# or a standalone #attack-damage#).
     */
    public String formatStatLine(String statKey, String defaultDisplayName, StatModifier mod, DecimalFormat df) {
        if (mod == null || mod.isEmpty()) return null;

        String key = statKey != null ? statKey.toLowerCase().replace('_', '-') : "";
        StatDisplayConfig custom = getCustomStat(key);

        String name = (custom != null && custom.getName() != null && !custom.getName().isEmpty())
                ? custom.getName()
                : (defaultDisplayName != null && !defaultDisplayName.isEmpty() ? defaultDisplayName : statKey);

        String symbol = (custom != null && custom.getSymbol() != null) ? custom.getSymbol() : "";

        boolean hasFlat = Math.abs(mod.getFlat()) > 0.00001;
        boolean hasPct = Math.abs(mod.getPercent()) > 0.00001;

        if (hasFlat && !hasPct) {
            double val = mod.getFlat();
            String tpl;
            if (val >= 0) {
                tpl = (custom != null && custom.getPositive() != null) ? custom.getPositive() : posStat;
            } else {
                if (custom != null && custom.getNegative() != null) {
                    tpl = custom.getNegative();
                } else if (custom != null && custom.getPositive() != null) {
                    tpl = adaptToNegative(custom.getPositive());
                } else {
                    tpl = negStat;
                }
            }
            return applyStatPlaceholders(tpl, statKey, name, symbol, df.format(Math.abs(val)), val);
        } else if (!hasFlat && hasPct) {
            double pctVal = mod.getPercentValue();
            String tpl;
            if (pctVal >= 0) {
                if (custom != null && custom.getPercentagePositive() != null) {
                    tpl = custom.getPercentagePositive();
                } else if (custom != null && custom.getPositive() != null) {
                    tpl = adaptToPercentage(custom.getPositive());
                } else {
                    tpl = posPctStat;
                }
            } else {
                if (custom != null && custom.getPercentageNegative() != null) {
                    tpl = custom.getPercentageNegative();
                } else if (custom != null && custom.getNegative() != null) {
                    tpl = adaptToPercentage(custom.getNegative());
                } else if (custom != null && custom.getPositive() != null) {
                    tpl = adaptToNegative(adaptToPercentage(custom.getPositive()));
                } else {
                    tpl = negPctStat;
                }
            }
            return applyStatPlaceholders(tpl, statKey, name, symbol, df.format(Math.abs(pctVal)), pctVal);
        } else {
            // Both flat and percent present: e.g. +10 (+5%)
            double val = mod.getFlat();
            double pctVal = mod.getPercentValue();
            String tpl = (val >= 0)
                    ? (custom != null && custom.getPositive() != null ? custom.getPositive() : posStat)
                    : (custom != null && custom.getNegative() != null ? custom.getNegative() : (custom != null && custom.getPositive() != null ? adaptToNegative(custom.getPositive()) : negStat));
            String combinedVal = df.format(Math.abs(val)) + " (" + (pctVal >= 0 ? "+" : "") + df.format(pctVal) + "%)";
            return applyStatPlaceholders(tpl, statKey, name, symbol, combinedVal, val);
        }
    }

    /**
     * Formats just the raw stat value with % if percentage (e.g. "15", "20%", "0.5%").
     */
    public String formatStatValue(StatModifier mod, DecimalFormat df) {
        return formatStatValue(null, mod, df);
    }

    public String formatStatLineWithGem(String statKey,
                                        String defaultDisplayName,
                                        StatModifier baseMod,
                                        StatModifier gemMod,
                                        DecimalFormat df,
                                        GemStatDisplayConfig gemDisplay) {
        if (gemMod == null || gemMod.isEmpty() || gemDisplay == null || !gemDisplay.enabled()) {
            return formatStatLine(statKey, defaultDisplayName, baseMod, df);
        }
        String formattedCombined = formatStatValueWithGem(statKey, baseMod, gemMod, df, gemDisplay);
        if (formattedCombined == null) {
            return formatStatLine(statKey, defaultDisplayName, baseMod, df);
        }
        StatDisplayConfig custom = customStats.get(statKey.toLowerCase());
        String name = (custom != null && custom.getName() != null) ? custom.getName() : defaultDisplayName;
        String symbol = (custom != null) ? custom.getSymbol() : "";

        boolean hasFlat = Math.abs(baseMod.getFlat()) > 0.00001;
        boolean hasPct = Math.abs(baseMod.getPercent()) > 0.00001;
        String tpl;
        if (hasFlat || !hasPct) {
            double val = baseMod.getFlat();
            if (val >= 0) {
                tpl = (custom != null && custom.getPositive() != null) ? custom.getPositive() : posStat;
            } else {
                tpl = (custom != null && custom.getNegative() != null) ? custom.getNegative()
                        : (custom != null && custom.getPositive() != null ? adaptToNegative(custom.getPositive()) : negStat);
            }
            // If percent-only on base? handled below
            if (!hasFlat && hasPct) {
                tpl = posPctStat;
            }
            if (hasPct && !hasFlat) {
                // fallthrough handled in hasPct branch
            }
            return applyStatPlaceholders(tpl, statKey, name, symbol, formattedCombined, val);
        } else {
            double pctVal = baseMod.getPercentValue();
            if (pctVal >= 0) {
                if (custom != null && custom.getPercentagePositive() != null) tpl = custom.getPercentagePositive();
                else if (custom != null && custom.getPositive() != null) tpl = adaptToPercentage(custom.getPositive());
                else tpl = posPctStat;
            } else {
                if (custom != null && custom.getPercentageNegative() != null) tpl = custom.getPercentageNegative();
                else if (custom != null && custom.getNegative() != null) tpl = adaptToPercentage(custom.getNegative());
                else if (custom != null && custom.getPositive() != null) tpl = adaptToNegative(adaptToPercentage(custom.getPositive()));
                else tpl = negPctStat;
            }
            // Remove trailing % from template if formattedCombined already has %
            String rendered = applyStatPlaceholders(tpl, statKey, name, symbol, formattedCombined, pctVal);
            return rendered.replace("%%", "%");
        }
    }

    public String formatStatValueWithGem(String key,
                                         StatModifier baseMod,
                                         StatModifier gemMod,
                                         DecimalFormat df,
                                         GemStatDisplayConfig gemDisplay) {
        if (baseMod == null || baseMod.isEmpty()) return null;
        if (gemMod == null || gemMod.isEmpty() || gemDisplay == null || !gemDisplay.enabled()) {
            return formatStatValue(key, baseMod, df);
        }
        boolean hasFlat = Math.abs(baseMod.getFlat()) > 0.00001;
        boolean hasPct = Math.abs(baseMod.getPercent()) > 0.00001;
        boolean gemHasFlat = Math.abs(gemMod.getFlat()) > 0.00001;
        boolean gemHasPct = Math.abs(gemMod.getPercent()) > 0.00001;

        if (hasFlat && gemHasFlat) {
            String baseStr = df.format(Math.abs(baseMod.getFlat()));
            double gemVal = gemMod.getFlat();
            String gemStr = df.format(Math.abs(gemVal));
            String totalStr = df.format(Math.abs(baseMod.getFlat() + gemVal));
            String fmt = gemVal >= 0 ? gemDisplay.flatFormat() : gemDisplay.negativeFlatFormat();
            return fmt.replace("#base#", baseStr).replace("#gem#", gemStr).replace("#total#", totalStr);
        }
        if (hasPct && gemHasPct) {
            String baseStr = df.format(Math.abs(baseMod.getPercentValue())) + "%";
            double gemPct = gemMod.getPercentValue();
            String gemStr = df.format(Math.abs(gemPct));
            String totalStr = df.format(Math.abs(baseMod.getPercentValue() + gemPct)) + "%";
            String fmt = gemPct >= 0 ? gemDisplay.percentFormat() : gemDisplay.negativePercentFormat();
            return fmt.replace("#base#", baseStr).replace("#gem#", gemStr).replace("#total#", totalStr);
        }
        return formatStatValue(key, baseMod, df);
    }

    public String formatStatValue(String key, StatModifier mod, DecimalFormat df) {
        if (mod == null || mod.isEmpty()) return null;

        if (key != null && (key.equalsIgnoreCase("mine-radius") || key.equalsIgnoreCase("mine_radius") || key.equalsIgnoreCase("mineradius"))) {
            return StatType.formatMineArea(mod.getFlat());
        }

        boolean hasFlat = Math.abs(mod.getFlat()) > 0.00001;
        boolean hasPct = Math.abs(mod.getPercent()) > 0.00001;

        if (hasFlat && !hasPct) {
            return df.format(mod.getFlat());
        } else if (!hasFlat && hasPct) {
            return df.format(mod.getPercentValue()) + "%";
        } else {
            double pctVal = mod.getPercentValue();
            return df.format(mod.getFlat()) + " (" + (pctVal >= 0 ? "+" : "") + df.format(pctVal) + "%)";
        }
    }

    public static String applyStatPlaceholders(String template, String key, String name, String symbol, String formattedVal, double rawVal) {
        if (template == null) return "";
        String s = template;

        String areaStr = StatType.formatMineArea(rawVal);
        int radiusVal = StatType.getMineRadiusBlocks(rawVal);
        String finalVal = formattedVal;
        if (key != null && (key.equalsIgnoreCase("mine-radius") || key.equalsIgnoreCase("mine_radius") || key.equalsIgnoreCase("mineradius"))) {
            finalVal = areaStr;
        }

        if (symbol == null || symbol.isEmpty()) {
            s = s.replace("%symbol% ", "").replace("#symbol# ", "").replace("%symbol%", "").replace("#symbol#", "");
        } else {
            s = s.replace("%symbol%", symbol).replace("#symbol#", symbol);
        }

        s = s.replace("%name%", name != null ? name : "")
                .replace("#name#", name != null ? name : "")
                .replace("%value%", finalVal)
                .replace("#value#", finalVal)
                .replace("%area%", areaStr)
                .replace("#area#", areaStr)
                .replace("%radius%", String.valueOf(radiusVal))
                .replace("#radius#", String.valueOf(radiusVal))
                .replace("%raw-value%", String.valueOf(rawVal))
                .replace("#raw-value#", String.valueOf(rawVal))
                .replace("%key%", key != null ? key : "")
                .replace("#key#", key != null ? key : "");

        return s;
    }

    private static String adaptToPercentage(String tpl) {
        if (tpl == null) return null;
        if (tpl.contains("%value%%") || tpl.contains("#value#%") || tpl.contains("%")) {
            return tpl;
        }
        return tpl.replace("%value%", "%value%%").replace("#value#", "#value#%");
    }

    private static String adaptToNegative(String tpl) {
        if (tpl == null) return null;
        return tpl.replace("+%value%", "-%value%").replace("+#value#", "-#value#")
                .replace("+ %value%", "- %value%").replace("+ #value#", "- #value#");
    }

    public static LoreFormat fromConfig(String id, FileConfiguration config) {
        return fromConfig(id, config, null);
    }

    public static LoreFormat fromConfig(String id, FileConfiguration config, LoreFormat defaults) {
        LoreFormat lf = (defaults != null) ? new LoreFormat(defaults) : new LoreFormat();
        lf.setId(id);
        if (config == null) {
            return lf;
        }

        if (config.contains("format")) {
            lf.setFormat(config.getStringList("format"));
        }
        if (config.contains("bar")) {
            lf.setBar(config.getString("bar", "&8&m------------------------"));
        }

        ConfigurationSection statSec = config.getConfigurationSection("stat-format");
        if (statSec != null) {
            lf.setPosStat(statSec.getString("positive", statSec.getString("format", statSec.getString("positive-format", lf.getPosStat()))));
            lf.setNegStat(statSec.getString("negative", statSec.getString("negative-format", lf.getNegStat())));
            lf.setPosPctStat(statSec.getString("percentage-positive", statSec.getString("percent-format", statSec.getString("percentage-format", statSec.getString("percent-positive", lf.getPosPctStat())))));
            lf.setNegPctStat(statSec.getString("percentage-negative", statSec.getString("percent-negative-format", statSec.getString("percent-negative", lf.getNegPctStat()))));

            // Parse custom overrides under stat-format.custom
            ConfigurationSection customSec = statSec.getConfigurationSection("custom");
            if (customSec != null) {
                parseCustomStatsSection(lf, customSec);
            }

            // Also parse direct keys under stat-format (e.g. stat-format.attack-damage)
            for (String key : statSec.getKeys(false)) {
                if (key.equalsIgnoreCase("positive") || key.equalsIgnoreCase("negative")
                        || key.equalsIgnoreCase("percentage-positive") || key.equalsIgnoreCase("percentage-negative")
                        || key.equalsIgnoreCase("format") || key.equalsIgnoreCase("positive-format")
                        || key.equalsIgnoreCase("negative-format") || key.equalsIgnoreCase("percent-format")
                        || key.equalsIgnoreCase("percentage-format") || key.equalsIgnoreCase("percent-negative-format")
                        || key.equalsIgnoreCase("percent-negative") || key.equalsIgnoreCase("percent-positive")
                        || key.equalsIgnoreCase("custom")) {
                    continue;
                }
                if (statSec.isConfigurationSection(key)) {
                    parseStatConfigSection(lf, key, statSec.getConfigurationSection(key));
                } else if (statSec.isString(key)) {
                    parseStatConfigString(lf, key, statSec.getString(key));
                }
            }
        }

        // Parse root 'stats:' section if present
        ConfigurationSection rootCustomSec = config.getConfigurationSection("stats");
        if (rootCustomSec != null) {
            parseCustomStatsSection(lf, rootCustomSec);
        }

        // Sockets format
        ConfigurationSection socketSec = config.getConfigurationSection("sockets-format");
        if (socketSec != null) {
            if (socketSec.contains("empty")) {
                lf.setSocketEmpty(socketSec.getString("empty", lf.getSocketEmpty()));
                lf.customSocketEmpty = true;
            }
            if (socketSec.contains("filled")) {
                lf.setSocketFilled(socketSec.getString("filled", lf.getSocketFilled()));
                lf.customSocketFilled = true;
            }
        }

        // Requirements format
        ConfigurationSection reqSec = config.getConfigurationSection("requirements-format");
        if (reqSec != null) {
            lf.setReqLevel(reqSec.getString("level", lf.getReqLevel()));
            lf.setReqPermission(reqSec.getString("permission", lf.getReqPermission()));
            lf.setReqClass(reqSec.getString("class", lf.getReqClass()));
            lf.setReqClassWithLevel(reqSec.getString("class-with-level", lf.getReqClassWithLevel()));
            lf.setReqAuraSkill(reqSec.getString("auraskill", lf.getReqAuraSkill()));
        }

        // Enchantments format: check enchantments-format, enchantment-format, enchantments
        ConfigurationSection enchSec = config.getConfigurationSection("enchantments-format");
        if (enchSec == null) {
            enchSec = config.getConfigurationSection("enchantment-format");
        }
        if (enchSec == null) {
            enchSec = config.getConfigurationSection("enchantments");
        }
        if (enchSec != null) {
            String fmt = enchSec.getString("format");
            if (fmt == null) fmt = enchSec.getString("default-format");
            if (fmt != null && !fmt.isBlank()) {
                lf.setEnchantmentFormat(fmt);
            }
            if (enchSec.contains("curse-format")) {
                lf.setEnchantmentCurseFormat(enchSec.getString("curse-format"));
            }
            if (enchSec.contains("symbol")) {
                lf.setEnchantmentSymbol(enchSec.getString("symbol"));
            }
            if (enchSec.contains("level-style")) {
                lf.setEnchantmentLevelStyle(enchSec.getString("level-style"));
            }
            if (enchSec.contains("order")) {
                lf.setEnchantmentOrder(enchSec.getString("order"));
            }

            ConfigurationSection customNamesSec = enchSec.getConfigurationSection("custom-names");
            if (customNamesSec != null) {
                Map<String, String> customNames = new HashMap<>(lf.getEnchantmentCustomNames());
                for (String key : customNamesSec.getKeys(false)) {
                    customNames.put(key.toLowerCase().replace('-', '_'), customNamesSec.getString(key));
                }
                lf.setEnchantmentCustomNames(customNames);
            }
        }

        // Durability format
        ConfigurationSection durSec = config.getConfigurationSection("durability-format");
        if (durSec != null) {
            lf.setDurabilityUnbreakable(durSec.getString("unbreakable", "&aUnbreakable"));
            lf.setDurabilityFormat(durSec.getString("format", "%current%/%max%"));
        }

        // Skill format (matches stat-format structure: default + per-skill overrides)
        ConfigurationSection skillFmtSec = config.getConfigurationSection("skill-format");
        if (skillFmtSec != null) {
            if (skillFmtSec.isList("default")) {
                lf.setSkillDefaultFormat(skillFmtSec.getStringList("default"));
            } else if (skillFmtSec.isString("default")) {
                lf.setSkillDefaultFormat(List.of(skillFmtSec.getString("default")));
            }
            ConfigurationSection customSkSec = skillFmtSec.getConfigurationSection("custom");
            if (customSkSec != null) {
                for (String sKey : customSkSec.getKeys(false)) {
                    List<String> lines = customSkSec.isList(sKey) ? customSkSec.getStringList(sKey)
                            : (customSkSec.isString(sKey) ? List.of(customSkSec.getString(sKey)) : List.of());
                    if (!lines.isEmpty()) lf.getCustomSkillFormats().put(sKey.toLowerCase(), lines);
                }
            }
            for (String sKey : skillFmtSec.getKeys(false)) {
                if ("default".equalsIgnoreCase(sKey) || "custom".equalsIgnoreCase(sKey)) continue;
                List<String> lines = skillFmtSec.isList(sKey) ? skillFmtSec.getStringList(sKey)
                        : (skillFmtSec.isString(sKey) ? List.of(skillFmtSec.getString(sKey)) : List.of());
                if (!lines.isEmpty()) lf.getCustomSkillFormats().put(sKey.toLowerCase(), lines);
            }
            warnIfRuntimePlaceholdersInSkillFormat(id, lf);
        }

        // Expiration format
        ConfigurationSection expSec = config.getConfigurationSection("expiration-format");
        if (expSec != null) {
            if (expSec.contains("active")) lf.setExpirationActive(readMultilineOrString(expSec, "active", "#time#"));
            if (expSec.contains("expired")) lf.setExpirationExpired(readMultilineOrString(expSec, "expired", "Expired"));
            if (expSec.contains("permanent")) lf.setExpirationPermanent(readMultilineOrString(expSec, "permanent", ""));
            ConfigurationSection unitsSec = expSec.getConfigurationSection("units");
            if (unitsSec != null) {
                if (unitsSec.contains("day")) lf.setExpirationUnitDay(unitsSec.getString("day", "d"));
                if (unitsSec.contains("days")) lf.setExpirationUnitDays(unitsSec.getString("days", lf.getExpirationUnitDay()));
                if (unitsSec.contains("hour")) lf.setExpirationUnitHour(unitsSec.getString("hour", "h"));
                if (unitsSec.contains("hours")) lf.setExpirationUnitHours(unitsSec.getString("hours", lf.getExpirationUnitHour()));
                if (unitsSec.contains("minute")) lf.setExpirationUnitMinute(unitsSec.getString("minute", "m"));
                if (unitsSec.contains("minutes")) lf.setExpirationUnitMinutes(unitsSec.getString("minutes", lf.getExpirationUnitMinute()));
                if (unitsSec.contains("second")) lf.setExpirationUnitSecond(unitsSec.getString("second", "s"));
                if (unitsSec.contains("seconds")) lf.setExpirationUnitSeconds(unitsSec.getString("seconds", lf.getExpirationUnitSecond()));
            }
            if (expSec.contains("unit-separator")) lf.setExpirationUnitSeparator(expSec.getString("unit-separator", " "));
            if (expSec.contains("max-units")) lf.setExpirationMaxUnits(expSec.getInt("max-units", 2));
            if (expSec.contains("show-zero-units")) lf.setExpirationShowZeroUnits(expSec.getBoolean("show-zero-units", true));
            if (expSec.contains("date-format")) lf.setExpirationDateFormat(expSec.getString("date-format", "yyyy-MM-dd HH:mm"));
            if (expSec.contains("timezone")) lf.setExpirationTimezone(expSec.getString("timezone", "SERVER"));
        }

        return lf;
    }

    private static String readMultilineOrString(ConfigurationSection sec, String key, String def) {
        if (sec.isList(key)) {
            return String.join("\n", sec.getStringList(key));
        }
        return sec.getString(key, def);
    }

    private static void warnIfRuntimePlaceholdersInSkillFormat(String formatId, LoreFormat lf) {
        List<String> allLines = new ArrayList<>(lf.getSkillDefaultFormat());
        for (List<String> customLines : lf.getCustomSkillFormats().values()) {
            allLines.addAll(customLines);
        }
        for (String line : allLines) {
            if (line == null) continue;
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.contains("#damage#") || lower.contains("#health#") || lower.contains("#max-health#")
                    || lower.contains("#self-health#") || lower.contains("#self-max-health#")
                    || lower.contains("#target-health#") || lower.contains("#target-max-health#")) {
                if (org.bukkit.Bukkit.getServer() != null) {
                    org.bukkit.Bukkit.getLogger().warning("[RoyItems] lore-format '" + formatId
                            + "' uses runtime-only placeholders (#damage#/#health#/#max-health#) inside skill-format; "
                            + "static item lore will safely fall back to 0.");
                }
                break;
            }
        }
    }

    private static void parseStatConfigSection(LoreFormat lf, String key, ConfigurationSection s) {
        if (s == null) return;
        String name = s.getString("display-name", s.getString("name", s.getString("display_name", s.getString("display", s.getString("title", null)))));
        String symbol = s.getString("symbol", "");

        String pos = s.getString("format", s.getString("positive", s.getString("positive-format", s.getString("pos", null))));
        String neg = s.getString("negative", s.getString("negative-format", s.getString("neg", null)));

        String posPct = s.getString("percent-format", s.getString("percentage-format", s.getString("percentage-positive", s.getString("percent-positive", s.getString("percentage", null)))));
        String negPct = s.getString("percent-negative-format", s.getString("percentage-negative", s.getString("percent-negative", s.getString("percentage-neg", null))));

        lf.addCustomStat(key, new StatDisplayConfig(name, symbol, pos, neg, posPct, negPct));
    }

    private static void parseStatConfigString(LoreFormat lf, String key, String val) {
        lf.addCustomStat(key, new StatDisplayConfig(null, "", val, val, val, val));
    }

    private static void parseCustomStatsSection(LoreFormat lf, ConfigurationSection sec) {
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            if (sec.isConfigurationSection(key)) {
                parseStatConfigSection(lf, key, sec.getConfigurationSection(key));
            } else if (sec.isString(key)) {
                parseStatConfigString(lf, key, sec.getString(key));
            }
        }
    }
}
