package dev.carbon.api;

import java.util.Objects;

/**
 * A small, dependency-free version range parser used for mod metadata.
 *
 * <p>Supported forms:
 * <ul>
 *   <li>{@code *} / empty — matches anything</li>
 *   <li>{@code 1.21.1} — exact match</li>
 *   <li>{@code 1.21.x} / {@code 1.21.*} — prefix match</li>
 *   <li>{@code >=1.20.1}, {@code >1.20}, {@code <=1.21.1}, {@code <1.22}, {@code =1.21.1}</li>
 *   <li>several constraints separated by spaces or commas (AND)</li>
 *   <li>alternatives separated by {@code ||} (OR)</li>
 * </ul>
 */
public final class VersionRange {
    public static final VersionRange ALL = new VersionRange("*");

    private final String raw;

    public VersionRange(String raw) {
        this.raw = raw == null || raw.isBlank() ? "*" : raw.trim();
    }

    public static VersionRange parse(String raw) {
        return new VersionRange(raw);
    }

    public String raw() {
        return raw;
    }

    public boolean contains(String version) {
        if (version == null) return false;
        String expression = raw;
        for (String alternative : expression.split("\\|\\|")) {
            if (matchesAll(alternative.trim(), version)) return true;
        }
        return false;
    }

    private static boolean matchesAll(String expression, String version) {
        if (expression.isEmpty() || expression.equals("*")) return true;
        String[] constraints = expression.split("[\\s,]+");
        for (String constraint : constraints) {
            if (!constraint.isEmpty() && !matchesOne(constraint, version)) return false;
        }
        return true;
    }

    private static boolean matchesOne(String constraint, String version) {
        if (constraint.equals("*")) return true;

        if (constraint.endsWith(".x") || constraint.endsWith(".*")) {
            String prefix = constraint.substring(0, constraint.length() - 1);
            return version.equals(prefix.substring(0, prefix.length() - 1))
                    || version.startsWith(prefix);
        }

        String operator = "=";
        String operand = constraint;
        if (constraint.startsWith(">=") || constraint.startsWith("<=")) {
            operator = constraint.substring(0, 2);
            operand = constraint.substring(2);
        } else if (constraint.startsWith(">") || constraint.startsWith("<")
                || constraint.startsWith("=")) {
            operator = constraint.substring(0, 1);
            operand = constraint.substring(1);
        }

        int comparison = compare(version, operand);
        return switch (operator) {
            case ">=" -> comparison >= 0;
            case "<=" -> comparison <= 0;
            case ">" -> comparison > 0;
            case "<" -> comparison < 0;
            default -> comparison == 0;
        };
    }

    /** Numeric dot-segment comparison with a deterministic tie-break for suffixes. */
    public static int compare(String left, String right) {
        String[] a = left.split("\\.");
        String[] b = right.split("\\.");
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            String pa = i < a.length ? a[i] : "0";
            String pb = i < b.length ? b[i] : "0";
            int na = leadingNumber(pa);
            int nb = leadingNumber(pb);
            if (na != nb) return Integer.compare(na, nb);
            String sa = pa.substring(numberLength(pa));
            String sb = pb.substring(numberLength(pb));
            int suffix = sa.compareTo(sb);
            if (suffix != 0) return suffix;
        }
        return 0;
    }

    private static int leadingNumber(String segment) {
        int length = numberLength(segment);
        if (length == 0) return 0;
        try {
            return Integer.parseInt(segment.substring(0, length));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int numberLength(String segment) {
        int i = 0;
        while (i < segment.length() && Character.isDigit(segment.charAt(i))) i++;
        return i;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof VersionRange range && raw.equals(range.raw);
    }

    @Override
    public int hashCode() {
        return Objects.hash(raw);
    }

    @Override
    public String toString() {
        return raw;
    }
}
