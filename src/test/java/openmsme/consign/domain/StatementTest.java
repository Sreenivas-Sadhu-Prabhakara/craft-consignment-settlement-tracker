package openmsme.consign.domain;

import static openmsme.consign.domain.Fixtures.NOW;
import static openmsme.consign.domain.Fixtures.TODAY;
import static openmsme.consign.domain.Fixtures.rec;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class StatementTest {

    private static Statement of(Book b, String from, String to) {
        return Statement.of(b, "O1", LocalDate.parse(from), LocalDate.parse(to), ZoneOffset.UTC);
    }

    /* Worked by hand:
     *   BAG-01 3 x 1,250.00 = 3,750.00; 22.5% = 843.75;  net 2,906.25
     *   MAT-02 7 x   349.75 = 2,448.25; 22.5% = 550.85625 -> 550.86; net 1,897.39
     *   gross 6,198.25, commission 1,394.61, owed 4,803.64
     *   November: paid 4,000.00 cash + 48.04 withheld = 4,048.04; balance 755.60 */
    @Test
    void theWorkedExampleMatchesTheHandCalculation() {
        Book b = Fixtures.worked();
        Statement oct = of(b, "2026-10-01", "2026-10-31");
        assertEquals(619825, oct.gross);
        assertEquals(139461, oct.commission);
        assertEquals(480364, oct.due());
        assertEquals(0, oct.opening);
        assertEquals(480364, oct.closing());
        assertEquals(10, oct.piecesSold);
        assertNull(oct.margin(), "MAT-02 has no cost, so no margin");
        assertEquals(1, oct.linesWithoutCost);
        assertEquals(LocalDate.parse("2026-10-31"), oct.reportedThrough);

        Statement nov = of(b, "2026-11-01", "2026-11-30");
        assertEquals(480364, nov.opening);
        assertEquals(0, nov.gross);
        assertEquals(400000, nov.cash);
        assertEquals(4804, nov.cwt);
        assertEquals(75560, nov.closing());
        assertEquals(7, nov.stockAtEnd.get(0).onHand());
        assertEquals(13, nov.stockAtEnd.get(1).onHand());
    }

    @Test
    void withholdingCountsAsPaidButNeverReducesGross() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "1");
        rec(b, Entry.Type.SALE, "2026-10-02", "S1", "1");
        Fixtures.pay(b, "2026-10-03", "", "10.00");
        Statement s = of(b, "2026-10-01", "2026-10-31");
        assertEquals(125000, s.gross);
        assertEquals(1000, s.paid());
        assertEquals(125000 - 28125 - 1000, s.closing());
        String html = Render.statement(b, s, TODAY);
        assertTrue(html.contains(Rules.CWT_LABEL));
        assertTrue(html.contains("not an Invoice"));
        assertFalse(html.toLowerCase().contains("margin"), "the store's statement carries no margin");
    }

    @Test
    void changingTheOutletRateOrSkuFiguresLaterDoesNotRewriteRecordedSales() {
        Book b = Fixtures.worked();
        long before = of(b, "2026-10-01", "2026-10-31").commission;
        b.saveOutlet("O1", "Go Lokal! Test Store", Outlet.Kind.GO_LOKAL, "30", "renewed");
        b.saveSku("S1", "BAG-01", "Abaca tote", "1,500.00", "600");
        Statement s = of(b, "2026-10-01", "2026-10-31");
        assertEquals(before, s.commission);
        assertEquals(619825, s.gross);
        assertEquals(48000 * 3, s.costOfSold);
    }

    @Test
    void marginIsShownOnlyWhenEveryLineHasACost() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "4");
        rec(b, Entry.Type.SALE, "2026-10-02", "S1", "2");
        // lost piece the outlet pays 1,000.00 for; cost 480 each
        b.record(new Book.Draft(Entry.Type.LOSS, LocalDate.parse("2026-10-03"), "O1", "S1", "1", "1000", "", "", "", "", "", 0), NOW, TODAY);
        Statement s = of(b, "2026-10-01", "2026-10-31");
        // owed 2,500 - 562.50 + 1,000 = 2,937.50; cost 3 x 480 = 1,440; margin 1,497.50
        assertEquals(293750, s.due());
        assertEquals(149750L, s.margin());
        b.saveSku("", "X-1", "no cost", "10", "");
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S3", "1");
        rec(b, Entry.Type.SALE, "2026-10-04", "S3", "1");
        assertNull(of(b, "2026-10-01", "2026-10-31").margin());
    }

    @Test
    void aStatementWithoutAReportSaysItMayBeShort() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "4");
        Statement none = of(b, "2026-10-01", "2026-10-31");
        assertTrue(none.warnings.get(0).startsWith("No sales report"), none.warnings.toString());
        assertTrue(Render.statement(b, none, TODAY).contains("That does not mean nothing was sold"));

        rec(b, Entry.Type.REPORT, "2026-10-15", "", "");
        Statement part = of(b, "2026-10-01", "2026-10-31");
        assertTrue(part.warnings.get(0).contains("2026-10-16 to 2026-10-31"), part.warnings.toString());

        rec(b, Entry.Type.REPORT, "2026-11-10", "", "");
        Statement full = of(b, "2026-10-01", "2026-10-31");
        assertFalse(full.warnings.stream().anyMatch(w -> w.contains("report")), full.warnings.toString());
    }

    @Test
    void aCountThatDisagreesIsFlaggedOnTheStatement() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "4");
        rec(b, Entry.Type.COUNT, "2026-10-20", "S1", "3");
        Statement s = of(b, "2026-10-01", "2026-10-31");
        assertTrue(s.warnings.stream().anyMatch(w -> w.contains("found 3 pcs of BAG-01 where this log says 4 (-1)")), s.warnings.toString());
    }

    @Test
    void entriesTypedInAfterThePeriodAreNamed() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "4"); // recorded 2026-12-29, after October
        assertTrue(of(b, "2026-10-01", "2026-10-31").warnings.stream().anyMatch(w -> w.contains("recorded after 2026-10-31")));
    }

    @Test
    void aBadPeriodIsRefused() {
        Book b = Fixtures.book();
        assertThrows(IllegalArgumentException.class, () -> of(b, "2026-11-01", "2026-10-01"));
        assertThrows(IllegalArgumentException.class, () -> Statement.of(b, "O9", LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-02"), ZoneOffset.UTC));
    }

    @Test
    void anOverpaymentShowsAsOverpaidNotAsZero() {
        Book b = Fixtures.book();
        Fixtures.pay(b, "2026-10-03", "100", "");
        Statement s = of(b, "2026-10-01", "2026-10-31");
        assertEquals(-10000, s.closing());
        assertTrue(Render.statement(b, s, TODAY).contains("Paid more than owed"));
    }

    @Test
    void userTextIsEscapedOnTheStatement() {
        Book b = new Book();
        b.saveOutlet("", "<script>x</script>", Outlet.Kind.OTHER, "20", "");
        String html = Render.statement(b, of(b, "2026-10-01", "2026-10-31"), TODAY);
        assertFalse(html.contains("<script>x"));
        assertTrue(html.contains("&lt;script&gt;x"));
    }

    @Test
    void aVoidOrCorrectionTypedAfterThePeriodIsFlagged() {
        java.time.Instant inOctober = java.time.Instant.parse("2026-10-25T02:00:00Z");
        LocalDate octToday = LocalDate.of(2026, 10, 25);
        for (boolean asVoid : new boolean[] {true, false}) {
            Book b = Fixtures.book();
            b.record(new Book.Draft(Entry.Type.DELIVER, LocalDate.parse("2026-10-01"), "O1", "S1", "5", "", "", "", "", "", "", 0), inOctober, octToday);
            b.record(new Book.Draft(Entry.Type.SALE, LocalDate.parse("2026-10-20"), "O1", "S1", "2", "", "", "", "", "", "", 0), inOctober, octToday);
            assertTrue(of(b, "2026-10-01", "2026-10-31").warnings.stream().noneMatch(w -> w.contains("recorded after")), "all typed on time");
            // in December the October sale is voided, or corrected to a November date: October's figures change
            b.record(asVoid ? new Book.Draft(Entry.Type.VOID, TODAY, "", "", "", "", "", "", "", "", "typed twice", 2)
                    : new Book.Draft(Entry.Type.SALE, LocalDate.parse("2026-11-02"), "O1", "S1", "2", "", "", "", "", "", "sold in November", 2), NOW, TODAY);
            Statement oct = of(b, "2026-10-01", "2026-10-31");
            assertEquals(0, oct.gross);
            assertTrue(oct.warnings.stream().anyMatch(w -> w.contains("1 entry for this period were recorded after 2026-10-31")),
                    (asVoid ? "void: " : "correction: ") + oct.warnings);
        }
    }
}
