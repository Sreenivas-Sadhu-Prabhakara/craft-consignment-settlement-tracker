package openmsme.consign.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import openmsme.consign.domain.Book;
import openmsme.consign.domain.Entry;
import openmsme.consign.domain.Outlet;

class StoreTest {

    @TempDir
    Path dir;

    private static final Instant NOW = Instant.parse("2026-12-29T02:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);

    private static void seed(Store s) throws IOException {
        s.update(b -> {
            b.saveOutlet("", "OTOP Hub Test", Outlet.Kind.OTOP_HUB, "25", "");
            b.saveSku("", "BSK-1", "Rattan basket", "899.50", "");
            b.record(new Book.Draft(Entry.Type.DELIVER, LocalDate.parse("2026-12-01"), "O1", "S1", "12", "", "", "", "", "DR-7", "", 0), NOW, TODAY);
            b.record(new Book.Draft(Entry.Type.SALE, LocalDate.parse("2026-12-10"), "O1", "S1", "5", "", "", "", "", "", "", 0), NOW, TODAY);
        });
    }

    @Test
    void openingAMissingFileCreatesNothing() throws IOException {
        Path f = dir.resolve("data.json");
        Store s = Store.open(f);
        assertEquals(0, (int) s.read(b -> b.entries().size()));
        assertFalse(Files.exists(f));
    }

    @Test
    void everythingSurvivesASaveAndReload() throws IOException {
        Path f = dir.resolve("data.json");
        seed(Store.open(f));
        Store again = Store.open(f);
        assertEquals(2, (int) again.read(b -> b.entries().size()));
        assertEquals(7, (int) again.read(b -> b.ledger(null).position("O1", "S1").onHand()));
        assertEquals(449750L, (long) again.read(b -> b.entries().get(1).amount()));
        org.junit.jupiter.api.Assertions.assertNull(again.read(b -> b.entries().get(1).unitCost()));
        assertEquals("DR-7", again.read(b -> b.entries().get(0).ref()));
    }

    @Test
    void anEmptyCutOffOrForeignFileIsRefusedNotOpenedAsEmpty() throws IOException {
        Path f = dir.resolve("data.json");
        seed(Store.open(f));
        String good = Files.readString(f);
        for (String bad : new String[] {"", "  \n", good.substring(0, good.length() / 2), "{\"format\":\"something else\"}", "[]"}) {
            Files.writeString(f, bad);
            IOException e = assertThrows(IOException.class, () -> Store.open(f), bad);
            assertTrue(e.getMessage().contains("could not be read"), e.getMessage());
        }
        assertEquals("[]", Files.readString(f), "the refused file is left as it was");
    }

    @Test
    void aHandEditedLogThatDoesNotAddUpIsRefused() throws IOException {
        Path f = dir.resolve("data.json");
        seed(Store.open(f));
        Files.writeString(f, Files.readString(f).replace("\"qty\": 12", "\"qty\": 2"));
        IOException e = assertThrows(IOException.class, () -> Store.open(f));
        assertTrue(e.getMessage().contains("does not add up"), e.getMessage());
    }

    @Test
    void aRefusedChangeLeavesMemoryAndDiskAsTheyWere() throws IOException {
        Path f = dir.resolve("data.json");
        Store s = Store.open(f);
        seed(s);
        String before = Files.readString(f);
        assertThrows(IllegalStateException.class, () -> s.update(b -> b.record(new Book.Draft(Entry.Type.SALE,
                LocalDate.parse("2026-12-11"), "O1", "S1", "8", "", "", "", "", "", "", 0), NOW, TODAY)));
        assertEquals(2, (int) s.read(b -> b.entries().size()));
        assertEquals(before, Files.readString(f));
    }

    @Test
    void aHandEditedFigureTheToolCannotWorkWithIsRefusedAtStartUp() throws IOException {
        Path f = dir.resolve("data.json");
        seed(Store.open(f));
        String good = Files.readString(f);
        for (String bad : new String[] {good.replace("\"amount\": 449750", "\"amount\": -449750"),
                good.replace("\"rateBp\": 2500", "\"rateBp\": 99999"),
                good.replaceFirst("\"recorded\": \"[^\"]*\"", "\"recorded\": \"yesterday\""),
                good.replace("\"amount\": 449750", "\"amount\": 999999999999999999")}) {
            assertFalse(bad.equals(good), "the edit applied");
            Files.writeString(f, bad);
            IOException e = assertThrows(IOException.class, () -> Store.open(f));
            assertTrue(e.getMessage().contains("could not be read"), e.getMessage());
        }
    }
}
