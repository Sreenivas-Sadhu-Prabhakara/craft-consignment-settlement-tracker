package openmsme.consign.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Replays the movement log. Nothing is stored as a running total: stock per
 * outlet and SKU, the delivery batches still out, and the entries that count
 * are all derived here, every time, from the log.
 *
 * <p>Entries are replayed in the order things happened (event date, then a
 * fixed same-day order: deliveries, then sales and losses, then returns, then
 * counts), never in the order they were typed. So a sale typed in late, or a
 * correction recorded weeks after the fact, gives the same stock as if it had
 * been typed on the day.
 *
 * <p>Pieces leaving an outlet are taken from its delivery batches oldest-first
 * (FIFO), which is the tool's estimate of what is still there. Because the
 * outlet may in fact have sold the newest pieces, a second, worst-case
 * allocation (newest-first) is kept beside it for the 60-day check.
 */
public final class Ledger {

    /** One delivery of one SKU to one outlet, and how many of its pieces are still out. */
    public static final class Batch {
        public final Entry delivery;
        int fifoLeft;
        int lifoLeft;

        Batch(Entry delivery) {
            this.delivery = delivery;
            this.fifoLeft = delivery.qty();
            this.lifoLeft = delivery.qty();
        }

        /** Pieces still at the outlet if it sold its oldest first (the estimate). */
        public int fifoLeft() {
            return fifoLeft;
        }

        /** Pieces possibly still at the outlet if it sold its newest first (the worst case). */
        public int lifoLeft() {
            return lifoLeft;
        }
    }

    /** One SKU at one outlet. */
    public static final class Position {
        public final String outlet;
        public final String sku;
        int delivered;
        int sold;
        int returned;
        int lost;
        int onHand;
        final List<Batch> batches = new ArrayList<>();
        Entry lastCount;
        int lastCountBook;

        Position(String outlet, String sku) {
            this.outlet = outlet;
            this.sku = sku;
        }

        public int delivered() {
            return delivered;
        }

        public int sold() {
            return sold;
        }

        public int returned() {
            return returned;
        }

        public int lost() {
            return lost;
        }

        public int onHand() {
            return onHand;
        }

        public List<Batch> batches() {
            return batches;
        }

        /** The latest stock count, or null. */
        public Entry lastCount() {
            return lastCount;
        }

        /** Counted minus what the book said on the count date; 0 when there was no count. */
        public int lastCountVariance() {
            return lastCount == null ? 0 : lastCount.qty() - lastCountBook;
        }

        public int lastCountBook() {
            return lastCountBook;
        }
    }

    private final Map<String, Position> positions = new LinkedHashMap<>();
    private final List<Entry> effective = new ArrayList<>();
    private final Map<Integer, Integer> replacedBy = new HashMap<>();

    private Ledger() {
    }

    public static final Comparator<Entry> EVENT_ORDER = Comparator.comparing(Entry::date)
            .thenComparingInt(e -> e.type().sameDayOrder()).thenComparingInt(Entry::seq);

