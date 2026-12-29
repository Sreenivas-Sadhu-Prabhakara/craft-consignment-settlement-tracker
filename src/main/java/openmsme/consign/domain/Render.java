package openmsme.consign.domain;

import java.time.LocalDate;
import java.util.List;

/**
 * The printable statement for one outlet: what it sold, what it returned or
 * lost, what it paid, what it still owes and what it still holds. It carries no
 * margin (that is the maker's own business) and says plainly it is not an
 * Invoice.
 */
public final class Render {

    private Render() {
    }

    public static String statement(Book book, Statement s, LocalDate today) {
        Settings st = book.settings();
        StringBuilder b = new StringBuilder(8192);
        b.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'self'; base-uri 'self'; img-src 'self' data:;"
                        + " style-src 'self'; script-src 'self'; font-src 'self'; form-action 'self'; connect-src 'self'\">\n")
                .append("<title>Statement ").append(esc(s.outlet.name())).append(' ').append(s.from).append(" to ").append(s.to)
                .append("</title>\n<link rel=\"icon\" href=\"/assets/favicon.svg\" type=\"image/svg+xml\">\n")
                .append("<script src=\"/assets/theme-init.js\"></script>\n")
                .append("<link rel=\"stylesheet\" href=\"/assets/style.css\">\n<link rel=\"stylesheet\" href=\"/assets/accent.css\">\n")
                .append("<link rel=\"stylesheet\" href=\"/assets/app.css\">\n</head>\n<body class=\"sheet\">\n<main class=\"wrap\">\n");
        b.append("<h1>Consignment settlement statement</h1>\n");
        b.append("<p class=\"notinvoice\">").append(esc(Rules.NOT_AN_INVOICE)).append("</p>\n");
        b.append("<div class=\"tablewrap\" tabindex=\"0\"><table class=\"meta\">\n");
        meta(b, "From (consignor)", st.makerName().isBlank() ? "(your business name is not set)" : st.makerName());
        meta(b, "To (outlet)", s.outlet.name() + " · " + s.outlet.kind().label());
        meta(b, "Period", s.from + " to " + s.to);
        meta(b, "Outlet's sales report covers", s.reportedThrough == null ? "no report recorded" : "sales up to " + s.reportedThrough);
        meta(b, "Prepared on", today + " from the consignor's own records");
        b.append("</table></div>\n");

        if (!s.warnings.isEmpty()) {
            b.append("<h2>Check before settling</h2>\n<ul class=\"findings\">\n");
            for (String w : s.warnings) {
                b.append("<li class=\"warn\"><strong>check</strong>").append(esc(w)).append("</li>\n");
            }
            b.append("</ul>\n");
        }

        b.append("<h2>Sales reported in the period</h2>\n");
        if (s.sales.isEmpty()) {
            b.append("<p>No sale is recorded for this outlet in this period.").append(s.reportedThrough == null
                    || s.reportedThrough.isBefore(s.to) ? " That does not mean nothing was sold: see above." : "").append("</p>\n");
        } else {
            b.append("<div class=\"tablewrap\" tabindex=\"0\"><table class=\"lines\">\n<thead><tr><th>Date</th><th>Entry</th><th>SKU</th>"
                    + "<th class=\"num\">Pieces</th><th class=\"num\">Gross (PHP)</th><th class=\"num\">Commission rate</th>"
                    + "<th class=\"num\">Commission (PHP)</th><th class=\"num\">Due to consignor (PHP)</th></tr></thead>\n<tbody>\n");
            for (Statement.SaleLine l : s.sales) {
                Entry e = l.entry();
                b.append("<tr><td>").append(e.date()).append("</td><td>#").append(e.seq()).append(ref(e)).append("</td><td>")
                        .append(esc(skuLabel(book, e.sku()))).append("</td><td class=\"num\">").append(e.qty())
                        .append("</td><td class=\"num\">").append(Money.format(l.gross())).append("</td><td class=\"num\">")
                        .append(Money.percent(e.rateBp())).append("%</td><td class=\"num\">").append(Money.format(l.commission()))
                        .append("</td><td class=\"num\">").append(Money.format(l.net())).append("</td></tr>\n");
            }
            b.append("<tr class=\"total\"><td colspan=\"3\">Total</td><td class=\"num\">").append(s.piecesSold)
                    .append("</td><td class=\"num\">").append(Money.format(s.gross)).append("</td><td></td><td class=\"num\">")
                    .append(Money.format(s.commission)).append("</td><td class=\"num\">").append(Money.format(s.net))
                    .append("</td></tr>\n</tbody></table></div>\n");
            b.append("<p class=\"legend\">Commission is worked out on each line and rounded half up to the centavo, at the rate"
                    + " recorded with that sale.</p>\n");
        }

