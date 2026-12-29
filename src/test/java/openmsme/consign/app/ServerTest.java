package openmsme.consign.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerTest {

    @TempDir
    Path dir;

    private Server server;
    private String base;
    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void start() throws IOException {
        Clock clock = Clock.fixed(Instant.parse("2026-12-29T02:00:00Z"), ZoneOffset.UTC);
        server = new Server(Store.open(dir.resolve("data.json")), clock, new InetSocketAddress("127.0.0.1", 0));
        server.start();
        base = "http://127.0.0.1:" + server.address().getPort();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private HttpResponse<String> call(String method, String path, String body) throws Exception {
        HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(base + path));
        r.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(r.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return call("POST", path, body);
    }

    @Test
    void servesTheInterface() throws Exception {
        HttpResponse<String> r = call("GET", "/", null);
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("<title>Craft Consignment Settlement Tracker"));
        assertEquals(200, call("GET", "/assets/app.js", null).statusCode());
        assertEquals(404, call("GET", "/../pom.xml", null).statusCode());
        assertEquals(404, call("GET", "/nothing.html", null).statusCode());
    }

    @Test
    void refusesACrossOriginWrite() throws Exception {
        HttpRequest r = HttpRequest.newBuilder(URI.create(base + "/api/outlet")).header("Origin", "https://evil.example")
                .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"X\",\"kind\":\"OTHER\",\"rate\":\"20\"}")).build();
        assertEquals(403, client.send(r, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void theWholeFlowThroughTheApi() throws Exception {
        assertEquals(200, post("/api/outlet", "{\"name\":\"Go Lokal! Test\",\"kind\":\"GO_LOKAL\",\"rate\":\"22.5\"}").statusCode());
        assertEquals(200, post("/api/sku", "{\"code\":\"BAG-01\",\"name\":\"Tote\",\"srp\":\"1,250\",\"unitCost\":\"480\"}").statusCode());
        assertEquals(200, post("/api/entry", "{\"type\":\"DELIVER\",\"date\":\"2026-10-01\",\"outlet\":\"O1\",\"sku\":\"S1\",\"qty\":\"10\"}").statusCode());
        HttpResponse<String> sale = post("/api/entry", "{\"type\":\"SALE\",\"date\":\"2026-10-20\",\"outlet\":\"O1\",\"sku\":\"S1\",\"qty\":\"3\"}");
        assertEquals(200, sale.statusCode());
        assertTrue(sale.body().contains("\"commissionText\":\"843.75\""), sale.body());

        HttpResponse<String> over = post("/api/entry", "{\"type\":\"SALE\",\"date\":\"2026-10-21\",\"outlet\":\"O1\",\"sku\":\"S1\",\"qty\":\"8\"}");
        assertEquals(409, over.statusCode());
        assertTrue(over.body().contains("holds only 7"), over.body());

        HttpResponse<String> comma = post("/api/entry", "{\"type\":\"PAYMENT\",\"date\":\"2026-11-05\",\"outlet\":\"O1\",\"amount\":\"80,50\"}");
        assertEquals(400, comma.statusCode());
        assertTrue(comma.body().contains("'80,50'"), comma.body());

        assertEquals(200, post("/api/entry", "{\"type\":\"PAYMENT\",\"date\":\"2026-11-05\",\"outlet\":\"O1\",\"amount\":\"2,000\",\"cwt\":\"29.06\"}").statusCode());

        HttpResponse<String> rec = call("GET", "/api/reconcile?from=2026-10-01&to=2026-11-30", null);
        assertEquals(200, rec.statusCode());
        Map<String, Object> r = Json.parseObject(rec.body());
        @SuppressWarnings("unchecked")
        Map<String, Object> row = (Map<String, Object>) ((List<Object>) r.get("rows")).get(0);
        assertEquals("3,750.00", row.get("gross"));
        assertEquals("2,906.25", row.get("due"));
        assertEquals("2,029.06", row.get("paid"));
        assertEquals("877.19", row.get("closing"));
        assertEquals("1,466.25", row.get("margin")); // 2,906.25 - 3 x 480
        assertEquals("50.5%", row.get("marginPct"));

        HttpResponse<String> st = call("GET", "/api/statement.html?outlet=O1&from=2026-10-01&to=2026-11-30", null);
        assertEquals(200, st.statusCode());
        assertTrue(st.body().contains("not an Invoice"));
        assertTrue(st.body().contains("Less: Creditable Withholding Tax"));
        assertTrue(st.body().contains("No sales report from this outlet is recorded"));
        assertFalse(st.body().contains("1,466.25"), "no margin on the store's statement");
    }

    @Test
    void unknownChoicesAreRefusedNotGuessed() throws Exception {
        assertEquals(400, post("/api/outlet", "{\"name\":\"A\",\"kind\":\"Choose a kind\",\"rate\":\"20\"}").statusCode());
        assertEquals(400, post("/api/entry", "{\"type\":\"\",\"date\":\"2026-10-01\"}").statusCode());
        assertEquals(400, post("/api/settings", "{\"vat\":\"maybe\",\"size\":\"UNSET\",\"deemedSaleDays\":\"60\",\"warnBeforeDays\":\"15\"}").statusCode());
        assertEquals(400, call("GET", "/api/reconcile?from=&to=2026-10-01", null).statusCode());
        assertEquals(400, call("GET", "/api/statement.html?outlet=O9&from=2026-10-01&to=2026-10-02", null).statusCode());
    }

    @Test
    void settingsSaveAndShow() throws Exception {
        HttpResponse<String> r = post("/api/settings", "{\"makerName\":\"Test Crafts\",\"vat\":\"VAT\",\"size\":\"MICRO\",\"deemedSaleDays\":\"60\",\"warnBeforeDays\":\"10\"}");
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("\"warnBeforeDays\":10"), r.body());
        assertEquals(400, post("/api/settings", "{\"vat\":\"VAT\",\"size\":\"MICRO\",\"deemedSaleDays\":\"60\",\"warnBeforeDays\":\"60\"}").statusCode());
    }

    @Test
    void aSaleTooLargeToWorkOutIsRefusedAndNotSaved() throws Exception {
        // a barcode pasted into the retail price, then 10 pieces sold: the commission does not fit in a long
        assertEquals(200, post("/api/outlet", "{\"name\":\"Go Lokal! Test\",\"kind\":\"GO_LOKAL\",\"rate\":\"22.5\"}").statusCode());
        assertEquals(200, post("/api/sku", "{\"code\":\"BAG-01\",\"srp\":\"4800016123456\"}").statusCode());
        assertEquals(200, post("/api/entry", "{\"type\":\"DELIVER\",\"date\":\"2026-12-01\",\"outlet\":\"O1\",\"sku\":\"S1\",\"qty\":\"20\"}").statusCode());
        HttpResponse<String> big = post("/api/entry", "{\"type\":\"SALE\",\"date\":\"2026-12-02\",\"outlet\":\"O1\",\"sku\":\"S1\",\"qty\":\"10\"}");
        assertEquals(400, big.statusCode(), big.body());
        assertTrue(big.body().contains("too large"), big.body());
        HttpResponse<String> state = call("GET", "/api/state", null);
        assertEquals(200, state.statusCode(), "the tool still opens: " + state.body());
        assertFalse(state.body().contains("\"type\":\"SALE\""), "the refused sale was not saved");
    }

    @Test
    void theRecordButtonIsLockedWhileASaveIsInFlight() throws Exception {
        // tripwire for a double click recording one sale twice; the click itself was checked in a real browser
        String js = call("GET", "/assets/app.js", null).body();
        int lock = js.indexOf("save.disabled = true;");
        int post = js.indexOf("api(\"POST\", \"/api/entry\", body)");
        assertTrue(lock > 0 && post > lock, "the Record button is disabled before the entry is posted");
        assertTrue(js.indexOf("save.disabled = false", post) > post, "and enabled again when the answer comes");
    }
}
