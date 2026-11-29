package com.github.orenaidaucac.royItems.skill.math;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Lightweight, zero-dependency compiled math expression evaluator.
 * Compiled once at configuration load time into an immutable AST.
 * Supports operators (+ - * / ^ % < <= > >= == !=), variables, and 23 math functions.
 * Division by zero, NaN, and Infinity safely resolve to 0.0.
 */
public final class CompiledExpression {

    private interface Node {
        double eval(VariableLookup vars);
    }

    @FunctionalInterface
    public interface VariableLookup {
        double get(String name);
    }

    private final String source;
    private final Node root;
    private final boolean constant;
    private final double constantValue;

    private CompiledExpression(String source, Node root) {
        this.source = source;
        this.root = root;
        if (root instanceof ConstNode c) {
            this.constant = true;
            this.constantValue = sanitize(c.value);
        } else {
            this.constant = false;
            this.constantValue = 0.0;
        }
    }

    public static CompiledExpression constant(double value) {
        return new CompiledExpression(Double.toString(value), new ConstNode(sanitize(value)));
    }

    public static CompiledExpression compile(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Empty math expression");
        }
        String normalized = normalizeVariables(raw.trim());
        Parser parser = new Parser(normalized);
        Node node = parser.parseExpression();
        parser.expectEnd();
        return new CompiledExpression(raw, node);
    }

    public double evaluate(VariableLookup vars) {
        if (constant) {
            return constantValue;
        }
        return sanitize(root.eval(vars != null ? vars : k -> 0.0));
    }

    public double evaluate(double level) {
        if (constant) {
            return constantValue;
        }
        return evaluate(name -> "level".equalsIgnoreCase(name) ? level : 0.0);
    }

    public String getSource() {
        return source;
    }

    public boolean isConstant() {
        return constant;
    }

    private static double sanitize(double v) {
        return (Double.isNaN(v) || Double.isInfinite(v)) ? 0.0 : v;
    }

    private static String normalizeVariables(String input) {
        // Convert #var_name# or <var_name> into clean identifiers for parsing
        StringBuilder sb = new StringBuilder(input.length());
        int i = 0;
        while (i < input.length()) {
            char ch = input.charAt(i);
            if (ch == '#' || ch == '<') {
                char close = (ch == '#') ? '#' : '>';
                int end = input.indexOf(close, i + 1);
                if (end > i + 1) {
                    String inner = input.substring(i + 1, end).trim();
                    if (isValidVarToken(inner)) {
                        sb.append(inner.replace('.', '_').replace('-', '_'));
                        i = end + 1;
                        continue;
                    }
                }
            }
            sb.append(ch);
            i++;
        }
        return sb.toString();
    }

    private static boolean isValidVarToken(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.')) {
                return false;
            }
        }
        return true;
    }

    private record ConstNode(double value) implements Node {
        @Override
        public double eval(VariableLookup vars) {
            return value;
        }
    }

    private record VarNode(String name) implements Node {
        @Override
        public double eval(VariableLookup vars) {
            return sanitize(vars.get(name));
        }
    }

    private record UnaryNode(char op, Node inner) implements Node {
        @Override
        public double eval(VariableLookup vars) {
            double v = inner.eval(vars);
            return op == '-' ? sanitize(-v) : sanitize(v);
        }
    }

    private record BinaryNode(String op, Node left, Node right) implements Node {
        @Override
        public double eval(VariableLookup vars) {
            double a = left.eval(vars);
            double b = right.eval(vars);
            return switch (op) {
                case "+" -> sanitize(a + b);
                case "-" -> sanitize(a - b);
                case "*" -> sanitize(a * b);
                case "/" -> b == 0.0 ? 0.0 : sanitize(a / b);
                case "%" -> b == 0.0 ? 0.0 : sanitize(a % b);
                case "^" -> sanitize(Math.pow(a, b));
                case "<" -> a < b ? 1.0 : 0.0;
                case "<=" -> a <= b ? 1.0 : 0.0;
                case ">" -> a > b ? 1.0 : 0.0;
                case ">=" -> a >= b ? 1.0 : 0.0;
                case "==" -> Math.abs(a - b) < 1e-9 ? 1.0 : 0.0;
                case "!=" -> Math.abs(a - b) >= 1e-9 ? 1.0 : 0.0;
                default -> 0.0;
            };
        }
    }

    private record FuncNode(String name, List<Node> args) implements Node {
        @Override
        public double eval(VariableLookup vars) {
            double a0 = args.isEmpty() ? 0.0 : args.get(0).eval(vars);
            double a1 = args.size() > 1 ? args.get(1).eval(vars) : 0.0;
            double a2 = args.size() > 2 ? args.get(2).eval(vars) : 0.0;
            return sanitize(switch (name) {
                case "abs" -> Math.abs(a0);
                case "ceil" -> Math.ceil(a0);
                case "floor" -> Math.floor(a0);
                case "sqrt" -> a0 < 0.0 ? 0.0 : Math.sqrt(a0);
                case "cbrt" -> Math.cbrt(a0);
                case "signum" -> Math.signum(a0);
                case "exp" -> Math.exp(a0);
                case "log" -> a0 <= 0.0 ? 0.0 : Math.log(a0);
                case "log2" -> a0 <= 0.0 ? 0.0 : Math.log(a0) / Math.log(2.0);
                case "log10" -> a0 <= 0.0 ? 0.0 : Math.log10(a0);
                case "sin" -> Math.sin(a0);
                case "cos" -> Math.cos(a0);
                case "tan" -> Math.tan(a0);
                case "asin" -> Math.asin(Math.max(-1.0, Math.min(1.0, a0)));
                case "acos" -> Math.acos(Math.max(-1.0, Math.min(1.0, a0)));
                case "atan" -> Math.atan(a0);
                case "atan2" -> Math.atan2(a0, a1);
                case "toradian" -> Math.toRadians(a0);
                case "todegree" -> Math.toDegrees(a0);
                case "min" -> Math.min(a0, a1);
                case "max" -> Math.max(a0, a1);
                case "clamp" -> {
                    double lo = Math.min(a1, a2);
                    double hi = Math.max(a1, a2);
                    yield Math.max(lo, Math.min(hi, a0));
                }
                case "random" -> {
                    if (args.size() >= 2) {
                        double lo = Math.min(a0, a1);
                        double hi = Math.max(a0, a1);
                        yield lo == hi ? lo : ThreadLocalRandom.current().nextDouble(lo, hi);
                    }
                    yield a0 <= 0.0 ? 0.0 : ThreadLocalRandom.current().nextDouble(a0);
                }
                default -> 0.0;
            });
        }
    }

    private static final class Parser {
        private static final Set<String> FUNCTIONS = Set.of(
                "abs", "ceil", "floor", "sqrt", "cbrt", "signum",
                "exp", "log", "log2", "log10",
                "sin", "cos", "tan", "asin", "acos", "atan", "atan2", "toradian", "todegree",
                "min", "max", "clamp", "random"
        );

        private final String s;
        private int pos = 0;

        Parser(String s) {
            this.s = s;
        }

        void expectEnd() {
            skipWs();
            if (pos < s.length()) {
                throw new IllegalArgumentException("Unexpected character '" + s.charAt(pos) + "' at position " + pos + " in '" + s + "'");
            }
        }

        Node parseExpression() {
            return parseComparison();
        }

        private Node parseComparison() {
            Node left = parseAddSub();
            while (true) {
                skipWs();
                String op = matchAny("<=", ">=", "==", "!=", "<", ">");
                if (op == null) break;
                Node right = parseAddSub();
                left = foldIfConst(op, left, right);
            }
            return left;
        }

        private Node parseAddSub() {
            Node left = parseMulDiv();
            while (true) {
                skipWs();
                if (match('+')) {
                    left = foldIfConst("+", left, parseMulDiv());
                } else if (match('-')) {
                    left = foldIfConst("-", left, parseMulDiv());
                } else {
                    break;
                }
            }
            return left;
        }

        private Node parseMulDiv() {
            Node left = parsePower();
            while (true) {
                skipWs();
                if (match('*')) {
                    left = foldIfConst("*", left, parsePower());
                } else if (match('/')) {
                    left = foldIfConst("/", left, parsePower());
                } else if (match('%')) {
                    left = foldIfConst("%", left, parsePower());
                } else {
                    break;
                }
            }
            return left;
        }

        private Node parsePower() {
            Node base = parseUnary();
            skipWs();
            if (match('^')) {
                Node exp = parsePower(); // right-associative
                return foldIfConst("^", base, exp);
            }
            return base;
        }

        private Node parseUnary() {
            skipWs();
            if (match('+')) {
                return parseUnary();
            }
            if (match('-')) {
                Node inner = parseUnary();
                if (inner instanceof ConstNode c) {
                    return new ConstNode(-c.value);
                }
                return new UnaryNode('-', inner);
            }
            return parsePrimary();
        }

        private Node parsePrimary() {
            skipWs();
            if (match('(')) {
                Node inside = parseExpression();
                skipWs();
                if (!match(')')) {
                    throw new IllegalArgumentException("Missing closing ')' at position " + pos + " in '" + s + "'");
                }
                return inside;
            }

            if (pos < s.length() && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.')) {
                int start = pos;
                boolean seenDot = false;
                while (pos < s.length()) {
                    char c = s.charAt(pos);
                    if (Character.isDigit(c)) {
                        pos++;
                    } else if (c == '.' && !seenDot) {
                        seenDot = true;
                        pos++;
                    } else {
                        break;
                    }
                }
                double val = Double.parseDouble(s.substring(start, pos));
                return new ConstNode(val);
            }

            if (pos < s.length() && (Character.isLetter(s.charAt(pos)) || s.charAt(pos) == '_')) {
                int start = pos;
                while (pos < s.length()) {
                    char c = s.charAt(pos);
                    if (Character.isLetterOrDigit(c) || c == '_') {
                        pos++;
                    } else {
                        break;
                    }
                }
                String ident = s.substring(start, pos).toLowerCase(Locale.ROOT);
                skipWs();
                if (match('(')) {
                    if (!FUNCTIONS.contains(ident)) {
                        throw new IllegalArgumentException("Unknown math function '" + ident + "' in '" + s + "'");
                    }
                    List<Node> args = new ArrayList<>(3);
                    skipWs();
                    if (!match(')')) {
                        while (true) {
                            args.add(parseExpression());
                            skipWs();
                            if (match(',')) continue;
                            if (match(')')) break;
                            throw new IllegalArgumentException("Expected ',' or ')' in call to " + ident + " at position " + pos);
                        }
                    }
                    validateArgCount(ident, args.size());
                    return new FuncNode(ident, List.copyOf(args));
                }
                if ("pi".equals(ident)) return new ConstNode(Math.PI);
                if ("e".equals(ident)) return new ConstNode(Math.E);
                return new VarNode(ident);
            }

            throw new IllegalArgumentException("Unexpected token at position " + pos + " in '" + s + "'");
        }

        private void validateArgCount(String fn, int count) {
            switch (fn) {
                case "min", "max", "atan2" -> {
                    if (count != 2) throw new IllegalArgumentException(fn + "() requires 2 arguments, got " + count);
                }
                case "clamp" -> {
                    if (count != 3) throw new IllegalArgumentException("clamp() requires 3 arguments, got " + count);
                }
                case "random" -> {
                    if (count < 1 || count > 2) throw new IllegalArgumentException("random() requires 1 or 2 arguments, got " + count);
                }
                default -> {
                    if (count != 1) throw new IllegalArgumentException(fn + "() requires 1 argument, got " + count);
                }
            }
        }

        private Node foldIfConst(String op, Node l, Node r) {
            if (l instanceof ConstNode lc && r instanceof ConstNode rc) {
                return new ConstNode(new BinaryNode(op, lc, rc).eval(k -> 0.0));
            }
            return new BinaryNode(op, l, r);
        }

        private void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
                pos++;
            }
        }

        private boolean match(char expected) {
            if (pos < s.length() && s.charAt(pos) == expected) {
                pos++;
                return true;
            }
            return false;
        }

        private String matchAny(String... ops) {
            for (String op : ops) {
                if (s.startsWith(op, pos)) {
                    pos += op.length();
                    return op;
                }
            }
            return null;
        }
    }
}
