/* Craft Consignment Settlement Tracker — the local interface.
 *
 * Every figure is worked out by the Java domain behind /api; this file only
 * draws the answers and sends what was typed, as typed. All user text goes in
 * with textContent, never as markup. */
(function () {
  "use strict";

  var S = null;            // the last /api/state
  var shownToday = "";     // the date last offered as "today" in the forms

  function byId(id) { return document.getElementById(id); }
  function el(tag, cls, text) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text !== undefined && text !== null) n.textContent = String(text);
    return n;
  }
  function clear(n) { while (n.firstChild) n.removeChild(n.firstChild); }
  function option(value, label) { var o = el("option", "", label); o.value = value; return o; }
  function button(text, onClick, cls) { var b = el("button", cls || "", text); b.type = "button"; b.addEventListener("click", onClick); return b; }
  function chip(text, colour) { return el("span", "chip " + colour, text); }

  /* A table that stacks on a phone: every cell carries its column name. */
  function table(t, headers, rows, numeric) {
    clear(t);
    var thead = el("thead"), tr = el("tr");
    headers.forEach(function (h, i) { var th = el("th", numeric && numeric[i] ? "num" : "", h); th.scope = "col"; tr.appendChild(th); });
    thead.appendChild(tr); t.appendChild(thead);
    var tb = el("tbody");
    rows.forEach(function (r) {
      var row = el("tr", r.cls || "");
      r.cells.forEach(function (c, i) {
        var td = el("td", numeric && numeric[i] ? "num" : "");
        td.setAttribute("data-label", headers[i]);
        if (c instanceof Node) td.appendChild(c); else td.textContent = c == null ? "" : String(c);
        row.appendChild(td);
      });
      tb.appendChild(row);
    });
    t.appendChild(tb);
  }
  function empty(t, text) { clear(t); var tb = el("tbody"), tr = el("tr"), td = el("td", "", text); tr.appendChild(td); tb.appendChild(tr); t.appendChild(tb); }

  function flash(msg, level) {
    var box = byId("flash");
    box.textContent = msg || "";
    if (level) box.setAttribute("data-level", level); else box.removeAttribute("data-level");
    box.hidden = !msg;
  }
  function fail(e) { flash(e.message, "bad"); window.scrollTo(0, 0); }

  function api(method, path, body) {
    var opts = { method: method, headers: {} };
    if (body !== undefined) { opts.headers["Content-Type"] = "application/json"; opts.body = JSON.stringify(body); }
    return fetch(path, opts).then(function (r) {
      return r.json().then(function (j) {
        if (!r.ok) throw new Error(j && j.error ? j.error : "the tool answered " + r.status);
        return j;
      }, function () { throw new Error("the tool answered " + r.status + " with something that is not JSON"); });
    });
  }

  /* ---------- tabs ---------- */

  var tabs = Array.prototype.slice.call(document.querySelectorAll("[role=tab]"));
  function selectTab(tab) {
    tabs.forEach(function (t) {
      var on = t === tab;
      t.setAttribute("aria-selected", on ? "true" : "false");
      t.tabIndex = on ? 0 : -1;
      byId(t.getAttribute("aria-controls")).hidden = !on;
    });
    if (tab.id === "tab-settle") reconcile();
  }
  tabs.forEach(function (t, i) {
    t.addEventListener("click", function () { selectTab(t); });
    t.addEventListener("keydown", function (e) {
      var d = e.key === "ArrowRight" ? 1 : e.key === "ArrowLeft" ? -1 : 0;
      if (!d) return;
      var n = tabs[(i + d + tabs.length) % tabs.length]; n.focus(); selectTab(n);
    });
  });

  /* ---------- state ---------- */

  function load() { return api("GET", "/api/state").then(draw).catch(fail); }

  function draw(s) {
    S = s;
    byId("data-file").textContent = s.dataFile;
    // "today" is taken from the server at each load, so a page left open overnight does not offer yesterday
    var d = byId("f-date");
    if (!d.value || d.value === shownToday) d.value = s.today;
    if (!byId("p-to").value || byId("p-to").value === shownToday) byId("p-to").value = s.today;
    if (!byId("p-from").value) byId("p-from").value = s.today.slice(0, 8) + "01";
    shownToday = s.today;
    fillPickers();
    drawLog();
    drawStock();
    drawSetup();
    byId("not-invoice").textContent = s.rules.notInvoice + " " + s.rules.cwt;
    byId("terms-note").textContent = s.rules.terms;
    byId("deemed-source").textContent = s.rules.deemedSale;
    byId("need-setup").hidden = s.outlets.length > 0 && s.skus.length > 0;
  }
  document.addEventListener("visibilitychange", function () { if (!document.hidden) load(); });

  function fillPickers() {
    [["f-outlet", "Choose an outlet"], ["log-outlet", "All outlets"]].forEach(function (p) {
      var sel = byId(p[0]), keep = sel.value;
      clear(sel); sel.appendChild(option("", p[1]));
      S.outlets.forEach(function (o) { sel.appendChild(option(o.id, o.name)); });
      sel.value = keep;
    });
    var sku = byId("f-sku"), keep = sku.value;
    clear(sku); sku.appendChild(option("", "Choose a SKU"));
    S.skus.forEach(function (k) { sku.appendChild(option(k.id, k.code + (k.name ? " · " + k.name : ""))); });
    sku.value = keep;
    hints();
  }

  /* ---------- record form ---------- */

  var TYPE_HINT = {
    DELIVER: "Pieces you left at the outlet. Each delivery is aged from its own date for the 60-day check.",
    SALE: "What the outlet reports as sold. The gross, commission rate and your cost are copied into the entry when you record it, so later changes to the outlet or the SKU do not change it.",
    RETURN: "Pieces the outlet gave back to you.",
    LOSS: "Pieces lost, stolen or damaged while at the outlet. Enter an amount only if the outlet agreed to pay for them.",
    COUNT: "Pieces counted at the outlet. The count does not change the book. It shows the difference so you can settle it as a sale, loss or delivery.",
    REPORT: "Record that the outlet's sales report covers sales up to this date. Record each sale on it as a separate line. Statements warn when the period runs past the last report.",
    PAYMENT: "Money the outlet paid you. Enter withholding tax only as it appears on the outlet's BIR Form 2307."
  };
  var correcting = null;

  function hints() {
    var type = byId("f-type").value;
    document.querySelectorAll("#entry-form [data-for]").forEach(function (f) {
      f.hidden = f.getAttribute("data-for").split(" ").indexOf(type) < 0;
    });
    byId("f-date-label").textContent = type === "REPORT" ? "Sales reported up to (date)" : type === "COUNT" ? "Date counted" : "Date it happened";
    byId("f-qty-label").textContent = type === "COUNT" ? "Pieces counted" : "Pieces";
    byId("f-note-label").textContent = correcting ? "Why it is being corrected (required)" : "Note";
    byId("type-hint").textContent = TYPE_HINT[type] || "";
    var o = S && S.outlets.filter(function (x) { return x.id === byId("f-outlet").value; })[0];
    byId("rate-hint").textContent = o ? "blank = " + o.name + "'s rate now, " + o.rate + "%" : "blank = the outlet's rate";
    var k = S && S.skus.filter(function (x) { return x.id === byId("f-sku").value; })[0];
    byId("cost-hint").textContent = k ? (k.unitCost ? "blank = " + k.code + "'s cost now, " + k.unitCost : "blank = none (" + k.code + " has no cost)") : "blank = the SKU's cost";
    byId("f-gross").placeholder = k ? "pieces × " + k.srp : "";
  }
  // a value typed for one outlet, SKU or kind of entry must not carry over to another
  byId("f-type").addEventListener("change", function () { ["f-qty", "f-gross", "f-rate", "f-cost", "f-charge", "f-cash", "f-cwt"].forEach(function (i) { byId(i).value = ""; }); hints(); });
  byId("f-outlet").addEventListener("change", function () { byId("f-rate").value = ""; byId("f-charge").value = ""; hints(); });
  byId("f-sku").addEventListener("change", function () { byId("f-gross").value = ""; byId("f-cost").value = ""; hints(); });
  // the gross is for the pieces it was typed with; a new piece count must not keep an old gross (e.g. in a correction)
  byId("f-qty").addEventListener("input", function () {
    if (byId("f-gross").value) { byId("f-gross").value = ""; byId("type-hint").textContent = "Gross sales cleared because the pieces changed: leave it blank for pieces × SRP, or type the outlet's figure again."; }
  });

  function startCorrect(e) {
    correcting = e;
    byId("f-type").value = e.type;
    hints();
    byId("f-date").value = e.date;
    byId("f-outlet").value = e.outlet;
    byId("f-sku").value = e.sku;
    byId("f-qty").value = e.type === "PAYMENT" || e.type === "REPORT" ? "" : String(e.qty);
    byId("f-gross").value = e.type === "SALE" ? e.amountPlain : "";
    byId("f-rate").value = e.rate || "";
    byId("f-cost").value = e.unitCostPlain || "";
    byId("f-charge").value = e.type === "LOSS" && e.amount ? e.amountPlain : "";
    byId("f-cash").value = e.type === "PAYMENT" ? e.amountPlain : "";
    byId("f-cwt").value = e.type === "PAYMENT" ? e.cwtPlain : "";
    byId("f-ref").value = e.ref;
    byId("f-note").value = "";
    byId("f-type").disabled = true;
    byId("correcting-text").textContent = "Correcting " + e.describe + ". The new entry replaces it; the old one stays in the log, marked.";
    byId("correcting").hidden = false;
    byId("entry-save").textContent = "Record correction";
    hints();
    selectTab(byId("tab-record"));
    byId("f-note").focus();
  }
  function stopCorrect() {
    correcting = null;
    byId("f-type").disabled = false;
    byId("correcting").hidden = true;
    byId("entry-save").textContent = "Record";
    hints();
  }
  byId("cancel-correct").addEventListener("click", stopCorrect);

  byId("entry-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    var type = byId("f-type").value;
    var body = {
      type: type, date: byId("f-date").value, outlet: byId("f-outlet").value, sku: byId("f-sku").value,
      qty: byId("f-qty").value, rate: byId("f-rate").value, unitCost: byId("f-cost").value,
      amount: type === "SALE" ? byId("f-gross").value : type === "LOSS" ? byId("f-charge").value : type === "PAYMENT" ? byId("f-cash").value : "",
      cwt: type === "PAYMENT" ? byId("f-cwt").value : "",
      ref: byId("f-ref").value, note: byId("f-note").value, replaces: correcting ? correcting.seq : 0
    };
    if (!body.outlet) { fail(new Error("Choose the outlet.")); return; }
    if (byId("f-sku").offsetParent !== null && !body.sku) { fail(new Error("Choose the SKU.")); return; }
    // a double click or double tap must not record the same sale or payment twice
    var save = byId("entry-save");
    if (save.disabled) return;
    save.disabled = true;
    api("POST", "/api/entry", body).then(function (s) {
      ["f-qty", "f-gross", "f-rate", "f-cost", "f-charge", "f-cash", "f-cwt", "f-ref", "f-note"].forEach(function (i) { byId(i).value = ""; });
      stopCorrect();
      draw(s);
      flash("Recorded " + s.recorded + ".", "ok");
    }).catch(fail).then(function () { save.disabled = false; });
  });

  function voidEntry(e) {
    var why = window.prompt("Void " + e.describe + "?\nIt stays in the log, marked void, and stops counting. Why is it being voided?");
    if (why === null) return;
    api("POST", "/api/entry", { type: "VOID", date: S.today, replaces: e.seq, note: why }).then(function (s) {
      draw(s); flash("Recorded " + s.recorded + ".", "ok");
    }).catch(fail);
  }

  /* ---------- log ---------- */

  byId("log-outlet").addEventListener("change", drawLog);

  function drawLog() {
    var t = byId("log"), only = byId("log-outlet").value;
    var list = S.entries.filter(function (e) { return !only || e.outlet === only; }).slice().reverse();
    if (!list.length) { empty(t, S.entries.length ? "No entries for this outlet." : "Nothing recorded yet."); return; }
    table(t, ["#", "Date", "Recorded", "What", "Pieces", "Amount (PHP)", "Detail", "Reference", "Status", ""],
      list.map(function (e) {
        var detail = e.type === "SALE" ? e.rate + "% = " + e.commissionText + (e.unitCostText ? " · cost " + e.unitCostText : " · no cost")
          : e.type === "PAYMENT" ? "withholding " + e.cwtText
          : e.type === "LOSS" ? (e.amount ? "charged" : "not charged") + (e.unitCostText ? " · cost " + e.unitCostText : "")
          : e.type === "VOID" ? "voids #" + e.replaces : "";
        var status = el("span");
        if (e.replacedBy) status.appendChild(chip("replaced by #" + e.replacedBy, "red"));
        else if (e.type === "VOID") status.appendChild(chip("void", "amber"));
        else status.appendChild(chip(e.replaces ? "corrects #" + e.replaces : "counts", e.replaces ? "amber" : "green"));
        if (e.note) status.appendChild(el("span", "small", " " + e.note));
        var act = el("span", "acts");
        if (!e.replacedBy && e.type !== "VOID") {
          act.appendChild(button("Correct", function () { startCorrect(e); }));
          act.appendChild(button("Void", function () { voidEntry(e); }));
        }
        var amount = e.type === "SALE" || e.type === "PAYMENT" || (e.type === "LOSS" && e.amount) ? e.amountText : "";
        var pieces = e.type === "DELIVER" || e.type === "SALE" || e.type === "RETURN" || e.type === "LOSS" || e.type === "COUNT" ? e.qty : "";
        return { cls: e.replacedBy || e.type === "VOID" ? "gone" : "", cells: [
          "#" + e.seq, e.date, when(e.recorded), what(e), pieces, amount, detail, e.ref, status, act] };
      }), [false, false, false, false, true, true]);
    t.querySelectorAll("tbody td:nth-child(2)").forEach(function (td) { td.classList.add("date"); });
  }
  function what(e) {
    var w = el("span", "", e.typeLabel);
    w.appendChild(el("span", "sub2", e.outletName + (e.skuCode ? " · " + e.skuCode : "")));
    return w;
  }
  function when(iso) { var d = new Date(iso); return isNaN(d) ? iso : d.toLocaleString(undefined, { year: "numeric", month: "short", day: "numeric", hour: "2-digit", minute: "2-digit" }); }

  /* ---------- stock & aging ---------- */

  function drawStock() {
    var t = byId("stock");
    if (!S.stock.length) empty(t, "Nothing delivered yet.");
    else table(t, ["Outlet", "SKU", "Delivered", "Sold", "Returned", "Lost", "On hand", "Last count"],
      S.stock.map(function (p) {
        var c = el("span");
        if (p.lastCount === null) c.textContent = "never counted";
        else {
          c.appendChild(document.createTextNode(p.lastCountQty + " on " + p.lastCount + " "));
          c.appendChild(p.variance === 0 ? chip("matches", "green") : chip((p.variance > 0 ? "+" : "") + p.variance + " vs book", "red"));
        }
        return { cells: [p.outletName, p.skuCode, p.delivered, p.sold, p.returned, p.lost, p.onHand, c] };
      }), [false, false, true, true, true, true, true]);

    var vat = S.settings.vat, note = byId("vat-note");
    note.textContent = vat === "VAT" ? "You are set as VAT-registered: pieces still at an outlet after the deemed-sale day may be treated as sold for VAT. Confirm with your accountant."
      : vat === "NON_VAT" ? "You are set as not VAT-registered. The 60-day rule is about VAT, so this table is for information only. Check it again if you register for VAT."
      : "Your VAT status is not set (Setup). Until you set it, the warnings are shown as if you are VAT-registered.";
    var a = byId("aging");
    if (!S.aging.length) { empty(a, "No pieces are out at any outlet."); return; }
    function st(code, label) { return chip(label, code === "PAST" ? "red" : code === "SOON" ? "amber" : code === "OK" ? "green" : ""); }
    table(a, ["Outlet", "SKU", "Delivered", "Days out", "Deemed-sale day", "Left, oldest sold first", "Left, worst case", "Status", "Worst case"],
      S.aging.map(function (r) {
        return { cells: [r.outletName, r.skuCode, r.delivered + " (#" + r.deliverySeq + ", " + r.deliveredQty + " pcs)", r.ageDays, r.deemedDay,
          r.left, r.worstLeft, st(r.status, r.statusLabel), st(r.worst, r.worstLabel)] };
      }), [false, false, false, true, false, true, true]);
  }

  /* ---------- settlements ---------- */

  byId("period-form").addEventListener("submit", function (ev) { ev.preventDefault(); reconcile(); });

  function reconcile() {
    if (!S) return;
    var from = byId("p-from").value, to = byId("p-to").value;
    var t = byId("recon"), w = byId("recon-warnings");
    clear(w);
    if (!S.outlets.length) { empty(t, "Add an outlet in Setup first."); return; }
    api("GET", "/api/reconcile?from=" + encodeURIComponent(from) + "&to=" + encodeURIComponent(to)).then(function (r) {
      function margin(x) { return !x.hasLines ? "no sales or losses in the period" : x.margin === null ? "not shown: " + (x.linesWithoutCost ? x.linesWithoutCost + " line(s) without cost" : "a line has no cost") : x.margin + (x.marginPct ? " (" + x.marginPct + ")" : ""); }
      var rows = r.rows.map(function (x) {
        var link = el("a", "btn ghost small", "Statement");
        link.href = "/api/statement.html?outlet=" + encodeURIComponent(x.outlet) + "&from=" + encodeURIComponent(r.from) + "&to=" + encodeURIComponent(r.to);
        link.target = "_blank"; link.rel = "noopener";
        link.setAttribute("aria-label", "Statement for " + x.name);
        var rep = el("span");
        rep.appendChild(x.reportedThrough === null ? chip("no report", "red") : x.reportedThrough < r.to ? chip("up to " + x.reportedThrough, "amber") : chip("up to " + x.reportedThrough, "green"));
        var bal = el("span", x.closingNegative ? "neg" : "", x.closingNegative ? x.closing + " (overpaid)" : x.closing);
        return { cells: [x.name, rep, x.piecesSold, x.gross, x.commission, x.due, x.paid, bal, margin(x), x.onHand, link] };
      });
      rows.push({ cls: "total", cells: ["All outlets", "", r.total.piecesSold, r.total.gross, r.total.commission, r.total.due, r.total.paid, r.total.closing,
        r.total.margin === null ? "not shown: some lines have no cost" : r.total.margin + (r.total.marginPct ? " (" + r.total.marginPct + ")" : ""), r.total.onHand, ""] });
      table(t, ["Outlet", "Sales reported", "Pieces sold", "Gross", "Commission", "Owed for period", "Paid", "Balance owed", "Margin", "Pieces still out", ""],
        rows, [false, false, true, true, true, true, true, true, true, true]);
      r.rows.forEach(function (x) {
        if (!x.warnings.length) return;
        w.appendChild(el("h3", "", x.name));
        var ul = el("ul", "findings");
        x.warnings.forEach(function (m) { var li = el("li", "warn"); li.appendChild(el("strong", "", "check")); li.appendChild(document.createTextNode(m)); ul.appendChild(li); });
        w.appendChild(ul);
      });
    }).catch(fail);
  }

  /* ---------- setup ---------- */

  function drawSetup() {
    var st = S.settings;
    byId("s-name").value = st.makerName;
    byId("s-vat").value = st.vat;
    byId("s-size").value = st.size;
    byId("s-days").value = String(st.deemedSaleDays);
    byId("s-warn").value = String(st.warnBeforeDays);

    var o = byId("outlets");
    if (!S.outlets.length) empty(o, "No outlets yet.");
    else table(o, ["Outlet", "Kind", "Commission now", "Sales recorded at", "Notes", ""], S.outlets.map(function (x) {
      return { cells: [x.name, x.kindLabel, x.rate + "%", rates(x.salesByRate, "%"), x.notes, button("Edit", function () { editOutlet(x); })] };
    }));
    var k = byId("skus");
    if (!S.skus.length) empty(k, "No SKUs yet.");
    else table(k, ["Code", "Name", "Retail price (PHP)", "Your cost (PHP)", "Sales and losses recorded at cost", ""], S.skus.map(function (x) {
      return { cells: [x.code, x.name, x.srp, x.unitCost === null ? "not set" : x.unitCost, rates(x.salesByCost, ""), button("Edit", function () { editSku(x); })] };
    }), [false, false, true, true]);
  }
  function rates(map, suffix) {
    var keys = Object.keys(map);
    if (!keys.length) return "none yet";
    return keys.map(function (r) { return r + suffix + ": #" + map[r].join(", #"); }).join(" · ");
  }

  byId("settings-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    api("POST", "/api/settings", { makerName: byId("s-name").value, vat: byId("s-vat").value, size: byId("s-size").value,
      deemedSaleDays: byId("s-days").value, warnBeforeDays: byId("s-warn").value }).then(function (s) { draw(s); flash("Saved your business details.", "ok"); }).catch(fail);
  });

  function editOutlet(x) {
    byId("o-id").value = x.id; byId("o-name").value = x.name; byId("o-kind").value = x.kind; byId("o-rate").value = x.rate; byId("o-notes").value = x.notes;
    byId("outlet-form-title").textContent = "Edit " + x.name;
    byId("o-save").textContent = "Save outlet"; byId("o-cancel").hidden = false;
    var keys = Object.keys(x.salesByRate), eff = byId("o-rate-effect");
    eff.hidden = !keys.length;
    eff.textContent = keys.length ? "A new rate applies only to sales you record from now on. Already recorded: " + rates(x.salesByRate, "%")
      + ". These keep their rate. If the new rate should apply to any of them, correct those entries in the log." : "";
    byId("o-name").focus();
  }
  function resetOutlet() {
    ["o-id", "o-name", "o-rate", "o-notes"].forEach(function (i) { byId(i).value = ""; });
    byId("o-kind").value = "GO_LOKAL"; byId("outlet-form-title").textContent = "Add an outlet";
    byId("o-save").textContent = "Add outlet"; byId("o-cancel").hidden = true; byId("o-rate-effect").hidden = true;
  }
  byId("o-cancel").addEventListener("click", resetOutlet);
  byId("outlet-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    api("POST", "/api/outlet", { id: byId("o-id").value, name: byId("o-name").value, kind: byId("o-kind").value, rate: byId("o-rate").value, notes: byId("o-notes").value })
      .then(function (s) { var was = byId("o-id").value; draw(s); resetOutlet(); flash(was ? "Saved the outlet." : "Added the outlet.", "ok"); }).catch(fail);
  });

  function editSku(x) {
    byId("k-id").value = x.id; byId("k-code").value = x.code; byId("k-name").value = x.name; byId("k-srp").value = x.srpPlain; byId("k-cost").value = x.unitCostPlain;
    byId("sku-form-title").textContent = "Edit " + x.code;
    byId("k-save").textContent = "Save SKU"; byId("k-cancel").hidden = false;
    var keys = Object.keys(x.salesByCost), eff = byId("k-cost-effect");
    eff.hidden = !keys.length;
    eff.textContent = keys.length ? "A new price or cost applies only to entries recorded from now on. Already recorded: " + rates(x.salesByCost, "")
      + ". These keep their figures. To change any of them, correct that entry in the log." : "";
    byId("k-code").focus();
  }
  function resetSku() {
    ["k-id", "k-code", "k-name", "k-srp", "k-cost"].forEach(function (i) { byId(i).value = ""; });
    byId("sku-form-title").textContent = "Add a SKU"; byId("k-save").textContent = "Add SKU"; byId("k-cancel").hidden = true; byId("k-cost-effect").hidden = true;
  }
  byId("k-cancel").addEventListener("click", resetSku);
  byId("sku-form").addEventListener("submit", function (ev) {
    ev.preventDefault();
    api("POST", "/api/sku", { id: byId("k-id").value, code: byId("k-code").value, name: byId("k-name").value, srp: byId("k-srp").value, unitCost: byId("k-cost").value })
      .then(function (s) { var was = byId("k-id").value; draw(s); resetSku(); flash(was ? "Saved the SKU." : "Added the SKU.", "ok"); }).catch(fail);
  });

  load();
})();
