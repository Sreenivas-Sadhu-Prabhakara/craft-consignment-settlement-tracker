package openmsme.consign.domain;

import java.time.LocalDate;

/**
 * One line of the movement log. The log is append-only: nothing is edited or
 * deleted. A correction is a new entry of the same type whose {@code replaces}
 * names the original; a VOID entry cancels the original outright. Every figure
 * the entry is read against (sale price, commission rate, unit cost) is copied
 * into it when it is recorded, so a later change to an outlet or a SKU cannot
 * rewrite it.
 *
 * @param seq       position in the log, from 1, in recording order
 * @param type      what happened
 * @param recorded  when it was typed in (server clock, ISO instant); not user-set
 * @param date      when it happened, as the user says (delivery date, sale date...)
 * @param outlet    outlet id
 * @param sku       SKU id, or "" for REPORT, PAYMENT and VOID
 * @param qty       pieces; for COUNT the pieces counted (0 allowed)
 * @param amount    centavos: SALE gross sales, LOSS amount charged to the outlet, PAYMENT cash received
 * @param cwt       centavos of creditable withholding tax the outlet withheld (PAYMENT only)
 * @param rateBp    commission rate in hundredths of a percent, copied at recording (SALE only)
 * @param unitCost  maker's cost per piece in centavos, copied at recording; null when not known (SALE, LOSS)
 * @param ref       the outlet's document number: delivery receipt, sales report, payment reference
 * @param note      free text; for a correction or a void, the reason
 * @param replaces  seq of the entry this one corrects or voids, 0 for none
 */
public record Entry(int seq, Type type, String recorded, LocalDate date, String outlet, String sku, int qty,
        long amount, long cwt, int rateBp, Long unitCost, String ref, String note, int replaces) {

    public enum Type {
        DELIVER("Delivered to outlet"),
        SALE("Sold by outlet"),
        RETURN("Returned to you"),
        LOSS("Lost or damaged at outlet"),
        COUNT("Stock count at outlet"),
        REPORT("Outlet sales report received"),
        PAYMENT("Payment from outlet"),
        VOID("Void an entry");

        private final String label;

        Type(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public boolean moves() {
            return this == DELIVER || this == SALE || this == RETURN || this == LOSS;
        }

        public boolean needsSku() {
            return moves() || this == COUNT;
        }

        /** Same-day order of replay, so the order entries were typed in never changes a result. */
        int sameDayOrder() {
            return switch (this) {
                case DELIVER -> 0;
                case SALE, LOSS -> 1;
                case RETURN -> 2;
                case COUNT -> 3;
                default -> 4;
            };
        }

        public static Type parse(String s) {
            try {
                return Type.valueOf(s == null ? "" : s.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("unknown entry type '" + s + "'");
            }
        }
    }
}