    /**
     * Replays every entry dated on or before {@code asOf} (all of them when null).
     *
     * @param describe turns an entry into words for an error message
     * @throws IllegalStateException naming the entry, if the log is inconsistent: a broken correction
     *                               chain, or stock that would go below zero at some point in time
     */
    public static Ledger replay(List<Entry> log, LocalDate asOf, Function<Entry, String> describe) {
        Ledger l = new Ledger();
        Map<Integer, Entry> bySeq = new HashMap<>();
        int last = 0;
        for (Entry e : log) {
            if (e.seq() <= last) {
                throw new IllegalStateException("entry #" + e.seq() + " is out of order in the log (after #" + last + ")");
            }
            last = e.seq();
            bySeq.put(e.seq(), e);
            if (e.replaces() != 0) {
                Entry target = bySeq.get(e.replaces());
                if (target == null) {
                    throw new IllegalStateException("entry #" + e.seq() + " corrects #" + e.replaces() + ", which is not an earlier entry");
                }
                if (target.type() == Entry.Type.VOID) {
                    throw new IllegalStateException("#" + target.seq() + " is itself a void and cannot be corrected or voided;"
                            + " record the entry again instead");
                }
                if (e.type() != Entry.Type.VOID && e.type() != target.type()) {
                    throw new IllegalStateException("a correction must be the same kind of entry as the one it corrects: #"
                            + target.seq() + " is " + target.type().label().toLowerCase() + ", not "
                            + e.type().label().toLowerCase() + ". Void it and record a new entry instead");
                }
                Integer already = l.replacedBy.putIfAbsent(target.seq(), e.seq());
                if (already != null) {
                    throw new IllegalStateException("#" + target.seq() + " was already corrected or voided by #" + already
                            + "; correct #" + already + " instead");
                }
            } else if (e.type() == Entry.Type.VOID) {
                throw new IllegalStateException("void entry #" + e.seq() + " does not say which entry it voids");
            }
        }
        for (Entry e : log) {
            if (e.type() != Entry.Type.VOID && !l.replacedBy.containsKey(e.seq()) && (asOf == null || !e.date().isAfter(asOf))) {
                l.effective.add(e);
            }
        }
        l.effective.sort(EVENT_ORDER);
        for (Entry e : l.effective) {
            if (!e.type().needsSku()) {
                continue;
            }
            Position p = l.positions.computeIfAbsent(e.outlet() + "|" + e.sku(), k -> new Position(e.outlet(), e.sku()));
            switch (e.type()) {
                case DELIVER -> {
                    p.delivered += e.qty();
                    p.onHand += e.qty();
                    p.batches.add(new Batch(e));
                }
                case SALE, RETURN, LOSS -> {
                    if (e.qty() > p.onHand) {
                        throw new IllegalStateException(describe.apply(e) + " would take the outlet's stock below zero: on "
                                + e.date() + " it holds only " + p.onHand + " of that SKU by this log (in date order)."
                                + " Record the missing delivery first, or check the quantity.");
                    }
                    p.onHand -= e.qty();
                    if (e.type() == Entry.Type.SALE) {
                        p.sold += e.qty();
                    } else if (e.type() == Entry.Type.RETURN) {
                        p.returned += e.qty();
                    } else {
                        p.lost += e.qty();
                    }
                    take(p.batches, e.qty(), true);
                    take(p.batches, e.qty(), false);
                }
                case COUNT -> {
                    p.lastCount = e;
                    p.lastCountBook = p.onHand;
                }
                default -> throw new IllegalStateException("unreachable");
            }
        }
        return l;
    }

    private static void take(List<Batch> batches, int qty, boolean oldestFirst) {
        int left = qty;
        for (int k = 0; k < batches.size() && left > 0; k++) {
            Batch b = batches.get(oldestFirst ? k : batches.size() - 1 - k);
            int have = oldestFirst ? b.fifoLeft : b.lifoLeft;
            int t = Math.min(have, left);
            if (oldestFirst) {
                b.fifoLeft -= t;
            } else {
                b.lifoLeft -= t;
            }
            left -= t;
        }
    }

    /** Entries that count, in event order (voids and replaced originals left out). */
    public List<Entry> effective() {
        return effective;
    }

    /** The seq of the entry that corrected or voided {@code seq}, or null. */
    public Integer replacedBy(int seq) {
        return replacedBy.get(seq);
    }

    public Position position(String outlet, String sku) {
        Position p = positions.get(outlet + "|" + sku);
        return p == null ? new Position(outlet, sku) : p;
    }

    public List<Position> positions() {
        return new ArrayList<>(positions.values());
    }

    public List<Position> positionsAt(String outlet) {
        List<Position> out = new ArrayList<>();
        for (Position p : positions.values()) {
            if (p.outlet.equals(outlet)) {
                out.add(p);
            }
        }
        return out;
    }
}
