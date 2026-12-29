package openmsme.consign.app;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import openmsme.consign.domain.Book;
import openmsme.consign.domain.Entry;
import openmsme.consign.domain.Outlet;
import openmsme.consign.domain.Settings;
import openmsme.consign.domain.Sku;

/** Turns the book into plain JSON values and back. Reading is strict: a field of the wrong kind is an error, never a default. */
final class Codec {

    static final int VERSION = 1;

    private Codec() {
    }

    // ---------- writing ----------

    static Map<String, Object> book(Book b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", "craft-consignment-settlement-tracker");
        m.put("version", VERSION);
        m.put("settings", settings(b.settings()));
        List<Object> os = new ArrayList<>();
        b.outlets().forEach(o -> os.add(outlet(o)));
        m.put("outlets", os);
        List<Object> ss = new ArrayList<>();
        b.skus().forEach(s -> ss.add(sku(s)));
        m.put("skus", ss);
        List<Object> es = new ArrayList<>();
        b.entries().forEach(e -> es.add(entry(e)));
        m.put("entries", es);
        return m;
    }

    static Map<String, Object> settings(Settings s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("makerName", s.makerName());
        m.put("vat", s.vat().name());
        m.put("size", s.size().name());
        m.put("deemedSaleDays", s.deemedSaleDays());
        m.put("warnBeforeDays", s.warnBeforeDays());
        return m;
    }

    static Map<String, Object> outlet(Outlet o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.id());
        m.put("name", o.name());
        m.put("kind", o.kind().name());
        m.put("commissionBp", o.commissionBp());
        m.put("notes", o.notes());
        return m;
    }

    static Map<String, Object> sku(Sku s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.id());
        m.put("code", s.code());
        m.put("name", s.name());
        m.put("srp", s.srp());
        m.put("unitCost", s.unitCost());
        return m;
    }

    static Map<String, Object> entry(Entry e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("seq", e.seq());
        m.put("type", e.type().name());
        m.put("recorded", e.recorded());
        m.put("date", e.date().toString());
        m.put("outlet", e.outlet());
        m.put("sku", e.sku());
        m.put("qty", e.qty());
        m.put("amount", e.amount());
        m.put("cwt", e.cwt());
        m.put("rateBp", e.rateBp());
        m.put("unitCost", e.unitCost());
        m.put("ref", e.ref());
        m.put("note", e.note());
        m.put("replaces", e.replaces());
        return m;
    }

    // ---------- reading ----------

    static Book book(Map<String, Object> m) {
        if (!"craft-consignment-settlement-tracker".equals(m.get("format"))) {
            throw new IllegalArgumentException("this is not a Craft Consignment Settlement Tracker data file");
        }
        long v = lng(m, "version");
        if (v != VERSION) {
            throw new IllegalArgumentException("data file version " + v + " is not one this build reads (it reads " + VERSION + ")");
        }
        Book b = new Book();
        Map<String, Object> s = obj(m, "settings");
        b.setSettings(new Settings(str(s, "makerName"), Settings.Vat.parse(str(s, "vat")), Settings.Size.parse(str(s, "size")),
                (int) lng(s, "deemedSaleDays"), (int) lng(s, "warnBeforeDays")));
        for (Map<String, Object> o : list(m, "outlets")) {
            b.restoreOutlet(new Outlet(str(o, "id"), str(o, "name"), Outlet.Kind.parse(str(o, "kind")), (int) lng(o, "commissionBp"),
                    str(o, "notes")));
        }
        for (Map<String, Object> k : list(m, "skus")) {
            b.restoreSku(new Sku(str(k, "id"), str(k, "code"), str(k, "name"), lng(k, "srp"), optLng(k, "unitCost")));
        }
        for (Map<String, Object> e : list(m, "entries")) {
            Entry en = new Entry((int) lng(e, "seq"), Entry.Type.parse(str(e, "type")), str(e, "recorded"), date(e, "date"),
                    str(e, "outlet"), str(e, "sku"), (int) lng(e, "qty"), lng(e, "amount"), lng(e, "cwt"), (int) lng(e, "rateBp"),
                    optLng(e, "unitCost"), str(e, "ref"), str(e, "note"), (int) lng(e, "replaces"));
            b.outlet(en.outlet());
            if (!en.sku().isEmpty()) {
                b.sku(en.sku());
            }
            b.restore(en);
        }
        try {
            b.ledger(null);
        } catch (IllegalStateException e) {
            throw new IllegalArgumentException("the movement log does not add up: " + e.getMessage(), e);
        }
        return b;
    }

    static String str(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) {
            return "";
        }
        if (v instanceof String s) {
            return s;
        }
        if (v instanceof BigDecimal d) {
            return d.toPlainString();
        }
        throw new IllegalArgumentException("'" + k + "' must be text");
    }

    static long lng(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (!(v instanceof BigDecimal d)) {
            throw new IllegalArgumentException("'" + k + "' must be a number");
        }
        try {
            return d.longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("'" + k + "' must be a whole number");
        }
    }

    static Long optLng(Map<String, Object> m, String k) {
        return m.get(k) == null ? null : lng(m, k);
    }

    static int optInt(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null || "".equals(v)) {
            return 0;
        }
        if (v instanceof String s) {
            try {
                return Integer.parseInt(s.trim().replaceFirst("^#", ""));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("'" + k + "' must be an entry number");
            }
        }
        return (int) lng(m, k);
    }

    static LocalDate date(Map<String, Object> m, String k) {
        String s = str(m, k).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("'" + s + "' is not a date (YYYY-MM-DD)");
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> obj(Map<String, Object> m, String k) {
        if (!(m.get(k) instanceof Map)) {
            throw new IllegalArgumentException("'" + k + "' is missing");
        }
        return (Map<String, Object>) m.get(k);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> list(Map<String, Object> m, String k) {
        if (!(m.get(k) instanceof List<?> l)) {
            throw new IllegalArgumentException("'" + k + "' is missing");
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : l) {
            if (!(o instanceof Map)) {
                throw new IllegalArgumentException("an item of '" + k + "' is not an object");
            }
            out.add((Map<String, Object>) o);
        }
        return out;
    }
}
