package com.github.orenaidaucac.royItems.skill.parser;

import com.github.orenaidaucac.royItems.skill.math.CompiledExpression;
import com.github.orenaidaucac.royItems.skill.model.*;

import java.util.*;

/**
 * Single-pass parser for MythicMobs-style effect lines, targeters, and conditions.
 * Runs only at load/reload time; zero parsing occurs on the hot execution path.
 */
public final class SkillLineParser {

    private static final Map<String, String> PARAM_ALIASES = Map.ofEntries(
            Map.entry("a", "amount"),
            Map.entry("amt", "amount"),
            Map.entry("t", "type"),
            Map.entry("d", "duration"),
            Map.entry("dur", "duration"),
            Map.entry("l", "level"),
            Map.entry("lvl", "level"),
            Map.entry("m", "message"),
            Map.entry("msg", "message"),
            Map.entry("s", "skill"),
            Map.entry("cd", "cooldown"),
            Map.entry("r", "radius"),
            Map.entry("rad", "radius"),
            Map.entry("repeati", "repeatinterval"),
            Map.entry("targeti", "targetinterval"),
            Map.entry("powersplit", "splitpower"),
            Map.entry("powersplitbetweentargets", "splitpower"),
            Map.entry("sortby", "sort"),
            Map.entry("stuti", "skiptargetsuptoindex"),
            Map.entry("fb", "fallback"),
            Map.entry("i", "ignore"),
            Map.entry("p", "particle"),
            Map.entry("c", "count"),
            Map.entry("v", "volume"),
            Map.entry("pi", "pitch"),
            Map.entry("pk", "pitch"),
            Map.entry("y", "yaw"),
            Map.entry("xo", "xoffset"),
            Map.entry("yo", "yoffset"),
            Map.entry("zo", "zoffset")
    );

    private static final Set<String> NUMERIC_PARAM_KEYS = Set.of(
            "amount", "duration", "level", "cooldown", "delay", "repeat",
            "repeatinterval", "targetinterval", "power", "radius", "speed",
            "volume", "pitch", "count", "spread", "hspread", "vspread",
            "x", "y", "z", "xoffset", "yoffset", "zoffset", "yaw",
            "height", "points", "interval", "ticks", "velocity", "forward",
            "upward", "side", "angle", "damage", "heal", "shield", "food",
            "saturation", "ticksperstep", "maxrange", "hitradius", "size"
    );

    private SkillLineParser() {}

