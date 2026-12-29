package openmsme.consign.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void acceptsBothGroupingsAndPlainAmounts() {
        assertEquals(125050, Money.parsePeso("1,250.50", "x"));
        assertEquals(10_000_000, Money.parsePeso("1,00,000", "x"));
        assertEquals(10_000_000, Money.parsePeso("100,000", "x"));
        assertEquals(123_456_700, Money.parsePeso("12,34,567", "x"));
        assertEquals(123_456_700, Money.parsePeso("1,234,567", "x"));
        assertEquals(8000, Money.parsePeso("80", "x"));
        assertEquals(8050, Money.parsePeso("80.5", "x"));
        assertEquals(8000, Money.parsePeso("₱80.", "x"));
        assertEquals(8000, Money.parsePeso("PHP 80", "x"));
    }

    @Test
    void refusesACommaThatIsNotAThousandsSeparator() {
        for (String bad : new String[] {"1,5", "1,00,00", "80,50", "12,50", "1,2345", ",500", "1,,000", "1.250,50"}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Money.parsePeso(bad, "gross sales"), bad);
            assertTrue(e.getMessage().contains("'" + bad + "'"), "the message names what was typed: " + e.getMessage());
        }
    }

    @Test
    void refusesThreeDecimalsNegativesAndText() {
        assertThrows(IllegalArgumentException.class, () -> Money.parsePeso("10.505", "x"));
        assertThrows(IllegalArgumentException.class, () -> Money.parsePeso("-5", "x"));
        assertThrows(IllegalArgumentException.class, () -> Money.parsePeso("five", "x"));
        assertThrows(IllegalArgumentException.class, () -> Money.parsePeso(" ", "x"));
    }

    @Test
    void everyValueTheToolWritesReadsBack() {
        for (long c : new long[] {0, 1, 99, 100, 125050, 10_000_000, 123_456_789_01L}) {
            assertEquals(c, Money.parsePeso(Money.plain(c), "x"));
            assertEquals(c, Money.parsePeso(Money.format(c), "x"));
        }
        for (int bp : new int[] {0, 5, 2250, 2500, 10000, 1234}) {
            assertEquals(bp, Money.parsePercent(Money.percent(bp), "x"));
        }
    }

    @Test
    void commissionRoundsHalfUpPerLine() {
        assertEquals(84375, Money.commission(375000, 2250));   // 843.75 exactly
        assertEquals(55086, Money.commission(244825, 2250));   // 550.85625 -> 550.86
        assertEquals(1, Money.commission(2, 2500));            // 0.5 centavo -> 1
        assertEquals(0, Money.commission(1, 2500));            // 0.25 centavo -> 0
        assertEquals(0, Money.commission(500000, 0));
    }

    @Test
    void percentages() {
        assertEquals(2250, Money.parsePercent("22.5", "x"));
        assertEquals(2500, Money.parsePercent("25 %", "x"));
        assertEquals("22.5", Money.percent(2250));
        assertEquals("20", Money.percent(2000));
        assertEquals("0", Money.percent(0));
        assertThrows(IllegalArgumentException.class, () -> Money.parsePercent("22,5", "x"));
        assertThrows(IllegalArgumentException.class, () -> Money.parsePercent("100.01", "x"));
        assertThrows(IllegalArgumentException.class, () -> Money.parsePercent("22.555", "x"));
    }

    @Test
    void pieces() {
        assertEquals(1200, Money.parsePieces("1,200", "x", false));
        assertEquals(0, Money.parsePieces("0", "x", true));
        assertThrows(IllegalArgumentException.class, () -> Money.parsePieces("0", "x", false));
        assertThrows(IllegalArgumentException.class, () -> Money.parsePieces("1.5", "x", false));
        assertThrows(IllegalArgumentException.class, () -> Money.parsePieces("1,5", "x", false));
        assertEquals("1,250.50", Money.format(125050));
        assertEquals("-0.05", Money.format(-5));
    }
}
