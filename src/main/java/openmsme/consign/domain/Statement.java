package openmsme.consign.domain;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * The settlement statement for one outlet and one period, derived from the log.
 *
 * <p>Money: each sale line's commission is its gross times the rate copied into
 * that entry, rounded half up to the centavo; the statement totals are sums of
 * the rounded lines. What the outlet owes = gross - commission + amounts charged
 * for lost pieces. Paid = cash received + withholding tax the outlet kept (which
 * needs its BIR Form 2307). Gross sales are never reduced by withholding.
 */
public final class Statement {

    public record SaleLine(Entry entry, long gross, long commission, long net, Long cost) {
    }

    public final Outlet outlet;
    public final LocalDate from;
    public final LocalDate to;
    public final List<SaleLine> sales = new ArrayList<>();
    public final List<Entry> returns = new ArrayList<>();
    public final List<Entry> losses = new ArrayList<>();
    public final List<Entry> deliveries = new ArrayList<>();
    public final List<Entry> payments = new ArrayList<>();
    public final List<Ledger.Position> stockAtEnd;
    public final List<Aging.Row> aging;
    public final List<String> warnings = new ArrayList<>();
    public long opening;
    public long gross;
    public long commission;
    public long net;
    public long charges;
    public long cash;
    public long cwt;
    public int piecesSold;
    public long costOfSold;
    public long costOfLost;
    /** Sale and loss lines in the period with no unit cost; when more than 0 the margin is not computed. */
    public int linesWithoutCost;
    /** Last day covered by an outlet sales report, or null when none was recorded. */
    public LocalDate reportedThrough;

    private Statement(Outlet outlet, LocalDate from, LocalDate to, List<Ledger.Position> stockAtEnd, List<Aging.Row> aging) {
        this.outlet = outlet;
        this.from = from;
        this.to = to;
        this.stockAtEnd = stockAtEnd;
        this.aging = aging;
    }

    /** What the outlet owes for the period. */
    public long due() {
        return net + charges;
    }

    public long paid() {
        return cash + cwt;
    }

    /** Balance the outlet owes at the end of the period; negative means it has paid more than is due. */
    public long closing() {
        return opening + due() - paid();
    }

    /** Net proceeds minus the cost of pieces sold and lost; null when a line has no cost. */
    public Long margin() {
        return linesWithoutCost > 0 ? null : due() - costOfSold - costOfLost;
    }

    public static Statement of(Book book, String outletId, LocalDate from, LocalDate to, ZoneId zone) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("choose the period's first and last day");
        }
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("the period starts (" + from + ") after it ends (" + to + ")");
        }
        Outlet o = book.outlet(outletId);
        Ledger atEnd = book.ledger(to);
        Statement s = new Statement(o, from, to, atEnd.positionsAt(o.id()), Aging.rows(book, atEnd, to, o.id()));
        int lateRecorded = 0;
        for (Entry e : atEnd.effective()) {
            if (!e.outlet().equals(o.id())) {
                continue;
            }
            boolean before = e.date().isBefore(from);
            switch (e.type()) {
                case SALE -> {
                    long c = Money.commission(e.amount(), e.rateBp());
                    if (before) {
                        s.opening += e.amount() - c;
                        continue;
                    }
                    Long cost = e.unitCost() == null ? null : e.unitCost() * e.qty();
                    s.sales.add(new SaleLine(e, e.amount(), c, e.amount() - c, cost));
                    s.gross += e.amount();
                    s.commission += c;
                    s.net += e.amount() - c;
                    s.piecesSold += e.qty();
                    if (cost == null) {
                        s.linesWithoutCost++;
                    } else {
                        s.costOfSold += cost;
                    }
                }
                case LOSS -> {
                    if (before) {
                        s.opening += e.amount();
                        continue;
                    }
                    s.losses.add(e);
                    s.charges += e.amount();
                    if (e.unitCost() == null) {
                        s.linesWithoutCost++;
                    } else {
                        s.costOfLost += e.unitCost() * e.qty();
                    }
                }
                case PAYMENT -> {
                    if (before) {
                        s.opening -= e.amount() + e.cwt();
                        continue;
                    }
                    s.payments.add(e);
                    s.cash += e.amount();
                    s.cwt += e.cwt();
                }
                case RETURN -> {
                    if (!before) {
                        s.returns.add(e);
                    }
                }
                case DELIVER -> {
                    if (!before) {
                        s.deliveries.add(e);
                    }
                }
                default -> {
                }
            }
        }
        // Typed after the period and changing it: an entry dated in it, or a void or correction of one
        // (a void, or a correction moved to another date, is not itself dated in the period).
        for (Entry e : book.entries()) {
            if (!java.time.Instant.parse(e.recorded()).atZone(zone).toLocalDate().isAfter(to)) {
                continue;
            }
            boolean counts = e.type() != Entry.Type.VOID && atEnd.replacedBy(e.seq()) == null && inPeriod(e, o, from, to);
            if (counts || (e.replaces() != 0 && inPeriod(book.entry(e.replaces()), o, from, to))) {
                lateRecorded++;
            }
        }
        // The latest report, even one dated after the period: it still covers the period.
        for (Entry e : book.ledger(null).effective()) {
            if (e.outlet().equals(o.id()) && e.type() == Entry.Type.REPORT
                    && (s.reportedThrough == null || e.date().isAfter(s.reportedThrough))) {
                s.reportedThrough = e.date();
            }
        }
        if (s.reportedThrough == null) {
            s.warnings.add("No sales report from this outlet is recorded. The sales below are only the ones you typed in;"
                    + " the outlet may have sold more.");
        } else if (s.reportedThrough.isBefore(to)) {
            s.warnings.add("The outlet's latest sales report covers sales up to " + s.reportedThrough + " only. Sales from "
                    + s.reportedThrough.plusDays(1) + " to " + to + " are not reported yet, so this statement may be short.");
        }
        for (Ledger.Position p : s.stockAtEnd) {
            Entry c = p.lastCount();
            if (c != null && p.lastCountVariance() != 0 && !c.date().isBefore(from)) {
                String code = book.sku(p.sku).code();
                s.warnings.add("The count on " + c.date() + " found " + c.qty() + " pcs of " + code + " where this log says "
                        + p.lastCountBook() + " (" + (p.lastCountVariance() > 0 ? "+" : "") + p.lastCountVariance()
                        + "). Settle the difference with the outlet and record it as a sale, loss or delivery.");
            }
        }
        // the margin (and why it is missing) is the maker's business: it is shown on the reconcile screen, never on the statement
        if (lateRecorded > 0) {
            s.warnings.add(lateRecorded + " entr" + (lateRecorded == 1 ? "y" : "ies") + " for this period were recorded after "
                    + to + ". A statement printed before then showed different figures.");
        }
        for (Aging.Row r : s.aging) {
            if (r.status() == Aging.Status.PAST || r.status() == Aging.Status.SOON) {
                s.warnings.add("Some pieces at this outlet are at or past the deemed-sale warning point on " + to
                        + ": see the aging table.");
                break;
            }
        }
        return s;
    }

    private static boolean inPeriod(Entry e, Outlet o, LocalDate from, LocalDate to) {
        return e.outlet().equals(o.id()) && !e.date().isBefore(from) && !e.date().isAfter(to);
    }
}
