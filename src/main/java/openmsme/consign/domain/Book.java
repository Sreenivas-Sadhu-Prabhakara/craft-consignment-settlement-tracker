package openmsme.consign.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Everything the tool keeps: the maker's settings, outlets, SKUs and the
 * append-only movement log. Outlets and SKUs can be edited (their current
 * price, rate and cost only pre-fill new entries); entries can only be added.
 */
public final class Book {

    private Settings settings = Settings.defaults();
    private final List<Outlet> outlets = new ArrayList<>();
    private final List<Sku> skus = new ArrayList<>();
    private final List<Entry> entries = new ArrayList<>();

    /** What a person typed for a new entry; blanks mean "use the current outlet or SKU figure". */
    public record Draft(Entry.Type type, LocalDate date, String outlet, String sku, String qty, String amount,
            String cwt, String rate, String unitCost, String ref, String note, int replaces) {
    }

    public Settings settings() {
        return settings;
    }

    public void setSettings(Settings s) {
        settings = s;
    }

    public List<Outlet> outlets() {
        return Collections.unmodifiableList(outlets);
    }

    public List<Sku> skus() {
        return Collections.unmodifiableList(skus);
    }

    public List<Entry> entries() {
        return Collections.unmodifiableList(entries);
    }

    /** Lower case with every space and punctuation mark removed: "Go Lokal! SM-North" and "golokal sm north" are one. */
    public static String key(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    // ---------- outlets ----------

    public Outlet outlet(String id) {
        for (Outlet o : outlets) {
            if (o.id().equals(id)) {
                return o;
            }
        }
        throw new IllegalArgumentException("no outlet '" + id + "'");
    }

    public Outlet saveOutlet(String id, String name, Outlet.Kind kind, String rate, String notes) {
        String n = clean(name, "outlet name");
        for (Outlet o : outlets) {
            if (!o.id().equals(id) && key(o.name()).equals(key(n))) {
                throw new IllegalArgumentException("'" + n + "' looks the same as the outlet '" + o.name()
                        + "' already here (spaces, case and punctuation ignored). Use that one, or name this one differently.");
            }
        }
        int bp = Money.parsePercent(rate, "commission");
        if (id == null || id.isBlank()) {
            Outlet o = new Outlet("O" + (outlets.size() + 1), n, kind, bp, trim(notes));
            outlets.add(o);
            return o;
        }
        Outlet old = outlet(id);
        Outlet o = new Outlet(old.id(), n, kind, bp, trim(notes));
        outlets.set(outlets.indexOf(old), o);
        return o;
    }

    // ---------- SKUs ----------

    public Sku sku(String id) {
        for (Sku s : skus) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        throw new IllegalArgumentException("no SKU '" + id + "'");
    }

    public Sku saveSku(String id, String code, String name, String srp, String unitCost) {
        String c = clean(code, "SKU code");
        for (Sku s : skus) {
            if (!s.id().equals(id) && key(s.code()).equals(key(c))) {
                throw new IllegalArgumentException("'" + c + "' looks the same as the SKU code '" + s.code() + "' ("
                        + s.name() + ") already here (spaces, case and punctuation ignored).");
            }
        }
        long price = Money.parsePeso(srp, "retail price");
        if (price == 0) {
            throw new IllegalArgumentException("retail price must be more than zero");
        }
        Long cost = unitCost == null || unitCost.isBlank() ? null : Money.parsePeso(unitCost, "unit cost");
        if (id == null || id.isBlank()) {
            Sku s = new Sku("S" + (skus.size() + 1), c, trim(name), price, cost);
            skus.add(s);
            return s;
        }
        Sku old = sku(id);
        Sku s = new Sku(old.id(), c, trim(name), price, cost);
        skus.set(skus.indexOf(old), s);
        return s;
    }

    // ---------- the log ----------

    /** Adds one entry after checking it and replaying the whole log with it; refuses anything inconsistent. */
    public Entry record(Draft d, Instant now, LocalDate today) {
        if (d.type() == null) {
            throw new IllegalArgumentException("choose what happened");
        }
        if (d.date() == null) {
            throw new IllegalArgumentException("the date it happened is missing");
        }
        if (d.date().isAfter(today)) {
            throw new IllegalArgumentException("the date " + d.date() + " is in the future (today is " + today + ")");
        }
        int seq = entries.isEmpty() ? 1 : entries.get(entries.size() - 1).seq() + 1;
        String note = trim(d.note());
        Entry e;
        if (d.replaces() != 0 && note.isEmpty()) {
            throw new IllegalArgumentException("say why #" + d.replaces() + " is being corrected or voided");
        }
        if (d.type() == Entry.Type.VOID) {
            Entry t = entry(d.replaces());
            e = new Entry(seq, Entry.Type.VOID, now.toString(), d.date(), t.outlet(), t.sku(), 0, 0, 0, 0, null,
                    trim(d.ref()), note, d.replaces());
        } else {
            Outlet o = outlet(d.outlet());
            Sku s = d.type().needsSku() ? sku(d.sku()) : null;
            int qty = 0;
            long amount = 0;
            long cwt = 0;
            int rate = 0;
            Long cost = null;
            switch (d.type()) {
                case DELIVER, RETURN -> qty = Money.parsePieces(d.qty(), "pieces", false);
                case SALE -> {
                    qty = Money.parsePieces(d.qty(), "pieces sold", false);
                    amount = blank(d.amount()) ? Math.multiplyExact(s.srp(), (long) qty) : Money.parsePeso(d.amount(), "gross sales");
                    if (amount == 0) {
                        throw new IllegalArgumentException("gross sales of a sale must be more than zero");
                    }
                    rate = blank(d.rate()) ? o.commissionBp() : Money.parsePercent(d.rate(), "commission");
                    cost = blank(d.unitCost()) ? s.unitCost() : Long.valueOf(Money.parsePeso(d.unitCost(), "unit cost"));
                }
                case LOSS -> {
                    qty = Money.parsePieces(d.qty(), "pieces lost or damaged", false);
                    amount = blank(d.amount()) ? 0 : Money.parsePeso(d.amount(), "amount charged to the outlet");
                    cost = blank(d.unitCost()) ? s.unitCost() : Long.valueOf(Money.parsePeso(d.unitCost(), "unit cost"));
                }
                case COUNT -> qty = Money.parsePieces(d.qty(), "pieces counted", true);
                case PAYMENT -> {
                    amount = blank(d.amount()) ? 0 : Money.parsePeso(d.amount(), "cash received");
                    cwt = blank(d.cwt()) ? 0 : Money.parsePeso(d.cwt(), "withholding tax");
                    if (amount + cwt == 0) {
                        throw new IllegalArgumentException("a payment needs cash received or withholding tax, or both");
                    }
                }
                case REPORT -> {
                    // the date is the last day the outlet's sales report covers
                }
                default -> throw new IllegalStateException("unreachable");
            }
            e = new Entry(seq, d.type(), now.toString(), d.date(), o.id(), s == null ? "" : s.id(), qty, amount, cwt, rate,
                    cost, trim(d.ref()), note, d.replaces());
        }
        checkFigures(e, "this entry");
        List<Entry> candidate = new ArrayList<>(entries);
        candidate.add(e);
        Ledger.replay(candidate, null, this::describe);
        entries.add(e);
        return e;
    }

    public Entry entry(int seq) {
        for (Entry e : entries) {
            if (e.seq() == seq) {
                return e;
            }
        }
        throw new IllegalArgumentException("no entry #" + seq);
    }

    /** Loads a saved entry as it is; the caller replays the whole log afterwards. */
    public void restore(Entry e) {
        checkFigures(e, "entry #" + e.seq());
        entries.add(e);
    }

    /**
     * Refuses an entry whose figures the statements cannot be worked out from, before it reaches the log
     * or when a saved file is read back. Otherwise it would be saved and then break every page that reads it.
     */
    static void checkFigures(Entry e, String which) {
        if (e.qty() < 0 || e.amount() < 0 || e.cwt() < 0 || e.rateBp() < 0 || e.rateBp() > 10000
                || (e.unitCost() != null && e.unitCost() < 0)) {
            throw new IllegalArgumentException(which + " holds a negative figure or a commission above 100%");
        }
        try {
            Instant.parse(e.recorded());
            Money.commission(e.amount(), e.rateBp());
            Math.addExact(e.amount(), e.cwt());
            if (e.unitCost() != null) {
                Math.multiplyExact(e.unitCost(), (long) e.qty());
            }
        } catch (ArithmeticException x) {
            throw new IllegalArgumentException(which + ": the amount is too large to work with. Check it for extra digits");
        } catch (java.time.format.DateTimeParseException x) {
            throw new IllegalArgumentException(which + ": its recording time '" + e.recorded() + "' is not a time");
        }
    }

    public void restoreOutlet(Outlet o) {
        outlets.add(o);
    }

    public void restoreSku(Sku s) {
        skus.add(s);
    }

    public Ledger ledger(LocalDate asOf) {
        return Ledger.replay(entries, asOf, this::describe);
    }

    /** "#7 Sold by outlet: 5 pcs of BAG-01 at Go Lokal! Megamall on 2026-03-02". */
    public String describe(Entry e) {
        StringBuilder b = new StringBuilder("#").append(e.seq()).append(' ').append(e.type().label());
        String outletName = outlets.stream().filter(o -> o.id().equals(e.outlet())).map(Outlet::name).findFirst().orElse(e.outlet());
        if (e.type().needsSku()) {
            String code = skus.stream().filter(s -> s.id().equals(e.sku())).map(Sku::code).findFirst().orElse(e.sku());
            b.append(": ").append(e.qty()).append(" pcs of ").append(code).append(" at ");
        } else {
            b.append(": ");
        }
        return b.append(outletName).append(" on ").append(e.date()).toString();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String clean(String s, String what) {
        String t = trim(s);
        if (key(t).isEmpty()) {
            throw new IllegalArgumentException(what + " needs at least one letter or digit");
        }
        if (t.length() > 120) {
            throw new IllegalArgumentException(what + " is longer than 120 characters");
        }
        return t;
    }
}