        if (!s.losses.isEmpty()) {
            b.append("<h2>Lost or damaged at the outlet</h2>\n<div class=\"tablewrap\" tabindex=\"0\"><table class=\"lines\">\n"
                    + "<thead><tr><th>Date</th><th>Entry</th><th>SKU</th><th class=\"num\">Pieces</th>"
                    + "<th class=\"num\">Charged to outlet (PHP)</th></tr></thead>\n<tbody>\n");
            for (Entry e : s.losses) {
                b.append("<tr><td>").append(e.date()).append("</td><td>#").append(e.seq()).append(ref(e)).append("</td><td>")
                        .append(esc(skuLabel(book, e.sku()))).append("</td><td class=\"num\">").append(e.qty())
                        .append("</td><td class=\"num\">").append(e.amount() == 0 ? "not charged" : Money.format(e.amount()))
                        .append("</td></tr>\n");
            }
            b.append("</tbody></table></div>\n");
        }
        movements(b, book, "Returned to the consignor in the period", s.returns);
        movements(b, book, "Delivered to the outlet in the period", s.deliveries);

        b.append("<h2>Settlement</h2>\n<div class=\"tablewrap\" tabindex=\"0\"><table class=\"breakdown\">\n");
        money(b, "Gross sales", s.gross, "");
        money(b, "Less: commission", -s.commission, "");
        money(b, "Net sales due to consignor", s.net, "sub");
        if (s.charges != 0) {
            money(b, "Add: lost or damaged pieces charged to the outlet", s.charges, "");
        }
        money(b, "Due for this period", s.due(), "sub");
        money(b, "Balance owed before " + s.from, s.opening, "");
        money(b, "Total owed", s.opening + s.due(), "sub");
        money(b, "Less: cash received in the period", -s.cash, "");
        money(b, Rules.CWT_LABEL + " (BIR Form 2307 from the outlet)", -s.cwt, "");
        money(b, s.closing() < 0 ? "Paid more than owed, as of " + s.to : "Balance the outlet owes, as of " + s.to, s.closing(), "total");
        b.append("</table></div>\n");

        if (!s.payments.isEmpty()) {
            b.append("<div class=\"tablewrap\" tabindex=\"0\"><table class=\"lines\">\n<thead><tr><th>Date</th><th>Entry</th>"
                    + "<th>Reference</th><th class=\"num\">Cash (PHP)</th><th class=\"num\">Withholding tax (PHP)</th></tr></thead>\n<tbody>\n");
            for (Entry e : s.payments) {
                b.append("<tr><td>").append(e.date()).append("</td><td>#").append(e.seq()).append("</td><td>").append(esc(e.ref()))
                        .append("</td><td class=\"num\">").append(Money.format(e.amount())).append("</td><td class=\"num\">")
                        .append(Money.format(e.cwt())).append("</td></tr>\n");
            }
            b.append("</tbody></table></div>\n");
        }
        b.append("<p class=\"legend\">").append(esc(Rules.CWT_NOTE)).append("</p>\n");

