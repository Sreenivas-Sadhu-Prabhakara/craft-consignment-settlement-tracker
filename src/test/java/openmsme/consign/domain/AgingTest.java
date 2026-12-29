package openmsme.consign.domain;

import static openmsme.consign.domain.Fixtures.rec;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class AgingTest {

    private static Aging.Row only(Book b, String asOf) {
        LocalDate d = LocalDate.parse(asOf);
        List<Aging.Row> rows = Aging.rows(b, b.ledger(d), d, null);
        assertEquals(1, rows.size());
        return rows.get(0);
    }

    @Test
    void theDeemedSaleDayIsSixtyDaysAfterDeliveryAndWarningStartsFifteenBefore() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-01-01", "S1", "5");
        assertEquals(LocalDate.parse("2026-03-02"), only(b, "2026-01-01").deemedDay());
        assertEquals(Aging.Status.OK, only(b, "2026-02-14").status());
        assertEquals(Aging.Status.SOON, only(b, "2026-02-15").status());
        assertEquals(Aging.Status.SOON, only(b, "2026-03-02").status());
        assertEquals(Aging.Status.PAST, only(b, "2026-03-03").status());
        assertEquals(61, only(b, "2026-03-03").ageDays());
    }

    @Test
    void eachBatchIsAgedFromItsOwnDeliveryNotTheLatestOne() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-09-01", "S1", "5");
        rec(b, Entry.Type.DELIVER, "2026-12-01", "S1", "5");
        List<Aging.Row> rows = Aging.rows(b, b.ledger(Fixtures.TODAY), Fixtures.TODAY, null);
        assertEquals(2, rows.size());
        assertEquals(Aging.Status.PAST, rows.get(0).status());
        assertEquals(LocalDate.parse("2026-09-01"), rows.get(0).delivery().date());
        assertEquals(Aging.Status.OK, rows.get(1).status());
    }

    @Test
    void theWorstCaseFlagsOldPiecesTheEstimateCallsSold() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-09-01", "S1", "5");
        rec(b, Entry.Type.DELIVER, "2026-12-20", "S1", "5");
        rec(b, Entry.Type.SALE, "2026-12-22", "S1", "5");
        List<Aging.Row> rows = Aging.rows(b, b.ledger(Fixtures.TODAY), Fixtures.TODAY, null);
        Aging.Row sept = rows.get(0);
        assertEquals(Aging.Status.NONE, sept.status());
        assertEquals(Aging.Status.PAST, sept.worst());
        assertEquals(5, sept.worstLeft());
    }

    @Test
    void aChangedPeriodSetting() {
        Book b = Fixtures.book();
        rec(b, Entry.Type.DELIVER, "2026-01-01", "S1", "5");
        b.setSettings(new Settings("", Settings.Vat.VAT, Settings.Size.MICRO, 30, 0));
        assertEquals(Aging.Status.PAST, only(b, "2026-02-01").status());
        assertEquals(Aging.Status.SOON, only(b, "2026-01-31").status());
        assertEquals(Aging.Status.OK, only(b, "2026-01-30").status());
    }
}