    public static EffectLineSpec parseEffectLine(int lineNumber, String rawLine, SkillConfig config) {
        if (rawLine == null || rawLine.isBlank()) {
            throw new IllegalArgumentException("Empty effect line");
        }
        String s = rawLine.trim();
        if (s.startsWith("-")) {
            s = s.substring(1).trim();
        }

        // 1. Mechanic name (up to '{' or whitespace)
        int braceStart = findTopLevel(s, '{', 0);
        int spaceIdx = findTopLevelWhitespace(s, 0);

        String mechanic;
        int cursor;
        Map<String, String> params = new LinkedHashMap<>();

        if (braceStart >= 0 && (spaceIdx < 0 || braceStart < spaceIdx)) {
            mechanic = s.substring(0, braceStart).trim().toLowerCase(Locale.ROOT);
            int braceEnd = findMatching(s, braceStart, '{', '}');
            if (braceEnd < 0) {
                throw new IllegalArgumentException("Unclosed '{' in mechanic parameters");
            }
            parseKeyValues(s.substring(braceStart + 1, braceEnd), params);
            cursor = braceEnd + 1;
        } else if (spaceIdx >= 0) {
            mechanic = s.substring(0, spaceIdx).trim().toLowerCase(Locale.ROOT);
            cursor = spaceIdx + 1;
            // Check shorthand: e.g. "delay 20" or "skill MySkill"
            String restAfterSpace = s.substring(cursor).trim();
            if (!restAfterSpace.isEmpty() && !restAfterSpace.startsWith("@") && !restAfterSpace.startsWith("?")) {
                int nextTokEnd = findTopLevelWhitespace(restAfterSpace, 0);
                String val = nextTokEnd < 0 ? restAfterSpace : restAfterSpace.substring(0, nextTokEnd);
                if ("delay".equals(mechanic) || "wait".equals(mechanic)) {
                    params.put("ticks", val);
                    cursor += (nextTokEnd < 0 ? restAfterSpace.length() : nextTokEnd);
                } else if ("skill".equals(mechanic) || "sudoskill".equals(mechanic)) {
                    params.put("skill", val);
                    cursor += (nextTokEnd < 0 ? restAfterSpace.length() : nextTokEnd);
                }
            }
        } else {
            mechanic = s.trim().toLowerCase(Locale.ROOT);
            cursor = s.length();
        }

        if (mechanic.isEmpty()) {
            throw new IllegalArgumentException("Missing mechanic name");
        }

        // 2. Optional Targeter (@...) & Inline Conditions (?...)
        TargeterSpec targeter = TargeterSpec.DEFAULT_TARGET;
        List<ConditionSpec> inlineConds = new ArrayList<>();

        while (cursor < s.length()) {
            while (cursor < s.length() && Character.isWhitespace(s.charAt(cursor))) cursor++;
            if (cursor >= s.length()) break;

            char c = s.charAt(cursor);
            if (c == '@') {
                int tokenEnd = findTargeterEnd(s, cursor);
                targeter = parseTargeter(s.substring(cursor, tokenEnd));
                cursor = tokenEnd;
            } else if (c == '?') {
                int tokenEnd = findInlineConditionEnd(s, cursor);
                inlineConds.add(parseInlineCondition(s.substring(cursor, tokenEnd)));
                cursor = tokenEnd;
            } else {
                throw new IllegalArgumentException("Unexpected token '" + s.substring(cursor) + "' in effect line");
            }
        }

        // 3. Extract universal mechanic attributes & pre-compile numeric formulas
        Map<String, CompiledExpression> compiledNumeric = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String k = entry.getKey();
            String v = entry.getValue();
            if (NUMERIC_PARAM_KEYS.contains(k) || looksLikeFormula(v)) {
                try {
                    compiledNumeric.put(k, CompiledExpression.compile(v));
                } catch (IllegalArgumentException ex) {
                    // Only fail strictly if this key is explicitly numeric and not a string message/command
                    if (NUMERIC_PARAM_KEYS.contains(k)) {
                        throw new IllegalArgumentException("Invalid formula for '" + k + "=" + v + "': " + ex.getMessage());
                    }
                }
            }
        }

        CompiledExpression cooldownExpr = compiledNumeric.get("cooldown");
        int delayTicks = params.containsKey("delay") ? (int) Math.max(0, Math.round(compiledNumeric.get("delay").evaluate(1))) : 0;
        int rawRepeat = params.containsKey("repeat") ? (int) Math.max(0, Math.round(compiledNumeric.get("repeat").evaluate(1))) : 0;
        int repeat = Math.min(rawRepeat, config.maxRepeat());
        int rawRepeatI = params.containsKey("repeatinterval") ? (int) Math.max(0, Math.round(compiledNumeric.get("repeatinterval").evaluate(1))) : 0;
        int repeatInterval = repeat > 0 && rawRepeatI > 0 ? Math.max(config.minRepeatIntervalTicks(), rawRepeatI) : rawRepeatI;
        int targetInterval = params.containsKey("targetinterval") ? (int) Math.max(0, Math.round(compiledNumeric.get("targetinterval").evaluate(1))) : 0;
        CompiledExpression powerExpr = compiledNumeric.getOrDefault("power", CompiledExpression.constant(1.0));
        boolean splitPower = Boolean.parseBoolean(params.getOrDefault("splitpower", "false"));

