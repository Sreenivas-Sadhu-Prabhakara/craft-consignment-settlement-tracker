package openmsme.consign.domain;

import java.time.Instant;
import java.time.LocalDate;

/** A made-up crafter with one outlet and two SKUs; every figure here is invented for tests. */
final class Fixtures {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 29);
    static final Instant NOW = Instant.parse("2026-12-29T02:00:00Z");

    private Fixtures() {
    }

    static Book book() {
        Book b = new Book();
        b.saveOutlet("", "Go Lokal! Test Store", Outlet.Kind.GO_LOKAL, "22.5", "");
        b.saveSku("", "BAG-01", "Abaca tote", "1,250.00", "480");
        b.saveSku("", "MAT-02", "Banig placemat", "349.75", "");
        return b;
    }

    static Entry rec(Book b, Entry.Type t, String date, String sku, String qty) {
        return b.record(new Book.Draft(t, LocalDate.parse(date), "O1", sku, qty, "", "", "", "", "", "", 0), NOW, TODAY);
    }

    static Entry pay(Book b, String date, String cash, String cwt) {
        return b.record(new Book.Draft(Entry.Type.PAYMENT, LocalDate.parse(date), "O1", "", "", cash, cwt, "", "", "OR-1", "", 0), NOW, TODAY);
    }

    /** The worked example also printed on the docs page. */
    static Book worked() {
        Book b = book();
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "10");
        rec(b, Entry.Type.DELIVER, "2026-10-01", "S2", "20");
        rec(b, Entry.Type.SALE, "2026-10-20", "S1", "3");
        rec(b, Entry.Type.SALE, "2026-10-20", "S2", "7");
        rec(b, Entry.Type.REPORT, "2026-10-31", "", "");
        pay(b, "2026-11-05", "4,000.00", "48.04");
        return b;
    }
}
