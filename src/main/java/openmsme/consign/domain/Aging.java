package openmsme.consign.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Ages every delivery batch still (or possibly still) at an outlet against the
 * deemed-sale period: Tax Code Sec. 106(B)(3) treats consigned goods not sold
 * within 60 days of the date consigned as sold, for a VAT-registered seller.
 *
 * <p>Each batch is aged from its own delivery date, never from a SKU's latest
 * delivery. The deemed-sale day is delivery date + the period; pieces still out
 * after that day are PAST, and from {@code warnBeforeDays} before it they are
 * SOON. Two answers per batch: the estimate (the outlet sold its oldest pieces
 * first) and the worst case (it sold its newest first).
 */
public final class Aging {

    private Aging() {
    }

    public enum Status {
        NONE("none left"), OK("within period"), SOON("deemed-sale day near"), PAST("past deemed-sale day");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record Row(String outlet, String sku, Entry delivery, int left, int worstLeft, long ageDays, LocalDate deemedDay,
            Status status, Status worst) {
    }

    /** Rows for one outlet, or every outlet when {@code outletId} is null, as of {@code asOf}. */
    public static List<Row> rows(Book book, Ledger ledger, LocalDate asOf, String outletId) {
        Settings st = book.settings();
        List<Row> out = new ArrayList<>();
        for (Ledger.Position p : ledger.positions()) {
            if (outletId != null && !p.outlet.equals(outletId)) {
                continue;
            }
            for (Ledger.Batch b : p.batches()) {
                if (b.fifoLeft() == 0 && b.lifoLeft() == 0) {
                    continue;
                }
                LocalDate d = b.delivery.date();
                LocalDate deemed = d.plusDays(st.deemedSaleDays());
                out.add(new Row(p.outlet, p.sku, b.delivery, b.fifoLeft(), b.lifoLeft(), ChronoUnit.DAYS.between(d, asOf), deemed,
                        status(b.fifoLeft(), asOf, deemed, st.warnBeforeDays()), status(b.lifoLeft(), asOf, deemed, st.warnBeforeDays())));
            }
        }
        out.sort((x, y) -> Long.compare(y.ageDays(), x.ageDays()));
        return out;
    }

    static Status status(int left, LocalDate asOf, LocalDate deemed, int warnBefore) {
        if (left == 0) {
            return Status.NONE;
        }
        if (asOf.isAfter(deemed)) {
            return Status.PAST;
        }
        if (!asOf.isBefore(deemed.minusDays(warnBefore))) {
            return Status.SOON;
        }
        return Status.OK;
    }
}