        return new EffectLineSpec(
                lineNumber, rawLine, mechanic, Collections.unmodifiableMap(params),
                Collections.unmodifiableMap(compiledNumeric), targeter, List.copyOf(inlineConds),
                cooldownExpr, delayTicks, repeat, repeatInterval, targetInterval, powerExpr, splitPower
        );
    }

    public static TargeterSpec parseTargeter(String raw) {
        String s = raw.trim();
        if (!s.startsWith("@")) {
            throw new IllegalArgumentException("Targeter must start with '@': " + raw);
        }
        s = s.substring(1);
        int braceStart = s.indexOf('{');
        String type;
        Map<String, String> params = new LinkedHashMap<>();
        if (braceStart >= 0) {
            type = s.substring(0, braceStart).trim().toLowerCase(Locale.ROOT);
            int braceEnd = findMatching(s, braceStart, '{', '}');
            if (braceEnd < 0) {
                throw new IllegalArgumentException("Unclosed '{' in targeter @" + type);
            }
            parseKeyValues(s.substring(braceStart + 1, braceEnd), params);
        } else {
            type = s.trim().toLowerCase(Locale.ROOT);
        }

        Set<String> targetFilters = parseFilterSet(params.get("target"));
        Set<String> ignoreFilters = parseFilterSet(params.get("ignore"));
        TargeterSpec.SortMode sort = TargeterSpec.SortMode.fromString(params.get("sort"));
        int skip = parseIntSafe(params.get("skiptargetsuptoindex"), 0);
        int limit = parseIntSafe(params.get("limit"), 0);
        TargeterSpec fallback = params.containsKey("fallback") && params.get("fallback").startsWith("@")
                ? parseTargeter(params.get("fallback"))
                : null;
        List<ConditionSpec> targetConds = new ArrayList<>();
        if (params.containsKey("conditions")) {
            String rawConds = params.get("conditions").trim();
            if (rawConds.startsWith("[") && rawConds.endsWith("]")) {
                rawConds = rawConds.substring(1, rawConds.length() - 1).trim();
            }
            for (String part : rawConds.split("\\s+-\\s+")) {
                String trimmed = part.startsWith("-") ? part.substring(1).trim() : part.trim();
                if (!trimmed.isEmpty()) {
                    targetConds.add(parseConditionLine(trimmed));
                }
            }
        }
        double xo = parseDoubleSafe(params.get("xoffset"), 0.0);
        double yo = parseDoubleSafe(params.get("yoffset"), 0.0);
        double zo = parseDoubleSafe(params.get("zoffset"), 0.0);
        float yawo = (float) parseDoubleSafe(params.get("yaw"), 0.0);
        float pitcho = (float) parseDoubleSafe(params.get("pitch"), 0.0);

        return new TargeterSpec(type, Collections.unmodifiableMap(params), targetFilters, ignoreFilters,
                sort, Math.max(0, skip), Math.max(0, limit), fallback, List.copyOf(targetConds),
                xo, yo, zo, yawo, pitcho);
    }

    public static ConditionSpec parseConditionLine(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Empty condition");
        }
        String s = raw.trim();
        if (s.startsWith("-")) s = s.substring(1).trim();

        // Check trailing action outside parens/braces
        ConditionAction action = ConditionAction.DEFAULT_TRUE;
        int lastSpace = findTrailingActionStart(s);
        if (lastSpace > 0) {
            String candidateAction = s.substring(lastSpace + 1).trim();
            try {
                action = ConditionAction.parse(candidateAction);
                s = s.substring(0, lastSpace).trim();
            } catch (IllegalArgumentException ignored) {
                // Check two-word action like "power 1.5" or "cast mySkill"
                int prevSpace = findTrailingActionStart(s.substring(0, lastSpace));
                if (prevSpace > 0) {
                    String twoWord = s.substring(prevSpace + 1).trim();
                    try {
                        action = ConditionAction.parse(twoWord);
                        s = s.substring(0, prevSpace).trim();
                    } catch (IllegalArgumentException ignored2) {}
                }
            }
        }

        return parseConditionExpr(s, ConditionSpec.Scope.CASTER, action);
    }

    public static ConditionSpec parseInlineCondition(String raw) {
        String s = raw.trim();
        if (!s.startsWith("?")) {
            throw new IllegalArgumentException("Inline condition must start with '?': " + raw);
        }
        s = s.substring(1);
        ConditionSpec.Scope scope = ConditionSpec.Scope.CASTER;
        if (s.startsWith("@")) {
            scope = ConditionSpec.Scope.TARGET;
            s = s.substring(1);
        } else if (s.startsWith("~")) {
            scope = ConditionSpec.Scope.TRIGGER;
            s = s.substring(1);
        }
        boolean negated = false;
        if (s.startsWith("!")) {
            negated = true;
            s = s.substring(1);
        }
        ConditionSpec atom = parseSingleConditionAtom(s, scope, ConditionAction.DEFAULT_TRUE);
        if (negated && atom instanceof ConditionSpec.Atom a) {
            return new ConditionSpec.Atom(a.name(), a.params(), !a.negated(), scope, a.action());
        }
        return atom;
    }

    private static ConditionSpec parseConditionExpr(String s, ConditionSpec.Scope scope, ConditionAction action) {
        String trimmed = stripOuterParens(s.trim());
        int orIdx = findTopLevelOp(trimmed, "||");
        if (orIdx >= 0) {
            List<String> parts = splitTopLevelOp(trimmed, "||");
            List<ConditionSpec> children = new ArrayList<>(parts.size());
            for (String p : parts) {
                children.add(parseConditionExpr(p, scope, ConditionAction.DEFAULT_TRUE));
            }
            return new ConditionSpec.Composite(ConditionSpec.Logic.OR, List.copyOf(children), false, action);
        }
        int andIdx = findTopLevelOp(trimmed, "&&");
        if (andIdx >= 0) {
            List<String> parts = splitTopLevelOp(trimmed, "&&");
            List<ConditionSpec> children = new ArrayList<>(parts.size());
            for (String p : parts) {
                children.add(parseConditionExpr(p, scope, ConditionAction.DEFAULT_TRUE));
            }
            return new ConditionSpec.Composite(ConditionSpec.Logic.AND, List.copyOf(children), false, action);
        }
        return parseSingleConditionAtom(trimmed, scope, action);
    }

    private static ConditionSpec parseSingleConditionAtom(String raw, ConditionSpec.Scope scope, ConditionAction action) {
        String s = raw.trim();
        boolean negated = false;
        if (s.startsWith("!")) {
            negated = true;
            s = s.substring(1).trim();
        }
        int braceStart = s.indexOf('{');
        String name;
        Map<String, String> params = new LinkedHashMap<>();
        if (braceStart >= 0) {
            name = s.substring(0, braceStart).trim().toLowerCase(Locale.ROOT);
            int braceEnd = findMatching(s, braceStart, '{', '}');
            if (braceEnd < 0) {
                throw new IllegalArgumentException("Unclosed '{' in condition: " + raw);
            }
            parseKeyValues(s.substring(braceStart + 1, braceEnd), params);
        } else {
            name = s.trim().toLowerCase(Locale.ROOT);
        }
        return new ConditionSpec.Atom(name, Collections.unmodifiableMap(params), negated, scope, action);
    }

    public static void parseKeyValues(String content, Map<String, String> out) {
        if (content == null || content.isBlank()) return;
        int i = 0;
        int len = content.length();
        while (i < len) {
            int semi = findTopLevel(content, ';', i);
            String pair = (semi < 0 ? content.substring(i) : content.substring(i, semi)).trim();
            i = (semi < 0) ? len : semi + 1;
            if (pair.isEmpty()) continue;

            int eq = findTopLevel(pair, '=', 0);
            if (eq <= 0) continue;
            String rawKey = pair.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            String canonicalKey = PARAM_ALIASES.getOrDefault(rawKey, rawKey);
            String val = pair.substring(eq + 1).trim();
            if ((val.startsWith("\"") && val.endsWith("\"") && val.length() >= 2)
                    || (val.startsWith("'") && val.endsWith("'") && val.length() >= 2)) {
                val = val.substring(1, val.length() - 1);
            }
            out.put(canonicalKey, val);
        }
    }

    private static int findTopLevel(String s, char target, int from) {
        int brace = 0, bracket = 0, paren = 0;
        boolean inQuotes = false;
        char quoteChar = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inQuotes) {
                if (c == quoteChar && (i == 0 || s.charAt(i - 1) != '\\')) inQuotes = false;
                continue;
            }
            if (c == '"' || c == '\'') {
                inQuotes = true;
                quoteChar = c;
                continue;
            }
            if (brace == 0 && bracket == 0 && paren == 0 && c == target) return i;
            if (c == '{') brace++;
            else if (c == '}') brace = Math.max(0, brace - 1);
            else if (c == '[') bracket++;
            else if (c == ']') bracket = Math.max(0, bracket - 1);
            else if (c == '(') paren++;
            else if (c == ')') paren = Math.max(0, paren - 1);
        }
        return -1;
    }

    private static int findTopLevelWhitespace(String s, int from) {
        int brace = 0, bracket = 0, paren = 0;
        boolean inQuotes = false;
        char quoteChar = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inQuotes) {
                if (c == quoteChar && (i == 0 || s.charAt(i - 1) != '\\')) inQuotes = false;
                continue;
            }
            if (c == '"' || c == '\'') { inQuotes = true; quoteChar = c; continue; }
            if (brace == 0 && bracket == 0 && paren == 0 && Character.isWhitespace(c)) return i;
            if (c == '{') brace++;
            else if (c == '}') brace = Math.max(0, brace - 1);
            else if (c == '[') bracket++;
            else if (c == ']') bracket = Math.max(0, bracket - 1);
            else if (c == '(') paren++;
            else if (c == ')') paren = Math.max(0, paren - 1);
        }
        return -1;
    }

    private static int findMatching(String s, int openIdx, char open, char close) {
        int depth = 0;
        boolean inQuotes = false;
        char quoteChar = 0;
        for (int i = openIdx; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inQuotes) {
                if (c == quoteChar && (i == 0 || s.charAt(i - 1) != '\\')) inQuotes = false;
                continue;
            }
            if (c == '"' || c == '\'') { inQuotes = true; quoteChar = c; continue; }
            if (c == open) depth++;
            else if (c == close) {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static int findTargeterEnd(String s, int start) {
        int ws = findTopLevelWhitespace(s, start);
        return ws < 0 ? s.length() : ws;
    }

    private static int findInlineConditionEnd(String s, int start) {
        int ws = findTopLevelWhitespace(s, start);
        return ws < 0 ? s.length() : ws;
    }

    private static int findTrailingActionStart(String s) {
        int brace = 0, paren = 0;
        for (int i = s.length() - 1; i >= 0; i--) {
            char c = s.charAt(i);
            if (c == '}') brace++;
            else if (c == '{') brace = Math.max(0, brace - 1);
            else if (c == ')') paren++;
            else if (c == '(') paren = Math.max(0, paren - 1);
            else if (brace == 0 && paren == 0 && Character.isWhitespace(c)) return i;
        }
        return -1;
    }

    private static int findTopLevelOp(String s, String op) {
        int brace = 0, paren = 0;
        for (int i = 0; i <= s.length() - op.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') brace++;
            else if (c == '}') brace = Math.max(0, brace - 1);
            else if (c == '(') paren++;
            else if (c == ')') paren = Math.max(0, paren - 1);
            else if (brace == 0 && paren == 0 && s.startsWith(op, i)) return i;
        }
        return -1;
    }

    private static List<String> splitTopLevelOp(String s, String op) {
        List<String> out = new ArrayList<>();
        int start = 0;
        while (start < s.length()) {
            int idx = findTopLevelOp(s.substring(start), op);
            if (idx < 0) {
                out.add(s.substring(start).trim());
                break;
            }
            out.add(s.substring(start, start + idx).trim());
            start += idx + op.length();
        }
        return out;
    }

    private static String stripOuterParens(String s) {
        while (s.startsWith("(") && s.endsWith(")")) {
            int match = findMatching(s, 0, '(', ')');
            if (match == s.length() - 1) {
                s = s.substring(1, s.length() - 1).trim();
            } else {
                break;
            }
        }
        return s;
    }

    private static Set<String> parseFilterSet(String raw) {
        if (raw == null || raw.isBlank()) return Set.of();
        Set<String> set = new HashSet<>();
        for (String part : raw.split(",")) {
            String t = part.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty()) set.add(t);
        }
        return Collections.unmodifiableSet(set);
    }

    private static boolean looksLikeFormula(String v) {
        if (v == null || v.isBlank()) return false;
        return v.contains("#") || v.contains("+") || v.contains("*") || v.contains("/") || v.contains("^");
    }

    private static int parseIntSafe(String s, int def) {
        if (s == null || s.isBlank()) return def;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return def; }
    }

    private static double parseDoubleSafe(String s, double def) {
        if (s == null || s.isBlank()) return def;
        try { return Double.parseDouble(s.trim()); } catch (NumberFormatException e) { return def; }
    }
}