        b.append("<h2>Stock held by the outlet on ").append(s.to).append("</h2>\n");
        if (s.stockAtEnd.isEmpty()) {
            b.append("<p>Nothing has been delivered to this outlet up to this date.</p>\n");
        } else {
            b.append("<div class=\"tablewrap\" tabindex=\"0\"><table class=\"lines\">\n<thead><tr><th>SKU</th><th class=\"num\">Delivered</th>"
                    + "<th class=\"num\">Sold</th><th class=\"num\">Returned</th><th class=\"num\">Lost or damaged</th>"
                    + "<th class=\"num\">On hand (by this log)</th></tr></thead>\n<tbody>\n");
            for (Ledger.Position p : s.stockAtEnd) {
                b.append("<tr><td>").append(esc(skuLabel(book, p.sku))).append("</td><td class=\"num\">").append(p.delivered())
                        .append("</td><td class=\"num\">").append(p.sold()).append("</td><td class=\"num\">").append(p.returned())
                        .append("</td><td class=\"num\">").append(p.lost()).append("</td><td class=\"num\"><strong>").append(p.onHand())
                        .append("</strong></td></tr>\n");
            }
            b.append("</tbody></table></div>\n");
        }
        if (!s.aging.isEmpty()) {
            b.append("<h2>Age of the pieces still out, on ").append(s.to).append("</h2>\n");
            agingTable(b, book, s.aging);
            b.append("<p class=\"legend\">").append(esc(Rules.DEEMED_SALE_SOURCE)).append(" Your VAT status in this tool: ")
                    .append(esc(st.vat().label())).append(". Confirm with your accountant.</p>\n");
        }
        b.append("<p class=\"legend\">").append(esc(Rules.TERMS_NOTE)).append("</p>\n");
        b.append("<p class=\"legend noprint\">Print or save as PDF with your browser's Print command.</p>\n");
        b.append("</main>\n</body>\n</html>\n");
        return b.toString();
    }

    static void agingTable(StringBuilder b, Book book, List<Aging.Row> rows) {
        b.append("<div class=\"tablewrap\" tabindex=\"0\"><table class=\"lines\">\n<thead><tr><th>SKU</th><th>Delivered (entry)</th>"
                + "<th class=\"num\">Days out</th><th>Deemed-sale day</th><th class=\"num\">Left, oldest sold first</th>"
                + "<th class=\"num\">Left, worst case</th><th>Status</th></tr></thead>\n<tbody>\n");
        for (Aging.Row r : rows) {
            b.append("<tr><td>").append(esc(skuLabel(book, r.sku()))).append("</td><td>").append(r.delivery().date()).append(" (#")
                    .append(r.delivery().seq()).append(")</td><td class=\"num\">").append(r.ageDays()).append("</td><td>")
                    .append(r.deemedDay()).append("</td><td class=\"num\">").append(r.left()).append("</td><td class=\"num\">")
                    .append(r.worstLeft()).append("</td><td>").append(r.status().label())
                    .append(r.worst() != r.status() ? " (worst case: " + r.worst().label() + ")" : "").append("</td></tr>\n");
        }
        b.append("</tbody></table></div>\n");
    }

    private static void movements(StringBuilder b, Book book, String title, List<Entry> list) {
        if (list.isEmpty()) {
            return;
        }
        b.append("<h2>").append(esc(title)).append("</h2>\n<div class=\"tablewrap\" tabindex=\"0\"><table class=\"lines\">\n"
                + "<thead><tr><th>Date</th><th>Entry</th><th>SKU</th><th class=\"num\">Pieces</th></tr></thead>\n<tbody>\n");
        for (Entry e : list) {
            b.append("<tr><td>").append(e.date()).append("</td><td>#").append(e.seq()).append(ref(e)).append("</td><td>")
                    .append(esc(skuLabel(book, e.sku()))).append("</td><td class=\"num\">").append(e.qty()).append("</td></tr>\n");
        }
        b.append("</tbody></table></div>\n");
    }

    private static String ref(Entry e) {
        return e.ref().isEmpty() ? "" : " · " + esc(e.ref());
    }

    private static String skuLabel(Book book, String id) {
        Sku s = book.sku(id);
        return s.code() + (s.name().isEmpty() ? "" : " " + s.name());
    }

    private static void meta(StringBuilder b, String k, String v) {
        b.append("<tr><th>").append(esc(k)).append("</th><td>").append(esc(v)).append("</td></tr>\n");
    }

    private static void money(StringBuilder b, String label, long centavos, String cls) {
        b.append("<tr").append(cls.isEmpty() ? "" : " class=\"" + cls + "\"").append("><td>").append(esc(label))
                .append("</td><td class=\"num\">PHP ").append(Money.format(centavos)).append("</td></tr>\n");
    }

    public static String esc(String s) {
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&' -> b.append("&amp;");
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&#39;");
                default -> b.append(c);
            }
        }
        return b.toString();
    }
}
