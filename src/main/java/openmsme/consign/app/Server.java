package openmsme.consign.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import openmsme.consign.domain.Aging;
import openmsme.consign.domain.Book;
import openmsme.consign.domain.Entry;
import openmsme.consign.domain.Ledger;
import openmsme.consign.domain.Money;
import openmsme.consign.domain.Outlet;
import openmsme.consign.domain.Render;
import openmsme.consign.domain.Rules;
import openmsme.consign.domain.Settings;
import openmsme.consign.domain.Sku;
import openmsme.consign.domain.Statement;

/**
 * The local web interface and its JSON API, on the JDK's built-in HTTP server.
 * Same-origin only: the interface is served from the jar's resources and talks
 * to /api on the same loopback address. No outbound request of any kind. Every
 * figure the interface shows is worked out here; the page only draws it.
 */
final class Server {

    private static final int MAX_BODY = 1 << 20;

    private final Store store;
    private final Clock clock;
    private final HttpServer http;

    Server(Store store, Clock clock, InetSocketAddress addr) throws IOException {
        this.store = store;
        this.clock = clock;
        this.http = HttpServer.create(addr, 0);
        http.createContext("/api/", this::api);
        http.createContext("/", this::asset);
    }

    void start() {
        http.start();
    }

    void stop() {
        http.stop(0);
    }

    InetSocketAddress address() {
        return http.getAddress();
    }

    // "today" is taken at each request, never kept from start-up
    private LocalDate today() {
        return LocalDate.now(clock);
    }

