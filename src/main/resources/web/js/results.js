// Renders backtest results: comparison, per-instrument verdicts, breakdowns, ledger, report.

import {
  $$, h, s, replaceChildren, icon, formatInt, formatPercent, formatDate, formatDateRange,
  share, plural, countUp, debounce, prefersReducedMotion,
} from "./dom.js";
import { tip } from "./tooltip.js";
import { priceChart } from "./chart.js";

const PAGE_SIZE = 50;
const DAY_ORDER = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const SIDE_COLOUR = { up: "var(--buy)", flat: "var(--flat)", down: "var(--sell)" };

// --- split bar: BUY wins | flat | SELL wins -----------------------------------

/** Counts of windows where the price rose, did not move, and fell. */
function tally(rows) {
  const t = { up: 0, flat: 0, down: 0 };
  for (const row of rows) t[row.move] += 1;
  t.total = t.up + t.flat + t.down;
  return t;
}

const fromStats = (buy, sell) => {
  const t = { up: buy.wins, flat: buy.flats, down: sell.wins };
  t.total = t.up + t.flat + t.down;
  return t;
};

function splitBar(t, { title, tall = false }) {
  const parts = [
    { key: "up", cls: "buy", name: "BUY won", count: t.up },
    { key: "flat", cls: "flat", name: "Flat", count: t.flat },
    { key: "down", cls: "sell", name: "SELL won", count: t.down },
  ];
  const describe = parts.map((p) => `${p.name} ${formatInt(p.count)} (${formatPercent(share(p.count, t.total))})`).join(", ");
  const bar = h("div", { class: tall ? "split split--tall" : "split", role: "img", "aria-label": `${title}: ${describe} of ${plural(t.total, "trade")}` });
  for (const p of parts) {
    if (p.count === 0) continue;
    const seg = h("div", { class: `split__seg split__seg--${p.cls}`, style: { "flex-grow": String(p.count) } },
      h("span", { class: "split__label", text: formatPercent(share(p.count, t.total)) }));
    tip(seg, title, parts.map((q) => ({
      colour: SIDE_COLOUR[q.key],
      value: `${formatInt(q.count)} · ${formatPercent(share(q.count, t.total))}`,
      name: q.name,
    })));
    bar.append(seg);
  }
  return bar;
}

/** Hides labels that do not fit inside their segment (never clipped). */
export function fitLabels(root = document) {
  for (const seg of $$(".split__seg", root)) {
    const label = seg.firstElementChild;
    seg.classList.remove("is-tight");
    if (label && label.scrollWidth + 12 > seg.clientWidth) seg.classList.add("is-tight");
  }
}

const legend = () => h("ul", { class: "legend", "aria-label": "Colours" },
  h("li", {}, h("span", { class: "swatch swatch--buy" }), "BUY won (price rose)"),
  h("li", {}, h("span", { class: "swatch swatch--flat" }), "Flat"),
  h("li", {}, h("span", { class: "swatch swatch--sell" }), "SELL won (price fell)"));

// --- page --------------------------------------------------------------------

/** The first screen, before any backtest. */
export function renderWelcome(container, { canRun, onRun, onGuide, onTour }) {
  replaceChildren(container,
    h("article", { class: "card welcome reveal" },
      h("img", { class: "welcome__logo", src: "/img/sobek-ii-logo.webp", alt: "Sobek II, Forex Price Analysis, built with Java", width: "1600", height: "534" }),
      h("div", { class: "welcome__body" },
        h("p", { class: "eyebrow", text: "Time-of-day backtesting" }),
        h("h2", { class: "welcome__title", text: "How often did the market move your way?" }),
        h("p", { class: "welcome__text", text: "Sobek II replays your historical candles and simulates a BUY and a SELL in every trade window you define, then tells you, day by day and hour by hour, which side would have won." }),
        h("ol", { class: "steps" },
          step("I", "Choose price data", "Pick files from the server's library or add your own MetaTrader CSV exports."),
          step("II", "Set the terms", "Limit the period, session, days and volume, and decide how trades are placed."),
          step("III", "Run the backtest", "Read the verdict, compare instruments and inspect every single trade.")),
        h("div", { class: "welcome__cta" },
          h("button", { type: "button", class: "btn btn--primary", disabled: !canRun, on: { click: onRun } },
            h("span", { class: "btn__label", text: "Run with these settings" }), h("span", { class: "btn__seal", "aria-hidden": "true" })),
          h("button", { type: "button", class: "btn btn--outline welcome__tour", on: { click: onTour } }, icon("compass"), "Take the guided tour"),
          h("button", { type: "button", class: "link-btn", text: "Read the guide", on: { click: onGuide } })))));
}

