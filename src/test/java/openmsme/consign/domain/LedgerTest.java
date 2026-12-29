package openmsme.consign.domain;

import static openmsme.consign.domain.Fixtures.NOW;
import static openmsme.consign.domain.Fixtures.TODAY;
import static openmsme.consign.domain.Fixtures.rec;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class LedgerTest {

    private static Entry correct(Book b, int seq, Entry.Type t, String date, String sku, String qty) {
        return b.record(new Book.Draft(t, LocalDate.parse(date), "O1", sku, qty, "", "", "", "", "", "typo", seq), NOW, TODAY);
    }

    @Test
    void anOutletCannotSellMoreThanItHolds() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "5");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> rec(b, Entry.Type.SALE, "2026-10-02", "S1", "6"));
        assertTrue(e.getMessage().contains("holds only 5"), e.getMessage());
        assertEquals(1, b.entries().size(), "the refused entry is not kept");
        assertThrows(IllegalStateException.class, () -> rec(b, Entry.Type.RETURN, "2026-10-02", "S1", "6"));
        assertThrows(IllegalStateException.class, () -> rec(b, Entry.Type.LOSS, "2026-10-02", "S1", "6"));
        assertThrows(IllegalStateException.class, () -> rec(b, Entry.Type.SALE, "2026-10-02", "S2", "1"), "never delivered");
    }

    @Test
    void aSaleDatedBeforeTheDeliveryIsRefusedEvenIfTypedAfterIt() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-10", "S1", "5");
        assertThrows(IllegalStateException.class, () -> rec(b, Entry.Type.SALE, "2026-10-09", "S1", "1"));
    }

    @Test
    void aBackDatedSaleThatEmptiesStockBeforeALaterSaleIsRefused() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "10");
        rec(b, Entry.Type.SALE, "2026-10-20", "S1", "10");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> rec(b, Entry.Type.SALE, "2026-10-10", "S1", "5"));
        assertTrue(e.getMessage().contains("#2"), "names the later sale that no longer fits: " + e.getMessage());
    }

    @Test
    void sameDayOrderDoesNotDependOnTypingOrder() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "2");
        // a delivery and a sale on one day, both typed in after a later sale that needs them
        rec(b, Entry.Type.DELIVER, "2026-10-04", "S1", "3");
        rec(b, Entry.Type.SALE, "2026-10-04", "S1", "4");
        assertEquals(1, b.ledger(null).position("O1", "S1").onHand());
        // the same day typed the other way round: sale first, then its delivery
        Book c = Fixtures.book();
        rec(c, Entry.Type.DELIVER, "2026-10-01", "S1", "2");
        assertThrows(IllegalStateException.class, () -> rec(c, Entry.Type.SALE, "2026-10-04", "S1", "4"));
        rec(c, Entry.Type.SALE, "2026-10-04", "S1", "2");
        rec(c, Entry.Type.DELIVER, "2026-10-04", "S1", "3");
        rec(c, Entry.Type.SALE, "2026-10-04", "S1", "2");
        assertEquals(1, c.ledger(null).position("O1", "S1").onHand());
    }

    @Test
    void lateRecordingGivesTheSameTotalsAsRecordingInOrder() {
        Book inOrder = Fixtures.book();
        rec(inOrder, Entry.Type.DELIVER, "2026-10-01", "S1", "10");
        rec(inOrder, Entry.Type.SALE, "2026-10-05", "S1", "4");
        rec(inOrder, Entry.Type.RETURN, "2026-10-20", "S1", "2");

        Book late = Fixtures.book();
        rec(late, Entry.Type.DELIVER, "2026-10-01", "S1", "10");
        rec(late, Entry.Type.SALE, "2026-10-05", "S1", "9");     // typed wrong
        rec(late, Entry.Type.RETURN, "2026-10-20", "S1", "1");
        correct(late, 2, Entry.Type.SALE, "2026-10-05", "S1", "4"); // corrected weeks later
        correct(late, 3, Entry.Type.RETURN, "2026-10-20", "S1", "2");

        Ledger.Position a = inOrder.ledger(null).position("O1", "S1");
        Ledger.Position c = late.ledger(null).position("O1", "S1");
        assertEquals(a.onHand(), c.onHand());
        assertEquals(a.sold(), c.sold());
        assertEquals(a.returned(), c.returned());
        Statement sa = Statement.of(inOrder, "O1", LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-31"), ZoneOffset.UTC);
        Statement sc = Statement.of(late, "O1", LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-31"), ZoneOffset.UTC);
        assertEquals(sa.gross, sc.gross);
        assertEquals(sa.closing(), sc.closing());
    }

    @Test
    void aCorrectionThatWouldBreakStockIsRefused() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "10");
        rec(b, Entry.Type.SALE, "2026-10-05", "S1", "8");
        assertThrows(IllegalStateException.class, () -> correct(b, 1, Entry.Type.DELIVER, "2026-10-01", "S1", "7"));
    }

    @Test
    void correctionsAndVoidsAreNewEntriesAndTheOriginalStaysVisible() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "10");
        rec(b, Entry.Type.SALE, "2026-10-05", "S1", "3");
        correct(b, 2, Entry.Type.SALE, "2026-10-05", "S1", "2");
        Ledger l = b.ledger(null);
        assertEquals(3, b.entries().size());
        assertEquals(3, l.replacedBy(2));
        assertEquals(2, l.position("O1", "S1").sold());

        b.record(new Book.Draft(Entry.Type.VOID, TODAY, "", "", "", "", "", "", "", "", "wrong outlet", 3), NOW, TODAY);
        assertEquals(0, b.ledger(null).position("O1", "S1").sold());
        assertEquals(4, b.entries().size());

        assertThrows(IllegalStateException.class, () -> correct(b, 2, Entry.Type.SALE, "2026-10-05", "S1", "1"), "already replaced");
        assertThrows(IllegalStateException.class, () -> correct(b, 4, Entry.Type.SALE, "2026-10-05", "S1", "1"), "a void");
        assertThrows(IllegalStateException.class, () -> correct(b, 1, Entry.Type.SALE, "2026-10-05", "S1", "1"), "kind changed");
        assertThrows(IllegalArgumentException.class, () -> b.record(new Book.Draft(Entry.Type.SALE, TODAY, "O1", "S1", "1", "", "", "", "", "",
                "", 1), NOW, TODAY), "a correction needs a reason");
    }

    @Test
    void oldestFirstAndWorstCaseBatches() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-09-01", "S1", "5");
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "5");
        rec(b, Entry.Type.SALE, "2026-10-15", "S1", "6");
        Ledger.Position p = b.ledger(null).position("O1", "S1");
        assertEquals(0, p.batches().get(0).fifoLeft());
        assertEquals(4, p.batches().get(1).fifoLeft());
        assertEquals(4, p.batches().get(0).lifoLeft(), "if the newest went first, 4 of the September pieces are still out");
        assertEquals(0, p.batches().get(1).lifoLeft());
    }

    @Test
    void aCountShowsTheDifferenceWithoutChangingTheBook() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "10");
        rec(b, Entry.Type.SALE, "2026-10-05", "S1", "3");
        rec(b, Entry.Type.COUNT, "2026-10-05", "S1", "6");
        Ledger.Position p = b.ledger(null).position("O1", "S1");
        assertEquals(7, p.onHand());
        assertEquals(-1, p.lastCountVariance());
        assertNull(b.ledger(LocalDate.parse("2026-10-04")).position("O1", "S1").lastCount());
    }
}