    // ---------- static files ----------

    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8", "css", "text/css; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "svg", "image/svg+xml");

    private void asset(HttpExchange ex) throws IOException {
        try (ex) {
            if (!"GET".equals(ex.getRequestMethod()) && !"HEAD".equals(ex.getRequestMethod())) {
                send(ex, 405, "text/plain; charset=utf-8", "method not allowed");
                return;
            }
            String p = ex.getRequestURI().getPath();
            if (p.equals("/")) {
                p = "/index.html";
            }
            if (p.contains("..") || p.contains("\\") || !p.matches("/[A-Za-z0-9_./-]+")) {
                send(ex, 404, "text/plain; charset=utf-8", "not found");
                return;
            }
            String type = TYPES.get(p.substring(p.lastIndexOf('.') + 1));
            try (InputStream in = Server.class.getResourceAsStream("/web" + p)) {
                if (in == null || type == null) {
                    send(ex, 404, "text/plain; charset=utf-8", "not found");
                    return;
                }
                send(ex, 200, type, in.readAllBytes());
            }
        }
    }

    // ---------- API ----------

    private void api(HttpExchange ex) throws IOException {
        try (ex) {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            Map<String, String> q = query(ex.getRequestURI().getRawQuery());
            try {
                if (!"GET".equals(method) && !sameOrigin(ex)) {
                    sendError(ex, 403, "cross-origin request refused");
                    return;
                }
                route(ex, method, path, q);
            } catch (IllegalArgumentException e) {
                sendError(ex, 400, e.getMessage());
            } catch (IllegalStateException | ArithmeticException e) {
                sendError(ex, 409, e.getMessage());
            }
        }
    }

    private void route(HttpExchange ex, String method, String path, Map<String, String> q) throws IOException {
        String key = method + " " + path;
        switch (key) {
            case "GET /api/state" -> sendJson(ex, 200, state());
            case "POST /api/settings" -> {
                Map<String, Object> b = body(ex);
                Settings s = new Settings(Codec.str(b, "makerName").trim(), Settings.Vat.parse(Codec.str(b, "vat")),
                        Settings.Size.parse(Codec.str(b, "size")), days(b, "deemedSaleDays"), days(b, "warnBeforeDays"));
                store.update(book -> book.setSettings(s));
                sendJson(ex, 200, state());
            }
            case "POST /api/outlet" -> {
                Map<String, Object> b = body(ex);
                store.update(book -> book.saveOutlet(Codec.str(b, "id"), Codec.str(b, "name"), Outlet.Kind.parse(Codec.str(b, "kind")),
                        Codec.str(b, "rate"), Codec.str(b, "notes")));
                sendJson(ex, 200, state());
            }
            case "POST /api/sku" -> {
                Map<String, Object> b = body(ex);
                store.update(book -> book.saveSku(Codec.str(b, "id"), Codec.str(b, "code"), Codec.str(b, "name"),
                        Codec.str(b, "srp"), Codec.str(b, "unitCost")));
                sendJson(ex, 200, state());
            }
            case "POST /api/entry" -> {
                Map<String, Object> b = body(ex);
                Book.Draft d = new Book.Draft(Entry.Type.parse(Codec.str(b, "type")), Codec.date(b, "date"), Codec.str(b, "outlet"),
                        Codec.str(b, "sku"), Codec.str(b, "qty"), Codec.str(b, "amount"), Codec.str(b, "cwt"), Codec.str(b, "rate"),
                        Codec.str(b, "unitCost"), Codec.str(b, "ref"), Codec.str(b, "note"), Codec.optInt(b, "replaces"));
                Entry e = store.write(book -> book.record(d, clock.instant(), today()));
                Map<String, Object> out = state();
                out.put("recorded", store.read(book -> book.describe(e)));
                sendJson(ex, 200, out);
            }
            case "GET /api/reconcile" -> sendJson(ex, 200, reconcile(day(q, "from"), day(q, "to")));
            case "GET /api/statement.html" -> {
                LocalDate from = day(q, "from");
                LocalDate to = day(q, "to");
                String html = store.read(book -> Render.statement(book,
                        Statement.of(book, q.getOrDefault("outlet", ""), from, to, clock.getZone()), today()));
                send(ex, 200, "text/html; charset=utf-8", html);
            }
            default -> sendError(ex, 404, "no such endpoint: " + key);
        }
    }

    private static int days(Map<String, Object> b, String k) {
        return Money.parsePieces(Codec.str(b, k), k.equals("deemedSaleDays") ? "deemed-sale period" : "warning days", true);
    }

    private static LocalDate day(Map<String, String> q, String k) {
        Map<String, Object> m = new HashMap<>(q);
        LocalDate d = Codec.date(m, k);
        if (d == null) {
            throw new IllegalArgumentException("choose the period's " + (k.equals("from") ? "first" : "last") + " day");
        }
        return d;
    }

    // ---------- views ----------

    private Map<String, Object> state() {
        LocalDate today = today();
        return store.read(book -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("today", today.toString());
            m.put("dataFile", store.path().toString());
            Settings st = book.settings();
            Map<String, Object> sm = Codec.settings(st);
            sm.put("vatLabel", st.vat().label());
            sm.put("sizeLabel", st.size().label());
            m.put("settings", sm);
            m.put("rules", Map.of("deemedSale", Rules.DEEMED_SALE_SOURCE, "notInvoice", Rules.NOT_AN_INVOICE,
                    "cwt", Rules.CWT_NOTE, "terms", Rules.TERMS_NOTE));
            Ledger all = book.ledger(null);
            List<Object> outlets = new ArrayList<>();
            for (Outlet o : book.outlets()) {
                Map<String, Object> om = Codec.outlet(o);
                om.put("kindLabel", o.kind().label());
                om.put("rate", Money.percent(o.commissionBp()));
                // sales already recorded keep the rate copied into them; name them so a rate edit is not mistaken for a rewrite
                Map<String, List<Integer>> byRate = new TreeMap<>();
                for (Entry e : all.effective()) {
                    if (e.type() == Entry.Type.SALE && e.outlet().equals(o.id())) {
                        byRate.computeIfAbsent(Money.percent(e.rateBp()), k -> new ArrayList<>()).add(e.seq());
                    }
                }
                om.put("salesByRate", byRate);
                outlets.add(om);
            }
            m.put("outlets", outlets);
            List<Object> skus = new ArrayList<>();
            for (Sku s : book.skus()) {
                Map<String, Object> km = new LinkedHashMap<>();
                km.put("id", s.id());
                km.put("code", s.code());
                km.put("name", s.name());
                km.put("srp", Money.format(s.srp()));
                km.put("srpPlain", Money.plain(s.srp()));
                km.put("unitCost", s.unitCost() == null ? null : Money.format(s.unitCost()));
                km.put("unitCostPlain", s.unitCost() == null ? "" : Money.plain(s.unitCost()));
                Map<String, List<Integer>> byCost = new TreeMap<>();
                for (Entry e : all.effective()) {
                    if ((e.type() == Entry.Type.SALE || e.type() == Entry.Type.LOSS) && e.sku().equals(s.id())) {
                        byCost.computeIfAbsent(e.unitCost() == null ? "no cost" : Money.format(e.unitCost()), k -> new ArrayList<>())
                                .add(e.seq());
                    }
                }
                km.put("salesByCost", byCost);
                skus.add(km);
            }
            m.put("skus", skus);
            List<Object> entries = new ArrayList<>();
            for (Entry e : book.entries()) {
                entries.add(entryView(book, all, e));
            }
            m.put("entries", entries);
            List<Object> stock = new ArrayList<>();
            for (Ledger.Position p : all.positions()) {
                Map<String, Object> pm = new LinkedHashMap<>();
                pm.put("outlet", p.outlet);
                pm.put("outletName", book.outlet(p.outlet).name());
                pm.put("sku", p.sku);
                pm.put("skuCode", book.sku(p.sku).code());
                pm.put("delivered", p.delivered());
                pm.put("sold", p.sold());
                pm.put("returned", p.returned());
                pm.put("lost", p.lost());
                pm.put("onHand", p.onHand());
                pm.put("lastCount", p.lastCount() == null ? null : p.lastCount().date().toString() + " (#" + p.lastCount().seq() + ")");
                pm.put("lastCountQty", p.lastCount() == null ? null : p.lastCount().qty());
                pm.put("variance", p.lastCountVariance());
                stock.add(pm);
            }
            m.put("stock", stock);
            List<Object> aging = new ArrayList<>();
            for (Aging.Row r : Aging.rows(book, all, today, null)) {
                Map<String, Object> am = new LinkedHashMap<>();
                am.put("outletName", book.outlet(r.outlet()).name());
                am.put("skuCode", book.sku(r.sku()).code());
                am.put("delivered", r.delivery().date().toString());
                am.put("deliverySeq", r.delivery().seq());
                am.put("deliveredQty", r.delivery().qty());
                am.put("left", r.left());
                am.put("worstLeft", r.worstLeft());
                am.put("ageDays", r.ageDays());
                am.put("deemedDay", r.deemedDay().toString());
                am.put("status", r.status().name());
                am.put("statusLabel", r.status().label());
                am.put("worst", r.worst().name());
                am.put("worstLabel", r.worst().label());
                aging.add(am);
            }
            m.put("aging", aging);
            return m;
        });
    }

    private static Map<String, Object> entryView(Book book, Ledger all, Entry e) {
        Map<String, Object> m = Codec.entry(e);
        m.put("typeLabel", e.type().label());
        m.put("describe", book.describe(e));
        m.put("outletName", book.outlet(e.outlet()).name());
        m.put("skuCode", e.sku().isEmpty() ? "" : book.sku(e.sku()).code());
        m.put("amountText", Money.format(e.amount()));
        m.put("amountPlain", Money.plain(e.amount()));
        m.put("cwtText", Money.format(e.cwt()));
        m.put("cwtPlain", Money.plain(e.cwt()));
        m.put("rate", e.type() == Entry.Type.SALE ? Money.percent(e.rateBp()) : "");
        m.put("commissionText", e.type() == Entry.Type.SALE ? Money.format(Money.commission(e.amount(), e.rateBp())) : "");
        m.put("unitCostText", e.unitCost() == null ? "" : Money.format(e.unitCost()));
        m.put("unitCostPlain", e.unitCost() == null ? "" : Money.plain(e.unitCost()));
        m.put("replacedBy", all.replacedBy(e.seq()));
        return m;
    }

    private Map<String, Object> reconcile(LocalDate from, LocalDate to) {
        return store.read(book -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("from", from.toString());
            m.put("to", to.toString());
            List<Object> rows = new ArrayList<>();
            long gross = 0;
            long commission = 0;
            long due = 0;
            long paid = 0;
            long closing = 0;
            long margin = 0;
            int pieces = 0;
            int onHand = 0;
            boolean marginKnown = true;
            for (Outlet o : book.outlets()) {
                Statement s = Statement.of(book, o.id(), from, to, clock.getZone());
                int held = s.stockAtEnd.stream().mapToInt(Ledger.Position::onHand).sum();
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("outlet", o.id());
                r.put("name", o.name());
                r.put("kindLabel", o.kind().label());
                r.put("piecesSold", s.piecesSold);
                r.put("gross", Money.format(s.gross));
                r.put("commission", Money.format(s.commission));
                r.put("due", Money.format(s.due()));
                r.put("paid", Money.format(s.paid()));
                r.put("cwt", Money.format(s.cwt));
                r.put("closing", Money.format(s.closing()));
                r.put("closingNegative", s.closing() < 0);
                Long mg = s.margin();
                r.put("margin", mg == null ? null : Money.format(mg));
                r.put("marginPct", mg == null || s.due() == 0 ? null : pct(mg, s.due()));
                r.put("linesWithoutCost", s.linesWithoutCost);
                r.put("hasLines", !s.sales.isEmpty() || !s.losses.isEmpty());
                r.put("onHand", held);
                r.put("reportedThrough", s.reportedThrough == null ? null : s.reportedThrough.toString());
                r.put("warnings", s.warnings);
                rows.add(r);
                gross += s.gross;
                commission += s.commission;
                due += s.due();
                paid += s.paid();
                closing += s.closing();
                pieces += s.piecesSold;
                onHand += held;
                if (mg == null) {
                    marginKnown = false;
                } else {
                    margin += mg;
                }
            }
            m.put("rows", rows);
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("piecesSold", pieces);
            t.put("gross", Money.format(gross));
            t.put("commission", Money.format(commission));
            t.put("due", Money.format(due));
            t.put("paid", Money.format(paid));
            t.put("closing", Money.format(closing));
            t.put("margin", marginKnown ? Money.format(margin) : null);
            t.put("marginPct", marginKnown && due != 0 ? pct(margin, due) : null);
            t.put("onHand", onHand);
            m.put("total", t);
            return m;
        });
    }

    /** part / whole as a percentage with one decimal, rounded half up, in exact integer arithmetic. */
    static String pct(long part, long whole) {
        long tenths = Math.floorDiv(Math.addExact(Math.multiplyExact(part, 2000L), whole), 2 * whole);
        String sign = tenths < 0 ? "-" : "";
        long a = Math.abs(tenths);
        return sign + (a / 10) + "." + (a % 10) + "%";
    }

    // A page on another site could otherwise POST to this loopback port from the owner's browser.
    private static boolean sameOrigin(HttpExchange ex) {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        String host = ex.getRequestHeaders().getFirst("Host");
        if (origin == null) {
            return true;
        }
        return host != null && (origin.equals("http://" + host) || origin.equals("https://" + host));
    }

    private static Map<String, Object> body(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BODY) {
                    throw new IllegalArgumentException("request body too large");
                }
            }
            String s = out.toString(StandardCharsets.UTF_8);
            return s.isBlank() ? new HashMap<>() : Json.parseObject(s);
        }
    }

    static Map<String, String> query(String raw) {
        Map<String, String> q = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return q;
        }
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            String k = eq < 0 ? part : part.substring(0, eq);
            String v = eq < 0 ? "" : part.substring(eq + 1);
            q.put(URLDecoder.decode(k, StandardCharsets.UTF_8), URLDecoder.decode(v, StandardCharsets.UTF_8));
        }
        return q;
    }

    private static void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        send(ex, status, "application/json; charset=utf-8", Json.write(body));
    }

    private static void sendError(HttpExchange ex, int status, String message) throws IOException {
        sendJson(ex, status, Map.of("error", message == null ? "error" : message));
    }

    private static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        send(ex, status, type, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        var h = ex.getResponseHeaders();
        h.set("Content-Type", type);
        h.set("X-Content-Type-Options", "nosniff");
        h.set("Referrer-Policy", "no-referrer");
        h.set("Cache-Control", "no-store");
        h.set("X-Frame-Options", "DENY");
        boolean head = "HEAD".equals(ex.getRequestMethod());
        ex.sendResponseHeaders(status, head ? -1 : body.length);
        if (!head) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
    }
}
