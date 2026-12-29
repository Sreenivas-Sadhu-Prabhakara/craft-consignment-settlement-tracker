# Craft Consignment Settlement Tracker

A free, local tool for Philippine crafters who consign goods to DTI Go Lokal! stores and OTOP hubs. It **tracks SKUs placed per outlet**, **records sell-through, returns, losses and payments** in an append-only log, and **reconciles settlements and margins across outlets**, with a printable statement for each store.

Part of [Open MSME](https://sreenivas-sadhu-prabhakara.github.io/openmsme/), open-source tools for micro and small businesses in India and the Philippines. Explainer: <https://sreenivas-sadhu-prabhakara.github.io/craft-consignment-settlement-tracker/>

## What it does

- **Outlets and SKUs.** Each outlet carries the commission rate from your agreement (no default). Each SKU carries its retail price and, optionally, your cost per piece. Look-alike names ("Go Lokal! SM North" / "golokal sm-north") are refused.
- **One append-only movement log.** Deliveries, sales reported by the outlet, returns to you, pieces lost or damaged at the outlet (optionally charged to it), stock counts, the date an outlet's sales report covers up to, and payments (cash plus withholding tax kept). Nothing is edited or deleted. *Correct* adds a new entry replacing the original; *Void* cancels it. Both stay visible and marked. Every entry has a user-set event date and a separate recording time from the clock.
- **Stock per outlet and SKU** is derived by replaying the log in event-date order (same-day order fixed: deliveries, then sales and losses, then returns, then counts). A sale, return or loss larger than the outlet's stock *on that date* is refused, including a back-dated one that would break a later entry. Counts never change the book; they show the difference.
- **Snapshots.** The gross, commission rate and unit cost are copied into each sale when it is recorded, so a later rate, price or cost change never rewrites history. Editing an outlet or SKU lists the entries recorded at the old figures, by number, before you save.
- **Settlement statement per outlet and period** (`/api/statement.html`): sales with commission per line, lost pieces charged, opening balance, cash received, *Less: Creditable Withholding Tax*, closing balance (overpayment shown as such), stock held at period end and batch aging. It warns when no sales report is recorded or the latest one ends before the period. It also warns when a count disagreed and when entries were recorded after the period. It carries no margin.
- **Reconcile across outlets**: pieces sold, gross, commission, owed, paid, balance, margin (shown only when every sale and loss line has a cost) and pieces still out, per outlet with totals.
- **60-day deemed-sale aging**: each delivery batch is aged from its own date, with an estimate (oldest sold first) and a worst case (newest sold first).

## Who it's for

Philippine crafters (weavers, basket makers, potters, woodcarvers, food-gift makers) supplying Go Lokal! stores, OTOP hubs and other consignment outlets.

## The named rules it implements

| Rule | What the tool does | Source (checked) |
| --- | --- | --- |
| Tax Code Sec. 106(B)(3), RA 8424: consigned goods not sold within 60 days from the date consigned are deemed sold (VAT-registered seller) | Ages every delivery batch; deemed-sale day = delivery date + 60; warns from 15 days before (the tool's own default). Both are settings. Unset VAT status is treated as VAT-registered. | <https://lawphil.net/statutes/repacts/ra1997/ra_8424_1997.html>. 1997 text read; no later change found; consolidated copy not read (law check, 22 Dec 2026) |
| RA 11976 (Ease of Paying Taxes Act): the Invoice is the document that supports a sale; Official Receipts no longer do | Statement states it is not an Invoice, not an Official Receipt and not a BIR e-invoice. The tool issues no Invoice. | <https://lawphil.net/statutes/repacts/ra2024/ra_11976_2024.html> (law check, 22 Dec 2026) |
| RA 11976 taxpayer size: micro below PHP 3M; small 3M to below 20M; medium 20M to below 1B; large 1B and up | Stored as the maker states it (Setup); not used in any calculation | Same as above |
| BIR e-invoicing (RR 11-2025, RMC 98-2026, RMC 123-2026): compulsory for covered taxpayers from 1 May 2027 | Every statement says it is not a BIR electronic invoice | <https://www.reyestacandong.com/revenue-memorandum-circular-rmc-no-123-2026/> (law check, 22 Dec 2026) |
| RMC 112-2026: withholding line on invoices labelled "Less: Creditable Withholding Tax" (or "Less: Withholding Tax" / "Less: CWT"), below the total, not reducing gross sales | Statement uses "Less: Creditable Withholding Tax" below the total; gross is never reduced | <https://www.aureadalaw.com/post/bir-rmc-no-112-2026-new-rules-on-creditable-withholding-tax-in-sales-invoices-and-compliance-deadl> (law check, 22 Dec 2026) |
| BIR Form 2307, Certificate of Creditable Tax Withheld at Source: the payee claims the withheld tax with it | Withholding is entered as shown on the outlet's 2307 and counts as paid | <https://www.pwc.com/ph/en/tax/tax-publications/taxwise-or-otherwise/2019-taxwise-or-otherwise/revisiting-the-rules-on-claiming-withholding-tax-credits.html>, <https://wise.com/ph/blog/bir-2307-meaning> (third-party; no bir.gov.ph page found; searched 29 Dec 2026) |
| One Town One Product Act (RA 11960) and DTI Go Lokal! terms | Named only. **Commission, payout timing and who invoices the buyer were not found**; all are yours to enter from your agreement | <https://lawphil.net/statutes/repacts/ra2023/ra_11960_2023.html> (law check, 22 Dec 2026: Go Lokal! terms not settled) |
| Commission rounding | Per sale line, half up to the centavo; totals are sums of rounded lines | This tool's own choice. Check your agreement. |

All rule text and figures live in one file: [`Rules.java`](src/main/java/openmsme/consign/domain/Rules.java). The two numbers you may need to change (60 days, 15 days' warning) are settings in the data file.

## Install and run

Java 21+ and Maven. No runtime dependencies (the JDK's built-in `com.sun.net.httpserver` only); JUnit 5 is test scope.

```sh
mvn -q package
java -jar target/craft-consignment-settlement-tracker.jar
# options
java -jar target/craft-consignment-settlement-tracker.jar -addr 127.0.0.1:8137 -data ~/consignment.json
# tests
mvn -q test
```

Open <http://127.0.0.1:8080/>.

| Flag | Default | Meaning |
| --- | --- | --- |
| `-addr` | `127.0.0.1:8080` | Address to listen on (loopback only by default). |
| `-data` | `./craft-consignment-settlement-tracker-data.json` | The local data file. |

Everything is kept in that one JSON file, written atomically with owner-only (`rw-------`) permissions, so only your user account (and an administrator of the machine) can read it. A refused change is rolled back. An empty, cut-off, foreign or inconsistent file is refused at start-up with a message, never opened as empty. The tool makes no outbound network call; the page loads nothing from outside the jar.

Layout: `src/main/java/openmsme/consign/domain` (pure rules, no I/O) · `src/main/java/openmsme/consign/app` (JSON, file store, HTTP server) · `src/main/resources/web` (UI) · `docs/` (GitHub Pages explainer).

## Scope and accuracy

- **Not an Invoice, not tax advice.** It does not issue Invoices or credit memos, compute VAT or percentage tax, file anything, or decide who invoices the buyer.
- **Only what you typed.** Unreported outlet sales are on no statement. Each statement shows the date the last sales report covers, and warns when that is before the period end.
- **FIFO aging is an estimate.** You cannot name the delivery a sale or return came from. The tool assumes oldest first and shows a newest-first worst case beside it.
- **The 60-day rule** was read from the 1997 Tax Code text. How days are counted in your case, and whether it applies to you, is for your accountant.
- **No Go Lokal!/OTOP terms built in.** Commission rates, payout timing and loss responsibility are yours to enter. No payout due dates or overdue flags.
- **One machine.** No sync between devices; back up by copying the data file.
- **No hash chain.** The log is append-only through the tool, but it is not tamper-evident: someone with access to the JSON file can edit it. A hand edit that breaks the stock arithmetic is caught at start-up; one that keeps it consistent is not.
