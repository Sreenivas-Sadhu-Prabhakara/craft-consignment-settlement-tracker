package openmsme.consign.domain;

import static openmsme.consign.domain.Fixtures.NOW;
import static openmsme.consign.domain.Fixtures.TODAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BookTest {

    @Test
    void lookAlikeOutletNamesAndSkuCodesAreRefused() {
        Book b = Fixtures.book();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> b.saveOutlet("", "go lokal test-store", Outlet.Kind.GO_LOKAL, "20", ""));
        assertTrue(e.getMessage().contains("Go Lokal! Test Store"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> b.saveSku("", "bag 01", "", "10", ""));
        b.saveOutlet("O1", "Go Lokal Test Store", Outlet.Kind.GO_LOKAL, "22.5", ""); // renaming itself is fine
        assertThrows(IllegalArgumentException.class, () -> b.saveOutlet("", "!!!", Outlet.Kind.OTHER, "20", ""));
    }

    @Test
    void anOutletNeedsARateAndASkuNeedsAPrice() {
        Book b = new Book();
        assertThrows(IllegalArgumentException.class, () -> b.saveOutlet("", "A", Outlet.Kind.OTHER, "", ""));
        assertThrows(IllegalArgumentException.class, () -> b.saveSku("", "A", "", "0", ""));
        assertThrows(IllegalArgumentException.class, () -> b.saveSku("", "A", "", "1,5", ""));
        assertNull(b.saveSku("", "A", "", "10", "").unitCost());
    }

    @Test
    void blanksTakeTheCurrentFiguresAndTypedOnesWin() {
        Book b = Fixtures.book();
        Fixtures.rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "5");
        Entry a = Fixtures.rec(b, Entry.Type.SALE, "2026-10-02", "S1", "2");
        assertEquals(250000, a.amount());
        assertEquals(2250, a.rateBp());
        assertEquals(48000L, a.unitCost());
        Entry t = b.record(new Book.Draft(Entry.Type.SALE, TODAY, "O1", "S1", "1", "1,100", "", "20", "500", "", "", 0), NOW, TODAY);
        assertEquals(110000, t.amount());
        assertEquals(2000, t.rateBp());
        assertEquals(50000L, t.unitCost());
    }

    @Test
    void entriesAreCheckedForWhatTheyNeed() {
        Book b = Fixtures.book();
        assertThrows(IllegalArgumentException.class, () -> Fixtures.rec(b, Entry.Type.DELIVER, "2026-12-30", "S1", "1"), "future");
        assertThrows(IllegalArgumentException.class, () -> Fixtures.rec(b, Entry.Type.DELIVER, "2026-10-01", "S1", "0"));
        assertThrows(IllegalArgumentException.class, () -> Fixtures.rec(b, Entry.Type.DELIVER, "2026-10-01", "", "1"));
        assertThrows(IllegalArgumentException.class, () -> Fixtures.pay(b, "2026-10-01", "", ""));
        assertThrows(IllegalArgumentException.class, () -> Fixtures.pay(b, "2026-10-01", "80,50", ""));
        assertThrows(IllegalArgumentException.class, () -> b.record(new Book.Draft(Entry.Type.VOID, TODAY, "", "", "", "", "", "", "", "",
                "why", 0), NOW, TODAY));
        assertThrows(IllegalArgumentException.class, () -> Entry.Type.parse("SOLD"));
        assertEquals(0, b.entries().size());
    }
}