function step(numeral, title, text) {
  return h("li", { class: "step" },
    h("span", { class: "numeral", "aria-hidden": "true", text: numeral }),
    h("h3", { class: "step__title", text: title }),
    h("p", { class: "step__text", text }));
}

/**
 * Shows a backtest answer.
 * @param {HTMLElement} container
 * @param {object} result  the /api/backtest answer
 * @param {object} actions  onDownloadReport, onExportTrades
 */
export function renderResults(container, result, { onDownloadReport, onExportTrades, ranAt }) {
  const files = result.files;
  const ok = files.filter((f) => f.status === "ok");
  const failed = files.filter((f) => f.status !== "ok");
  const totalTrades = ok.reduce((sum, f) => sum + f.tradeCount, 0);

  const tabs = [];
  if (files.length > 1) tabs.push({ id: "overview", label: "Overview", render: () => overview(files, open) });
  for (const file of files) tabs.push({ id: `file-${tabs.length}`, label: file.name, file, render: () => (file.status === "ok" ? fileView(file) : fileError(file)) });
  tabs.push({ id: "report", label: "Text report", render: () => reportView(result.report, onDownloadReport) });

  const tablist = h("div", { class: "tabs", role: "tablist", "aria-label": "Result views" });
  const panel = h("div", { class: "tabpanel", role: "tabpanel", tabindex: "0" });

  function open(index, focus = false) {
    tabs.forEach((tab, i) => {
      tab.button.setAttribute("aria-selected", String(i === index));
      tab.button.tabIndex = i === index ? 0 : -1;
    });
    panel.setAttribute("aria-labelledby", tabs[index].button.id);
    replaceChildren(panel, tabs[index].render());
    requestAnimationFrame(() => fitLabels(panel));
    if (focus) tabs[index].button.focus();
  }

  tabs.forEach((tab, index) => {
    const file = tab.file;
    tab.button = h("button", {
      type: "button", class: "tab", role: "tab", id: `tab-${tab.id}`, "aria-controls": "results-panel",
      on: { click: () => open(index) },
    },
    file && file.status !== "ok" ? h("span", { class: "tab__badge", title: "Could not be read" }) : null,
    tab.label,
    file && file.status === "ok" ? h("span", { class: "tab__count", text: `(${formatInt(file.tradeCount)})` }) : null);
    tablist.append(tab.button);
  });
  panel.id = "results-panel";
  tablist.addEventListener("keydown", (event) => {
    const current = tabs.findIndex((tab) => tab.button.getAttribute("aria-selected") === "true");
    const next = { ArrowRight: current + 1, ArrowLeft: current - 1, Home: 0, End: tabs.length - 1 }[event.key];
    if (next === undefined) return;
    event.preventDefault();
    open((next + tabs.length) % tabs.length, true);
  });

  const notices = [];
  if (result.warnings?.length) notices.push(noticeCard("warning", "Note", result.warnings.map(capitalise)));
  if (failed.length) {
    notices.push(noticeCard("problem",
      failed.length === files.length ? "No file could be read" : `${plural(failed.length, "file")} could not be read; the others were tested`,
      failed.map((f) => f.error)));
  }

  const when = ranAt.toLocaleString("en-GB", { day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" });
  replaceChildren(container,
    h("header", { class: "results__head reveal" },
      h("div", {},
        h("p", { class: "eyebrow", text: `Backtest report · ${when}` }),
        h("h2", { class: "results__title", tabindex: "-1", id: "results-heading", text: `${plural(ok.length, "instrument")} · ${plural(totalTrades, "trade")}` }),
        h("p", { class: "results__lede" }, capitalise(result.filters), h("br"), capitalise(result.schedule.description), ".")),
      h("div", { class: "results__actions" },
        h("button", { type: "button", class: "btn btn--outline", on: { click: onDownloadReport } }, icon("doc"), "Download report"),
        h("button", { type: "button", class: "btn btn--outline", disabled: totalTrades === 0, on: { click: onExportTrades } }, icon("table"), "Export trades"))),
    notices,
    h("div", { class: "reveal", style: { "--i": "1" } }, tablist, panel));
  open(0);
}

// --- overview ---------------------------------------------------------------

function overview(files, open) {
  const rows = files.map((file, index) => {
    const go = () => open(index + 1, true);
    if (file.status !== "ok") {
      return h("tr", { class: "is-link", on: { click: go } },
        h("td", {}, h("span", { class: "strong", text: file.name })),
        h("td", { colspan: "6", class: "muted", text: "Could not be read. Open it for the details." }));
    }
    const t = fromStats(file.buy, file.sell);
    return h("tr", { class: "is-link", on: { click: go }, title: `Open ${file.name}` },
      h("td", {}, h("span", { class: "strong", text: file.name }), h("br"), h("span", { class: "muted", text: file.source === "upload" ? "Uploaded" : "Library" })),
      h("td", { class: "num", text: formatInt(file.tradeCount) }),
      h("td", { class: "bar-cell" }, t.total ? splitBar(t, { title: file.name }) : h("span", { class: "muted", text: "No trades" })),
      h("td", { class: "num", text: formatPercent(file.buy.winRate) }),
      h("td", { class: "num", text: formatPercent(file.sell.winRate) }),
      h("td", { class: "num", text: formatInt(file.buy.flats) }),
      h("td", { class: "num", text: formatInt(file.skippedCount) }));
  });
  return h("article", { class: "card reveal", style: { "--i": "2" } },
    cardHead("Comparison", "Each instrument's share of windows won by BUY and by SELL. Select a row for the details."),
    legend(),
    h("div", { class: "table-wrap" },
      h("table", { class: "table" },
        h("thead", {}, h("tr", {},
          h("th", { scope: "col", text: "Instrument" }),
          h("th", { scope: "col", class: "num", text: "Trades" }),
          h("th", { scope: "col", text: "BUY won · flat · SELL won" }),
          h("th", { scope: "col", class: "num", text: "BUY win %" }),
          h("th", { scope: "col", class: "num", text: "SELL win %" }),
          h("th", { scope: "col", class: "num", text: "Flat" }),
          h("th", { scope: "col", class: "num", text: "Skipped" }))),
        h("tbody", {}, rows))));
}

// --- one instrument -----------------------------------------------------------

function fileView(file) {
  const parts = [];
  const chart = file.chart ? priceChart(file) : null;
  // Scrolls the chart into view first: the trade's tooltip closes whenever the page scrolls.
  const locate = chart && ((trade) => {
    const rect = chart.element.getBoundingClientRect();
    if (rect.top >= 0 && rect.bottom <= window.innerHeight) {
      chart.focusTrade(trade);
      return;
    }
    let done = false;
    const go = () => {
      if (done) return;
      done = true;
      window.removeEventListener("scrollend", go);
      chart.focusTrade(trade);
    };
    window.addEventListener("scrollend", go);
    setTimeout(go, 900);
    chart.element.scrollIntoView({ behavior: prefersReducedMotion() ? "auto" : "smooth", block: "center" });
  });
  if (file.tradeCount === 0) {
    parts.push(h("article", { class: "card reveal", style: { "--i": "2" } },
      cardHead("No trades", file.barsAfterFilters === 0
        ? "No candles are left after the filters. Check the period, session, days and volume."
        : "No trade window had candles at both its opening and closing time."),
      statsRow(file)));
    if (chart) parts.push(chart.element);
  } else {
    parts.push(verdict(file));
    if (chart) parts.push(chart.element);
    parts.push(breakdown("By day of the week", "How each weekday's windows split between the two sides.",
      groupBy(file.trades, (t) => t.day, DAY_ORDER).map(([day, rows]) => ({ label: dayName(day, file), rows })), file));
    const windows = groupBy(file.trades, (t) => `${t.open} → ${t.close}`).sort((a, b) => a[0].localeCompare(b[0]));
    parts.push(breakdown("By time window", "The same split for each window of the day, across every day tested.",
      windows.map(([label, rows]) => ({ label, rows })), file));
    parts.push(ledger(file, locate));
  }
  if (file.missed.length) parts.push(skipped(file));
  parts.forEach((part, i) => part.style.setProperty("--i", String(i + 2)));
  return h("div", {}, parts);
}

function verdict(file) {
  const buyRate = Number(file.buy.winRate);
  const sellRate = Number(file.sell.winRate);
  const leader = buyRate === sellRate ? null : buyRate > sellRate ? "BUY" : "SELL";
  const rate = Math.max(buyRate, sellRate);
  const wins = leader === "SELL" ? file.sell.wins : file.buy.wins;
  const value = h("p", { class: "verdict__value" }, "0");
  countUp(value, rate, { decimals: 1, suffix: "%" });

  const range = file.firstDate ? formatDateRange(file.firstDate, file.lastDate) : "";
  return h("article", { class: "card verdict reveal" },
    h("figure", { class: "verdict__figure" },
      h("p", { class: "verdict__label", text: leader ? `${leader} won more often` : "An even split" }),
      value,
      h("figcaption", { class: "verdict__caption",
        text: leader
          ? `${leader} won ${formatInt(wins)} of ${plural(file.tradeCount, "window")}${range ? `, ${range}` : ""}.`
          : `BUY and SELL each won ${formatInt(file.buy.wins)} of ${plural(file.tradeCount, "window")}.` })),
    h("div", { class: "verdict__chart" },
      legend(),
      splitBar(fromStats(file.buy, file.sell), { title: file.name, tall: true }),
      h("div", { class: "split-scale", "aria-hidden": "true" }, h("span", { text: "0%" }), h("span", { text: "50%" }), h("span", { text: "100%" }))),
    h("div", { class: "verdict__stats" }, statsRow(file)));
}

function statsRow(file) {
  const stat = (label, value, note) => h("div", { class: "stat" },
    h("p", { class: "stat__label", text: label }),
    h("p", { class: "stat__value", text: value }),
    note ? h("p", { class: "stat__note", text: note }) : null);
  return h("div", { class: "stats" },
    stat("Trades", formatInt(file.tradeCount), file.firstDate ? formatDateRange(file.firstDate, file.lastDate) : null),
    stat("BUY win rate", formatPercent(file.buy.winRate), `${formatInt(file.buy.wins)} won · ${formatInt(file.buy.losses)} lost`),
    stat("SELL win rate", formatPercent(file.sell.winRate), `${formatInt(file.sell.wins)} won · ${formatInt(file.sell.losses)} lost`),
    stat("Flat", formatInt(file.buy.flats), "price unchanged"),
    stat("Skipped windows", formatInt(file.skippedCount), file.skippedCount ? "candles missing" : "no gaps"),
    stat("Candles kept", formatInt(file.barsAfterFilters), `of ${formatInt(file.barsRead)} read`));
}

function breakdown(title, subtitle, groups, file) {
  const rows = groups.map(({ label, rows: trades }) => {
    const t = tally(trades);
    return h("tr", {},
      h("th", { scope: "row", class: "strong", text: label }),
      h("td", { class: "num", text: formatInt(t.total) }),
      h("td", { class: "bar-cell" }, splitBar(t, { title: `${file.name} · ${label}` })),
      h("td", { class: "num", text: formatPercent(share(t.up, t.total)) }),
      h("td", { class: "num", text: formatPercent(share(t.down, t.total)) }),
      h("td", { class: "num", text: formatInt(t.flat) }));
  });
  const all = fromStats(file.buy, file.sell);
  return h("article", { class: "card reveal" },
    cardHead(title, subtitle),
    legend(),
    h("div", { class: "table-wrap" },
      h("table", { class: "table" },
        h("thead", {}, h("tr", {},
          h("th", { scope: "col", text: title.startsWith("By day") ? "Day" : "Window" }),
          h("th", { scope: "col", class: "num", text: "Trades" }),
          h("th", { scope: "col", text: "BUY won · flat · SELL won" }),
          h("th", { scope: "col", class: "num", text: "BUY win %" }),
          h("th", { scope: "col", class: "num", text: "SELL win %" }),
          h("th", { scope: "col", class: "num", text: "Flat" }))),
        h("tbody", {}, rows),
        h("tfoot", {}, h("tr", {},
          h("th", { scope: "row", text: "All" }),
          h("td", { class: "num", text: formatInt(all.total) }),
          h("td", { class: "bar-cell" }),
          h("td", { class: "num", text: formatPercent(file.buy.winRate) }),
          h("td", { class: "num", text: formatPercent(file.sell.winRate) }),
          h("td", { class: "num", text: formatInt(all.flat) }))))));
}

function ledger(file, locate) {
  const state = { day: "", window: "", move: "", page: 0 };
  const days = DAY_ORDER.filter((d) => file.trades.some((t) => t.day === d));
  const windows = [...new Set(file.trades.map((t) => `${t.open} → ${t.close}`))].sort();
  const body = h("div", {});
  const count = h("p", { class: "filters__count", "aria-live": "polite" });

  const select = (id, label, options, key) => h("div", { class: "field" },
    h("label", { for: id, text: label }),
    h("select", { class: "select", id, on: { change: (event) => { state[key] = event.target.value; state.page = 0; draw(); } } },
      options.map(([value, text]) => h("option", { value, text }))));

  const uid = Math.random().toString(36).slice(2, 8);
  const filters = h("div", { class: "filters", role: "group", "aria-label": "Filter the trades" },
    select(`lf-day-${uid}`, "Day", [["", "Every day"], ...days.map((d) => [d, dayName(d, file)])], "day"),
    select(`lf-win-${uid}`, "Window", [["", "Every window"], ...windows.map((w) => [w, w])], "window"),
    select(`lf-move-${uid}`, "Price", [["", "Any move"], ["up", "Rose (BUY won)"], ["down", "Fell (SELL won)"], ["flat", "Unchanged"]], "move"),
    count);

  function draw() {
    const rows = file.trades.filter((t) =>
      (!state.day || t.day === state.day)
      && (!state.window || `${t.open} → ${t.close}` === state.window)
      && (!state.move || t.move === state.move));
    const pages = Math.max(1, Math.ceil(rows.length / PAGE_SIZE));
    state.page = Math.min(state.page, pages - 1);
    const first = state.page * PAGE_SIZE;
    const shown = rows.slice(first, first + PAGE_SIZE);
    count.textContent = rows.length
      ? `Showing ${formatInt(first + 1)}–${formatInt(first + shown.length)} of ${plural(rows.length, "trade")}`
      : "No trades match";

    replaceChildren(body,
      rows.length === 0 ? h("p", { class: "empty-note", text: "No trade matches these filters." }) :
        h("div", { class: "table-wrap" },
          h("table", { class: "table table--compact" },
            h("thead", {}, h("tr", {},
              ["Date", "Day", "Window"].map((t) => h("th", { scope: "col", text: t })),
              ["Entry", "Exit", "Change"].map((t) => h("th", { scope: "col", class: "num", text: t })),
              ["Price", "BUY", "SELL"].map((t) => h("th", { scope: "col", text: t })),
              locate ? h("th", { scope: "col" }, h("span", { class: "visually-hidden", text: "Chart" })) : null)),
            h("tbody", {}, shown.map((t) => h("tr", {},
              h("td", { text: t.date }),
              h("td", { text: t.day }),
              h("td", { text: `${t.open} → ${t.close}` }),
              h("td", { class: "num", text: t.entry }),
              h("td", { class: "num", text: t.exit }),
              h("td", { class: "num", text: t.change }),
              h("td", {}, move(t.move)),
              h("td", {}, outcome(t.buy)),
              h("td", {}, outcome(t.sell)),
              locate ? h("td", { class: "cell-action" },
                h("button", {
                  type: "button", class: "icon-btn icon-btn--plain", title: "Show on the chart",
                  "aria-label": `Show the ${t.date} ${t.open} trade on the chart`, on: { click: () => locate(t) },
                }, icon("target"))) : null))))),
      pages > 1 ? h("div", { class: "pager" },
        h("button", { type: "button", class: "btn btn--quiet", disabled: state.page === 0, text: "‹ Previous", on: { click: () => { state.page -= 1; draw(); } } }),
        h("span", { text: `Page ${state.page + 1} of ${pages}` }),
        h("button", { type: "button", class: "btn btn--quiet", disabled: state.page >= pages - 1, text: "Next ›", on: { click: () => { state.page += 1; draw(); } } })) : null);
  }
  draw();

  return h("article", { class: "card reveal" },
    cardHead("Trade ledger", "Every simulated trade: entered at the close of the first candle, exited at the close of the last."),
    filters, body);
}

function skipped(file) {
  const state = { page: 0 };
  const body = h("div", {});
  function draw() {
    const pages = Math.ceil(file.missed.length / PAGE_SIZE);
    const shown = file.missed.slice(state.page * PAGE_SIZE, (state.page + 1) * PAGE_SIZE);
    replaceChildren(body,
      h("div", { class: "table-wrap" },
        h("table", { class: "table table--compact" },
          h("thead", {}, h("tr", {}, ["Date", "Day", "Window", "Missing candle"].map((t) => h("th", { scope: "col", text: t })))),
          h("tbody", {}, shown.map((m) => h("tr", {},
            h("td", { text: m.date }), h("td", { text: m.day }), h("td", { text: `${m.open} → ${m.close}` }),
            h("td", { text: m.missing.join(" and ") })))))),
      pages > 1 ? h("div", { class: "pager" },
        h("button", { type: "button", class: "btn btn--quiet", disabled: state.page === 0, text: "‹ Previous", on: { click: () => { state.page -= 1; draw(); } } }),
        h("span", { text: `Page ${state.page + 1} of ${pages}` }),
        h("button", { type: "button", class: "btn btn--quiet", disabled: state.page >= pages - 1, text: "Next ›", on: { click: () => { state.page += 1; draw(); } } })) : null);
  }
  draw();
  return h("article", { class: "card reveal" },
    cardHead("Skipped windows", `${plural(file.missed.length, "window")} could not be traded because the file has no candle at the opening or closing time. They are left out of every figure above.`),
    body);
}

function fileError(file) {
  return h("article", { class: "card file-error reveal", style: { "--i": "2" } },
    cardHead(file.name, "This file could not be read, so it was left out. The other files were still tested."),
    h("p", { class: "file-error__message", text: file.error }),
    h("p", { class: "article__note", text: "Fix the line named above, or remove the file, and run the backtest again." }));
}

function reportView(report, onDownload) {
  return h("article", { class: "card reveal", style: { "--i": "2" } },
    h("div", { class: "card__head" },
      h("div", {},
        h("h3", { class: "card__title", text: "Text report" }),
        h("p", { class: "card__sub", text: "Exactly what the command line prints for these settings and files." })),
      h("button", { type: "button", class: "btn btn--outline", on: { click: onDownload } }, icon("download"), "Download")),
    h("pre", { class: "report-text", tabindex: "0", text: report }));
}

// --- small pieces ---------------------------------------------------------------

function cardHead(title, subtitle) {
  return h("div", { class: "card__head" },
    h("div", {},
      h("h3", { class: "card__title", text: title }),
      subtitle ? h("p", { class: "card__sub", text: subtitle }) : null));
}

function noticeCard(kind, title, items) {
  return h("div", { class: `notice notice--${kind} reveal`, role: kind === "problem" ? "alert" : null },
    icon(kind === "problem" ? "alert" : "info"),
    h("p", { class: "notice__title", text: title }),
    h("ul", { class: "notice__list" }, items.map((item) => h("li", { text: item }))));
}

function move(direction) {
  const shapes = { up: "M5 1 9.5 9h-9z", down: "M5 9 .5 1h9z", flat: "M0 4h10v2H0z" };
  const words = { up: "Rose", down: "Fell", flat: "Flat" };
  return h("span", { class: `move move--${direction}` },
    s("svg", { class: "move__icon", viewBox: "0 0 10 10", "aria-hidden": "true" }, s("path", { d: shapes[direction] })),
    words[direction]);
}

function outcome(value) {
  const cls = { WIN: "outcome--win", LOSS: "outcome--loss", FLAT: "" }[value] || "";
  return h("span", { class: `outcome ${cls}`, text: value === "WIN" ? "Win" : value === "LOSS" ? "Loss" : "Flat" });
}

/** [key, rows] pairs, in `order` when given, otherwise in first-seen order. */
function groupBy(rows, keyOf, order) {
  const groups = new Map();
  for (const row of rows) {
    const key = keyOf(row);
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(row);
  }
  const entries = [...groups.entries()];
  return order ? entries.sort((a, b) => order.indexOf(a[0]) - order.indexOf(b[0])) : entries;
}

function dayName(short, file) {
  const match = file.days.find((d) => d.label.startsWith(short));
  return match ? match.label : short;
}

const capitalise = (text) => (text ? text.charAt(0).toUpperCase() + text.slice(1) : "");

/** Re-checks label fit when the layout width changes. */
export const refitOnResize = () => window.addEventListener("resize", debounce(() => fitLabels(), 120));

/** All trades of every readable file as CSV, safe to open in a spreadsheet. */
export function tradesCsv(result) {
  const cell = (value) => {
    let text = String(value ?? "");
    if (/^[=+\-@\t\r]/.test(text) && !/^[+-]?\d/.test(text)) text = `'${text}`;
    return /[",\n\r]/.test(text) ? `"${text.replaceAll('"', '""')}"` : text;
  };
  const lines = [["file", "date", "day", "window_open", "window_close", "entry", "exit", "change", "price", "buy", "sell"].join(",")];
  for (const file of result.files) {
    if (file.status !== "ok") continue;
    for (const t of file.trades) {
      lines.push([file.name, t.date, t.day, t.open, t.close, t.entry, t.exit, t.change, t.move, t.buy, t.sell].map(cell).join(","));
    }
  }
  return lines.join("\r\n") + "\r\n";
}

export { formatDate };
