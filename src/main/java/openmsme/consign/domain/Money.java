package openmsme.consign.domain;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pesos are held as whole centavos in a {@code long}; commission rates as
 * hundredths of a percent (basis points); quantities as whole pieces. Nothing
 * here touches a binary float.
 *
 * <p>A comma is accepted only as a well-formed thousands separator, in the
 * international (100,000) or Indian (1,00,000) grouping. Anything else that
 * holds a comma is refused with the text that was typed, so "1,5" can never
 * become 15.
 */
public final class Money {

    private Money() {
    }

    // whole part: plain digits, or international grouping, or Indian grouping
    private static final Pattern WHOLE = Pattern.compile("\\d+|\\d{1,3}(?:,\\d{3})+|\\d{1,2}(?:,\\d{2})+,\\d{3}");
    private static final Pattern AMOUNT = Pattern.compile("(" + WHOLE.pattern() + ")(?:\\.(\\d*))?");

    /** Parses a peso amount such as {@code 1,250.50}, {@code ₱1,00,000} or {@code 80} into centavos. */
    public static long parsePeso(String typed, String what) {
        String s = typed == null ? "" : typed.trim();
        s = s.replaceFirst("^(?i)(₱|php)\\s*", "");
        if (s.isEmpty()) {
            throw new IllegalArgumentException(what + " is empty");
        }
        if (s.startsWith("-")) {
            throw new IllegalArgumentException(what + " cannot be negative (typed '" + typed.trim() + "')");
        }
        Matcher m = AMOUNT.matcher(s);
        if (!m.matches()) {
            throw new IllegalArgumentException(what + ": '" + typed.trim() + "' is not an amount in pesos. Use a dot for centavos"
                    + " and commas only between groups of digits, e.g. 1,250.50 or 1,00,000");
        }
        String frac = m.group(2) == null ? "" : m.group(2);
        if (frac.length() > 2) {
            throw new IllegalArgumentException(what + ": '" + typed.trim() + "' has more than two digits after the dot; centavos have two");
        }
        String whole = m.group(1).replace(",", "");
        if (whole.length() > 13) {
            throw new IllegalArgumentException(what + ": '" + typed.trim() + "' is too large");
        }
        long centavos = Long.parseLong(whole) * 100;
        if (!frac.isEmpty()) {
            centavos += Long.parseLong((frac + "0").substring(0, 2));
        }
        return centavos;
    }

    /** Parses a whole number of pieces, at least 1 (or at least 0 when zero is allowed). */
    public static int parsePieces(String typed, String what, boolean zeroAllowed) {
        String s = typed == null ? "" : typed.trim();
        if (s.isEmpty()) {
            throw new IllegalArgumentException(what + " is empty");
        }
        if (!WHOLE.matcher(s).matches()) {
            throw new IllegalArgumentException(what + ": '" + s + "' is not a whole number of pieces");
        }
        String digits = s.replace(",", "");
        if (digits.length() > 7) {
            throw new IllegalArgumentException(what + ": '" + s + "' is more than 9,999,999 pieces");
        }
        int n = Integer.parseInt(digits);
        if (n == 0 && !zeroAllowed) {
            throw new IllegalArgumentException(what + " must be at least 1");
        }
        return n;
    }

    private static final Pattern PERCENT = Pattern.compile("(\\d{1,3})(?:\\.(\\d{1,2}))?");

    /** Parses a percentage such as {@code 25} or {@code 22.5} into hundredths of a percent (2250). */
    public static int parsePercent(String typed, String what) {
        String s = typed == null ? "" : typed.trim().replaceFirst("\\s*%$", "");
        if (s.isEmpty()) {
            throw new IllegalArgumentException(what + " is empty");
        }
        Matcher m = PERCENT.matcher(s);
        if (!m.matches()) {
            throw new IllegalArgumentException(what + ": '" + typed.trim() + "' is not a percentage such as 25 or 22.5"
                    + " (use a dot, not a comma, and at most two decimals)");
        }
        int bp = Integer.parseInt(m.group(1)) * 100;
        if (m.group(2) != null) {
            bp += Integer.parseInt((m.group(2) + "0").substring(0, 2));
        }
        if (bp > 10000) {
            throw new IllegalArgumentException(what + ": '" + typed.trim() + "' is more than 100%");
        }
        return bp;
    }

    /** The commission on one sale line: gross x rate, rounded half up to the centavo. */
    public static long commission(long grossCentavos, int rateBp) {
        if (grossCentavos < 0 || rateBp < 0) {
            throw new IllegalArgumentException("commission of a negative amount");
        }
        return Math.addExact(Math.multiplyExact(grossCentavos, (long) rateBp), 5000) / 10000;
    }

    /** {@code 125050} becomes {@code 1,250.50}; negatives get a leading minus. */
    public static String format(long centavos) {
        String sign = centavos < 0 ? "-" : "";
        long a = Math.abs(centavos);
        StringBuilder whole = new StringBuilder(Long.toString(a / 100));
        for (int i = whole.length() - 3; i > 0; i -= 3) {
            whole.insert(i, ',');
        }
        return sign + whole + "." + String.format("%02d", a % 100);
    }

    /** For pre-filling an input: no grouping, so it reads back through {@link #parsePeso}. */
    public static String plain(long centavos) {
        return (centavos / 100) + "." + String.format("%02d", Math.abs(centavos % 100));
    }

    /** {@code 2250} becomes {@code 22.5}. */
    public static String percent(int bp) {
        String s = (bp / 100) + "." + String.format("%02d", bp % 100);
        return s.replaceFirst("\\.?0+$", "");
    }
}
