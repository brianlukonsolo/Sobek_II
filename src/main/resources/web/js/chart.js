// A Japanese candlestick chart of one price file, with every trade drawn from its entry to
// its exit. The candles are drawn on a canvas so thousands of them pan and zoom smoothly;
// the toolbar, read-out and legend around it are ordinary HTML.

import { h, icon, replaceChildren, formatInt, plural, downloadBlob, formatDateRange } from "./dom.js";
import { showTipAt, hideTip } from "./tooltip.js";

const DAY = 1440;
const WEEK = 7 * DAY;
/** Candle sizes the chart can show, in minutes. Each divides a day, so candles start on the hour grid. */
const TIMEFRAMES = [1, 5, 15, 30, 60, 240, DAY, WEEK];
/** Steps between time labels, in minutes; 43200 stands for "a month". */
const TICK_STEPS = [5, 10, 15, 30, 60, 120, 180, 240, 360, 720, DAY, 2 * DAY, 3 * DAY, WEEK, 43200];
const MONTH_STEP = 43200;
const MIN_CANDLE_PX = 6; // in Auto, the finest candle size whose candles are at least this wide
const MIN_VISIBLE = 12; // candles on screen when zoomed in all the way
const AXIS_RIGHT = 78;
const AXIS_BOTTOM = 28;
const PAD_TOP = 14;
const VOLUME_SHARE = 0.16;
const WEEKDAYS = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];
const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

export const tfLabel = (tf) => ({ [DAY]: "1D", [WEEK]: "1W" }[tf] || (tf % 60 === 0 ? `${tf / 60}h` : `${tf}m`));
const tfWords = (tf) => ({ [DAY]: "daily", [WEEK]: "weekly" }[tf] || (tf % 60 === 0 ? `${tf / 60}-hour` : `${tf}-minute`));

/** Minutes since 1970-01-01 00:00 for "2017.09.25" and "09:00", in the file's own clock. */
function minuteOf(date, time) {
  const [y, m, d] = date.split(".").map(Number);
  const [hh, mm] = time.split(":").map(Number);
  return Date.UTC(y, m - 1, d) / 60000 + hh * 60 + mm;
}

function parts(t) {
  const d = new Date(t * 60000);
  return { y: d.getUTCFullYear(), mo: d.getUTCMonth(), d: d.getUTCDate(), wd: d.getUTCDay(), hh: d.getUTCHours(), mm: d.getUTCMinutes() };
}
const pad2 = (n) => String(n).padStart(2, "0");
const clockOf = (t) => { const p = parts(t); return `${pad2(p.hh)}:${pad2(p.mm)}`; };
const dateOf = (t, year = true) => { const p = parts(t); return `${WEEKDAYS[p.wd]} ${p.d} ${MONTHS[p.mo]}${year ? ` ${p.y}` : ""}`; };
const stampOf = (t, tf) => (tf >= DAY ? dateOf(t) : `${dateOf(t)} · ${clockOf(t)}`);
const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));

/** Start of the candle holding `t`: on the `tf` grid from midnight, or the Monday for weeks. */
function slot(t, tf) {
  if (tf <= DAY) return Math.floor(t / tf) * tf;
  const day = Math.floor(t / DAY);
  return (day - (((day + 3) % 7) + 7) % 7) * DAY; // 1970-01-01 was a Thursday
}

/** Combines candles into larger ones of `tf` minutes. */
function combine(candles, tf) {
  const out = [];
  let current = null;
  for (const c of candles) {
    const t = slot(c.t, tf);
    if (current && current.t === t) {
      current.h = Math.max(current.h, c.h);
      current.l = Math.min(current.l, c.l);
      current.c = c.c;
      current.v += c.v;
      current.k = current.k || c.k;
    } else {
      current = { t, o: c.o, h: c.h, l: c.l, c: c.c, v: c.v, k: c.k };
      out.push(current);
    }
  }
  return out;
}

/** Fractional position of time `t` in a series: candle index plus how far into the candle it is. */
function indexAt(series, tf, t) {
  if (t < series[0].t) return (t - series[0].t) / tf;
  let lo = 0;
  let hi = series.length - 1;
  while (lo < hi) {
    const mid = (lo + hi + 1) >> 1;
    if (series[mid].t <= t) lo = mid;
    else hi = mid - 1;
  }
  const into = (t - series[lo].t) / tf;
  return lo + (lo === series.length - 1 ? into : Math.min(into, 1));
}

/** The time at a fractional position of a series. */
function timeAt(series, tf, index) {
  if (index <= 0) return series[0].t + index * tf;
  const i = Math.min(series.length - 1, Math.floor(index));
  return series[i].t + (index - i) * tf;
}

/** A round step near `raw`: 1, 2, 2.5 or 5 times a power of ten. */
function niceStep(raw) {
  const power = Math.pow(10, Math.floor(Math.log10(raw)));
  const f = raw / power;
  return (f <= 1 ? 1 : f <= 2 ? 2 : f <= 2.5 ? 2.5 : f <= 5 ? 5 : 10) * power;
}

function cssColours() {
  const css = getComputedStyle(document.documentElement);
  const v = (name) => css.getPropertyValue(name).trim();
  return {
    up: v("--buy"), down: v("--sell"), flat: v("--ink-2"),
    ink: v("--ink"), ink2: v("--ink-2"), ink3: v("--ink-3"),
    hair: v("--hair"), hairStrong: v("--hair-strong"),
    gold: v("--gold-500"), gold700: v("--gold-700"), gold100: v("--gold-100"), gold300: v("--gold-300"),
    paper: v("--paper-card"), field: v("--paper-field"),
    green: v("--green-800"), green900: v("--green-900"),
    mono: v("--font-mono"), text: v("--font-text"), caps: v("--font-caps"),
  };
}

/**
 * The price chart card for one file of a backtest answer (which must carry `chart`).
 * @returns {{element: HTMLElement, focusTrade: (row: object) => void}}
 */
export function priceChart(file) {
  const chart = new CandleChart(file);
  return { element: chart.card, focusTrade: (row) => chart.focusTradeRow(row) };
}

class CandleChart {
  constructor(file) {
    this.file = file;
    const data = file.chart;
    this.baseTf = data.timeframe;
    this.sourceTf = data.sourceTimeframe || data.timeframe;
    this.decimals = data.decimals;
    this.base = data.candles.map(([t, o, hi, lo, c, v, k]) => ({ t, o: Number(o), h: Number(hi), l: Number(lo), c: Number(c), v, k: k === 1 }));
    this.cache = new Map([[this.baseTf, this.base]]);
    this.frames = this.base.length
      ? [this.baseTf, ...TIMEFRAMES.filter((tf) => tf > this.baseTf && (tf % this.baseTf === 0 || tf >= DAY) && this.seriesFor(tf).length >= 2)]
      : [this.baseTf];
    this.trades = file.trades
      .map((row) => ({
        row,
        t0: minuteOf(row.date, row.open),
        t1: minuteOf(row.date, row.close),
        p0: Number(row.entryPrice ?? row.entry),
        p1: Number(row.exitPrice ?? row.exit),
        move: row.move,
      }))
      .sort((a, b) => a.t0 - b.t0 || a.t1 - b.t1);
    this.trades.forEach((trade, i) => { trade.n = i + 1; });
    this.view = { tf: this.baseTf, auto: true, start: 0, count: 60, autoY: true, yMin: 0, yMax: 1, trades: true, volume: true };
    this.colours = cssColours();
    this.hover = null; // pointer position over the canvas
    this.hoverTrade = null;
    this.focused = -1; // index of the trade chosen with the keyboard or the ledger
    this.drag = null;
    this.pointers = new Map();
    this.drawn = []; // trades on screen with their coordinates, for hit-testing
    this.size = { w: 0, h: 0 };
    this.navSize = { w: 0, h: 0 };
    this.fitted = false;
    this.frame = 0;
    this.build();
  }

  seriesFor(tf) {
    if (!this.cache.has(tf)) this.cache.set(tf, combine(this.base, tf));
    return this.cache.get(tf);
  }

  series() {
    return this.seriesFor(this.view.tf);
  }

  fmt(price) {
    return Number.isFinite(price) ? price.toFixed(this.decimals) : "–";
  }

  // --- building ----------------------------------------------------------------

  build() {
    const uid = Math.random().toString(36).slice(2, 8);
    const name = this.file.name.replace(/\.csv$/i, "");
    const first = this.base[0];
    const last = this.base.at(-1);
    const period = first ? formatDateRange(dottedDate(first.t), dottedDate(last.t)) : "";

    const button = (label, iconName, onClick, extra = {}) => h("button", {
      type: "button", class: `chart-btn${extra.text ? " chart-btn--text" : ""}`, title: label, "aria-label": extra.text ? null : label,
      on: { click: onClick }, ...extra.attrs,
    }, iconName ? icon(iconName) : null, extra.text || null);

    this.tfButtons = [
      { value: "auto", el: button("Choose the candle size from the zoom", null, () => this.setTimeframe("auto"), { text: "Auto", attrs: { "aria-pressed": "true" } }) },
      ...this.frames.map((tf) => ({ value: tf, el: button(`${tfWords(tf)} candles`, null, () => this.setTimeframe(tf), { text: tfLabel(tf), attrs: { "aria-pressed": "false" } }) })),
    ];
    this.toggleTrades = button("Show the trades", null, () => this.toggle("trades"), { text: "Trades", attrs: { "aria-pressed": "true" } });
    this.toggleVolume = button("Show the volume", null, () => this.toggle("volume"), { text: "Volume", attrs: { "aria-pressed": "true" } });
    this.toggleScale = button("Fit the price scale to the candles on screen", "scale", () => { this.view.autoY = !this.view.autoY; this.updateToolbar(); this.request(); }, { attrs: { "aria-pressed": "true" } });
    this.fullButton = button("Full screen", "expand", () => this.toggleFullscreen(), { attrs: { "aria-pressed": "false" } });

    const toolbar = h("div", { class: "chart-bar", role: "toolbar", "aria-label": "Chart controls" },
      h("div", { class: "chart-bar__group", role: "group", "aria-label": "Candle size" }, this.tfButtons.map((b) => b.el)),
      h("div", { class: "chart-bar__group", role: "group", "aria-label": "Layers" }, this.toggleTrades, this.toggleVolume),
      h("div", { class: "chart-bar__group", role: "group", "aria-label": "View" },
        button("Zoom out", "minus", () => this.zoomAt(1.4, this.plotWidth() / 2)),
        button("Zoom in", "plus", () => this.zoomAt(1 / 1.4, this.plotWidth() / 2)),
        button("Fit everything", "fit", () => this.fit()),
        this.toggleScale,
        this.fullButton,
        button("Save the chart as an image", "image", () => this.saveImage())));

    this.readout = h("p", { class: "chart-readout", "aria-hidden": "true" });
    this.stepText = h("span", { class: "chart-step__text", text: plural(this.trades.length, "trade") });
    this.prevButton = button("Previous trade", "prev", () => this.stepTrade(-1));
    this.nextButton = button("Next trade", "next", () => this.stepTrade(1));
    const stepper = h("div", { class: "chart-step", role: "group", "aria-label": "Step through the trades" }, this.prevButton, this.stepText, this.nextButton);
    if (!this.trades.length) stepper.hidden = true;

    this.canvas = h("canvas", { class: "chart__canvas", role: "img", "aria-label": `Candlestick chart of ${name}${period ? `, ${period}` : ""}, with ${plural(this.trades.length, "trade")}` });
    this.overlay = h("p", { class: "chart__overlay", hidden: true, text: "Hold Ctrl and scroll, or pinch, to zoom" });
    this.empty = this.base.length ? null : h("p", { class: "chart__empty", text: "No candles fall in the tested period." });
    this.stage = h("div", {
      class: "chart__stage", tabindex: "0", role: "application", "aria-roledescription": "interactive chart",
      "aria-label": `Price chart of ${name}. Arrow keys move, plus and minus zoom, brackets step through the trades, 0 fits everything.`,
      "aria-describedby": `chart-hint-${uid}`,
    }, this.canvas, this.overlay, this.empty);
    this.navCanvas = h("canvas", { class: "chart__nav-canvas", "aria-hidden": "true" });
    this.nav = h("div", { class: "chart__nav", title: "Drag the window to move, its edges to zoom" }, this.navCanvas);
    this.live = h("p", { class: "visually-hidden", "aria-live": "polite" });

    this.card = h("article", { class: "card chart-card reveal" },
      h("div", { class: "card__head" },
        h("div", {},
          h("h3", { class: "card__title", text: "Price chart" }),
          h("p", { class: "card__sub", text: `Japanese candlesticks for ${period || "the tested period"}, with every trade drawn from its entry to its exit.` })),
        stepper),
      toolbar,
      this.readout,
      this.stage,
      this.nav,
      h("ul", { class: "legend chart-legend", "aria-label": "Chart key" },
        h("li", {}, h("span", { class: "candle-key candle-key--up" }), "Price rose in the candle"),
        h("li", {}, h("span", { class: "candle-key candle-key--down" }), "Price fell"),
        h("li", {}, h("span", { class: "trade-key" }), "Trade from entry ○ to exit ●, green when BUY won, red when SELL won"),
        h("li", {}, h("span", { class: "window-key" }), "Trade window"),
        h("li", {}, h("span", { class: "candle-key candle-key--faded" }), "Left out by the filters")),
      h("p", { class: "chart-hint", id: `chart-hint-${uid}`, text: "Drag to move · Ctrl + scroll or pinch to zoom · Drag the price scale to stretch it · Double-click to fit · With the chart selected: ← → move, + − zoom, [ ] step through trades" }),
      this.live);

    this.ctx = this.canvas.getContext("2d");
    this.navCtx = this.navCanvas.getContext("2d");
    this.bind();
    this.updateToolbar();
    this.showReadout();
  }

  bind() {
    const c = this.canvas;
    c.addEventListener("pointerdown", (e) => this.onDown(e));
    c.addEventListener("pointermove", (e) => this.onMove(e));
    c.addEventListener("pointerup", (e) => this.onUp(e));
    c.addEventListener("pointercancel", (e) => this.onUp(e));
    c.addEventListener("pointerleave", () => {
      if (this.drag) return;
      this.hover = null;
      this.hoverTrade = null;
      this.stage.classList.remove("zone-price", "zone-time");
      hideTip();
      this.showReadout();
      this.request();
    });
    c.addEventListener("wheel", (e) => this.onWheel(e), { passive: false });
    c.addEventListener("dblclick", (e) => this.onDouble(e));
    this.stage.addEventListener("keydown", (e) => this.onKey(e));
    this.nav.addEventListener("pointerdown", (e) => this.onNavDown(e));
    this.card.addEventListener("fullscreenchange", () => {
      this.fullButton.setAttribute("aria-pressed", String(document.fullscreenElement === this.card));
    });

    const observer = new ResizeObserver(() => {
      if (!this.card.isConnected) {
        observer.disconnect();
        return;
      }
      this.resize();
    });
    observer.observe(this.stage);
    observer.observe(this.nav);
  }

  resize() {
    const dpr = Math.min(3, window.devicePixelRatio || 1);
    this.dpr = dpr;
    const w = this.stage.clientWidth;
    const hgt = this.stage.clientHeight;
    if (!w || !hgt) return;
    this.size = { w, h: hgt };
    this.canvas.width = Math.round(w * dpr);
    this.canvas.height = Math.round(hgt * dpr);
    const nw = this.nav.clientWidth;
    const nh = this.nav.clientHeight;
    this.navSize = { w: nw, h: nh };
    this.navCanvas.width = Math.round(nw * dpr);
    this.navCanvas.height = Math.round(nh * dpr);
    this.navTf = this.frames.find((tf) => this.seriesFor(tf).length <= nw) ?? this.frames.at(-1);
    if (!this.fitted && this.base.length) {
      this.fitted = true;
      this.fit(false);
    } else {
      this.clampView();
    }
    this.draw();
  }

  // --- view --------------------------------------------------------------------

  plotWidth() {
    return Math.max(10, this.size.w - AXIS_RIGHT);
  }

  layout() {
    const bottom = this.size.h - AXIS_BOTTOM;
    const volume = this.view.volume ? Math.round((bottom - PAD_TOP) * VOLUME_SHARE) : 0;
    return { pw: this.plotWidth(), top: PAD_TOP, bottom, priceBottom: volume ? bottom - volume - 10 : bottom, volTop: bottom - volume, volume };
  }

  /** Shows every candle: in Auto, at the finest size where they all fit. */
  fit(redraw = true) {
    if (!this.base.length) return;
    if (this.view.auto) {
      const pw = this.plotWidth();
      const tf = this.frames.find((f) => (this.seriesFor(f).length + 2) * MIN_CANDLE_PX <= pw) ?? this.frames.at(-1);
      this.view.tf = tf;
    }
    const len = this.series().length;
    this.view.count = Math.max(MIN_VISIBLE, len + 2);
    this.view.start = -1 - Math.max(0, (this.view.count - len - 2) / 2);
    this.view.autoY = true;
    this.updateToolbar();
    if (redraw) this.request();
  }

  clampView() {
    const len = this.series().length;
    if (!len) return;
    const v = this.view;
    v.count = clamp(v.count, MIN_VISIBLE, Math.max(MIN_VISIBLE, len + 4));
    v.start = clamp(v.start, -v.count * 0.6, len - v.count * 0.4);
  }

  zoomAt(factor, anchorX) {
    if (!this.base.length) return;
    const v = this.view;
    const pw = this.plotWidth();
    const anchor = v.start + anchorX / (pw / v.count);
    v.count = clamp(v.count * factor, MIN_VISIBLE, Math.max(MIN_VISIBLE, this.series().length + 4));
    v.start = anchor - anchorX / (pw / v.count);
    if (v.auto) this.pickTimeframe();
    this.clampView();
    this.request();
  }

  panBy(candles) {
    this.view.start += candles;
    this.clampView();
    this.request();
  }

  /** The visible time span. */
  span() {
    const s = this.series();
    return { from: timeAt(s, this.view.tf, this.view.start), to: timeAt(s, this.view.tf, this.view.start + this.view.count) };
  }

  /** Shows the times `from` to `to`, in the current candle size. */
  showSpan(from, to) {
    const s = this.series();
    const start = indexAt(s, this.view.tf, from);
    this.view.start = start;
    this.view.count = Math.max(MIN_VISIBLE, indexAt(s, this.view.tf, to) - start);
  }

  /** In Auto: the finest candle size whose candles are at least MIN_CANDLE_PX wide at this zoom. */
  pickTimeframe() {
    const { from, to } = this.span();
    const pw = this.plotWidth();
    let best = this.frames.at(-1);
    for (const tf of this.frames) {
      const s = this.seriesFor(tf);
      const count = indexAt(s, tf, to) - indexAt(s, tf, from);
      if (pw / Math.max(1, count) >= MIN_CANDLE_PX) {
        best = tf;
        break;
      }
    }
    if (best !== this.view.tf) {
      this.view.tf = best;
      this.showSpan(from, to);
      this.updateToolbar();
    }
  }

  setTimeframe(value) {
    if (!this.base.length) return;
    const { from, to } = this.span();
    if (value === "auto") {
      this.view.auto = true;
      this.pickTimeframe();
    } else {
      this.view.auto = false;
      this.view.tf = Number(value);
      this.showSpan(from, to);
    }
    this.clampView();
    this.updateToolbar();
    this.request();
  }

  toggle(layer) {
    this.view[layer] = !this.view[layer];
    if (layer === "trades" && !this.view.trades) {
      this.hoverTrade = null;
      hideTip();
    }
    this.updateToolbar();
    this.request();
  }

  updateToolbar() {
    for (const b of this.tfButtons) {
      const pressed = b.value === "auto" ? this.view.auto : !this.view.auto && b.value === this.view.tf;
      b.el.setAttribute("aria-pressed", String(pressed));
      if (b.value === "auto") b.el.textContent = this.view.auto ? `Auto · ${tfLabel(this.view.tf)}` : "Auto";
    }
    this.toggleTrades.setAttribute("aria-pressed", String(this.view.trades));
    this.toggleVolume.setAttribute("aria-pressed", String(this.view.volume));
    this.toggleScale.setAttribute("aria-pressed", String(this.view.autoY));
    this.toggleTrades.hidden = !this.trades.length;
  }

  // --- trades --------------------------------------------------------------------

  /** Where a trade's entry or exit sits: the middle of the candle whose close it is, in any candle size. */
  tradeX(t, series, cw) {
    return (indexAt(series, this.view.tf, t + this.sourceTf / 2) - this.view.start) * cw;
  }

  stepTrade(direction) {
    if (!this.trades.length) return;
    let next;
    if (this.focused < 0) {
      const { from, to } = this.span();
      const onScreen = this.trades.findIndex((t) => t.t0 >= from && t.t0 <= to);
      next = onScreen >= 0 ? onScreen : direction > 0 ? 0 : this.trades.length - 1;
      if (direction < 0 && onScreen >= 0) {
        const lastOnScreen = this.trades.findLastIndex((t) => t.t0 >= from && t.t0 <= to);
        next = lastOnScreen;
      }
    } else {
      next = clamp(this.focused + direction, 0, this.trades.length - 1);
    }
    this.focusTrade(next);
  }

  focusTradeRow(row) {
    const index = this.trades.findIndex((t) => t.row === row);
    if (index < 0) return;
    if (!this.view.trades) this.toggle("trades");
    this.focusTrade(index);
    this.stage.focus({ preventScroll: true });
  }

  /** Brings a trade into view, highlights it and describes it. */
  focusTrade(index) {
    this.focused = index;
    const trade = this.trades[index];
    const s = this.series();
    const pw = this.plotWidth();
    const a = indexAt(s, this.view.tf, trade.t0 + this.sourceTf / 2);
    const b = indexAt(s, this.view.tf, trade.t1 + this.sourceTf / 2);
    const cw = pw / this.view.count;
    const v = this.view;
    const offScreen = a < v.start + v.count * 0.05 || b > v.start + v.count * 0.95;
    if ((b - a) * cw < 24) {
      // Too narrow to see: zoom so the trade takes about a sixth of the width.
      if (v.auto) {
        const base = this.seriesFor(this.frames[0]);
        const tf = this.frames[0];
        const ba = indexAt(base, tf, trade.t0 + this.sourceTf / 2);
        const bb = indexAt(base, tf, trade.t1 + this.sourceTf / 2);
        const count = Math.max(MIN_VISIBLE * 2, (bb - ba) * 6);
        v.tf = tf;
        v.count = count;
        v.start = (ba + bb) / 2 - count / 2;
        this.pickTimeframe();
      } else {
        v.count = Math.max(MIN_VISIBLE, (b - a) * 6);
        v.start = (a + b) / 2 - v.count / 2;
      }
    } else if (offScreen) {
      v.start = (a + b) / 2 - v.count / 2;
    }
    this.clampView();
    this.updateToolbar();
    this.draw();

    const won = trade.move === "up" ? "BUY won" : trade.move === "down" ? "SELL won" : "flat";
    this.stepText.textContent = `Trade ${formatInt(trade.n)} of ${formatInt(this.trades.length)}`;
    this.live.textContent = `Trade ${trade.n} of ${this.trades.length}: ${dateOf(trade.t0)}, ${trade.row.open} to ${trade.row.close}, entry ${trade.row.entry}, exit ${trade.row.exit}, ${won}.`;
    const spot = this.drawn.find((d) => d.trade === trade);
    if (spot) {
      const rect = this.canvas.getBoundingClientRect();
      this.showTradeTip(trade, rect.left + spot.xb, rect.top + spot.yb);
    }
  }

  showTradeTip(trade, x, y) {
    const c = this.colours;
    const won = trade.move === "up" ? "BUY won" : trade.move === "down" ? "SELL won" : "Flat";
    showTipAt(`Trade ${formatInt(trade.n)} · ${dateOf(trade.t0)}`, [
      { colour: c.ink3, value: trade.row.entry, name: `entry, ${trade.row.open} close` },
      { colour: c.ink3, value: trade.row.exit, name: `exit, ${trade.row.close} close` },
      { colour: trade.move === "up" ? c.up : trade.move === "down" ? c.down : c.flat, value: trade.row.change, name: won },
    ], x, y);
  }

  // --- pointer, wheel and keys -------------------------------------------------

  local(e) {
    const rect = this.canvas.getBoundingClientRect();
    return { x: e.clientX - rect.left, y: e.clientY - rect.top };
  }

  zoneAt(p) {
    const L = this.layout();
    if (p.x > L.pw) return "price";
    if (p.y > L.bottom) return "time";
    return "plot";
  }

  onDown(e) {
    if (e.pointerType === "mouse" && e.button !== 0) return;
    if (!this.base.length) return;
    capture(this.canvas, e.pointerId);
    const p = this.local(e);
    this.pointers.set(e.pointerId, p);
    hideTip();
    if (this.pointers.size === 2) {
      const [a, b] = [...this.pointers.values()];
      this.pinch = { dist: Math.hypot(a.x - b.x, a.y - b.y) || 1, count: this.view.count, start: this.view.start, mid: (a.x + b.x) / 2 };
      this.drag = null;
      return;
    }
    this.drag = { zone: this.zoneAt(p), x: p.x, y: p.y, start: this.view.start, count: this.view.count, yMin: this.view.yMin, yMax: this.view.yMax, moved: false };
    this.stage.classList.add("is-dragging");
  }

  onMove(e) {
    const p = this.local(e);
    if (this.pointers.has(e.pointerId)) this.pointers.set(e.pointerId, p);
    const L = this.layout();
    const v = this.view;

    if (this.pinch && this.pointers.size === 2) {
      const [a, b] = [...this.pointers.values()];
      const dist = Math.hypot(a.x - b.x, a.y - b.y) || 1;
      const count = clamp(this.pinch.count * (this.pinch.dist / dist), MIN_VISIBLE, Math.max(MIN_VISIBLE, this.series().length + 4));
      const anchor = this.pinch.start + this.pinch.mid / (L.pw / this.pinch.count);
      v.count = count;
      v.start = anchor - this.pinch.mid / (L.pw / count);
      this.clampView();
      this.request();
      return;
    }

    const d = this.drag;
    if (d) {
      const dx = p.x - d.x;
      const dy = p.y - d.y;
      if (Math.abs(dx) + Math.abs(dy) > 3) d.moved = true;
      if (d.zone === "plot") {
        v.start = d.start - dx / (L.pw / d.count);
        if (!v.autoY) {
          const perPx = (d.yMax - d.yMin) / Math.max(1, L.priceBottom - L.top);
          v.yMin = d.yMin + dy * perPx;
          v.yMax = d.yMax + dy * perPx;
        }
      } else if (d.zone === "price") {
        v.autoY = false;
        const centre = (d.yMin + d.yMax) / 2;
        const half = ((d.yMax - d.yMin) / 2) * Math.exp(dy * 0.006);
        v.yMin = centre - half;
        v.yMax = centre + half;
        this.updateToolbar();
      } else {
        const count = clamp(d.count * Math.exp(-dx * 0.005), MIN_VISIBLE, Math.max(MIN_VISIBLE, this.series().length + 4));
        v.start = d.start + d.count - count; // keep the right edge where it was
        v.count = count;
      }
      this.clampView();
      this.request();
      return;
    }

    // Hover: crosshair, read-out and the trade under the pointer.
    this.hover = p;
    const zone = this.zoneAt(p);
    this.stage.classList.toggle("zone-price", zone === "price");
    this.stage.classList.toggle("zone-time", zone === "time");
    let found = null;
    if (zone === "plot" && v.trades) {
      let best = 9;
      for (const spot of this.drawn) {
        const dist = distanceToSegment(p, spot);
        if (dist < best) {
          best = dist;
          found = spot;
        }
      }
    }
    this.hoverTrade = found ? found.trade : null;
    if (found) this.showTradeTip(found.trade, e.clientX, e.clientY);
    else hideTip();
    this.request();
  }

  onUp(e) {
    this.pointers.delete(e.pointerId);
    if (this.canvas.hasPointerCapture?.(e.pointerId)) this.canvas.releasePointerCapture(e.pointerId);
    if (this.pointers.size < 2) this.pinch = null;
    if (this.drag || this.pointers.size === 0) {
      this.drag = null;
      this.stage.classList.remove("is-dragging");
      if (this.view.auto) this.pickTimeframe();
      this.clampView();
      this.request();
    }
  }

  onWheel(e) {
    if (!this.base.length) return;
    const p = this.local(e);
    const step = e.deltaMode === 1 ? 32 : e.deltaMode === 2 ? 400 : 1;
    if (e.ctrlKey || e.metaKey) {
      e.preventDefault();
      this.zoomAt(Math.exp(e.deltaY * step * 0.0022), clamp(p.x, 0, this.plotWidth()));
      return;
    }
    const sideways = Math.abs(e.deltaX) > Math.abs(e.deltaY);
    if (sideways || e.shiftKey) {
      e.preventDefault();
      const delta = (sideways ? e.deltaX : e.deltaY) * step;
      this.panBy(delta / (this.plotWidth() / this.view.count));
      return;
    }
    this.flashOverlay();
  }

  flashOverlay() {
    this.overlay.hidden = false;
    clearTimeout(this.overlayTimer);
    this.overlayTimer = setTimeout(() => { this.overlay.hidden = true; }, 1300);
  }

  onDouble(e) {
    const zone = this.zoneAt(this.local(e));
    if (zone === "price") {
      this.view.autoY = true;
      this.updateToolbar();
      this.request();
    } else {
      this.fit();
    }
  }

  onKey(e) {
    if (e.altKey || e.ctrlKey || e.metaKey) return;
    const v = this.view;
    const pw = this.plotWidth();
    switch (e.key) {
      case "ArrowLeft": this.panBy(-v.count * (e.shiftKey ? 0.5 : 0.12)); break;
      case "ArrowRight": this.panBy(v.count * (e.shiftKey ? 0.5 : 0.12)); break;
      case "+": case "=": this.zoomAt(1 / 1.3, pw / 2); break;
      case "-": case "_": this.zoomAt(1.3, pw / 2); break;
      case "Home": v.start = -1; this.clampView(); this.request(); break;
      case "End": v.start = this.series().length - v.count + 1; this.clampView(); this.request(); break;
      case "0": this.fit(); break;
      case "[": this.stepTrade(-1); break;
      case "]": this.stepTrade(1); break;
      case "Escape":
        if (this.focused < 0) return;
        this.focused = -1;
        this.stepText.textContent = plural(this.trades.length, "trade");
        hideTip();
        this.request();
        break;
      default: return;
    }
    e.preventDefault();
  }

  // --- navigator -----------------------------------------------------------------

  onNavDown(e) {
    if (!this.base.length || (e.pointerType === "mouse" && e.button !== 0)) return;
    const rect = this.navCanvas.getBoundingClientRect();
    const x = e.clientX - rect.left;
    const { left, right } = this.navWindow();
    let mode = "move";
    if (Math.abs(x - left) <= 7) mode = "left";
    else if (Math.abs(x - right) <= 7) mode = "right";
    else if (x < left || x > right) {
      // Jump: centre the window on the pointer, then carry on moving it.
      const width = right - left;
      this.setNavWindow(x - width / 2, x + width / 2);
    }
    const start = this.navWindow();
    const sx = x;
    capture(this.nav, e.pointerId);
    this.nav.classList.add("is-dragging");
    const move = (ev) => {
      const dx = ev.clientX - rect.left - sx;
      if (mode === "move") this.setNavWindow(start.left + dx, start.right + dx);
      else if (mode === "left") this.setNavWindow(Math.min(start.left + dx, start.right - 8), start.right);
      else this.setNavWindow(start.left, Math.max(start.right + dx, start.left + 8));
    };
    const up = () => {
      this.nav.removeEventListener("pointermove", move);
      this.nav.removeEventListener("pointerup", up);
      this.nav.removeEventListener("pointercancel", up);
      this.nav.classList.remove("is-dragging");
      if (this.view.auto) this.pickTimeframe();
      this.request();
    };
    this.nav.addEventListener("pointermove", move);
    this.nav.addEventListener("pointerup", up);
    this.nav.addEventListener("pointercancel", up);
    e.preventDefault();
  }

  navSeries() {
    return this.seriesFor(this.navTf ?? this.frames.at(-1));
  }

  navWindow() {
    const s = this.navSeries();
    const tf = this.navTf;
    const w = this.navSize.w;
    const { from, to } = this.span();
    const x = (t) => (indexAt(s, tf, t) / s.length) * w;
    return { left: x(from), right: x(to) };
  }

  setNavWindow(left, right) {
    const s = this.navSeries();
    const tf = this.navTf;
    const w = this.navSize.w;
    const width = right - left;
    const l = clamp(left, -width * 0.5, w - width * 0.5);
    const time = (x) => timeAt(s, tf, (x / w) * s.length);
    this.showSpan(time(l), time(l + width));
    if (this.view.auto) this.pickTimeframe();
    this.clampView();
    this.request();
  }

  // --- drawing ---------------------------------------------------------------------

  request() {
    if (this.frame) return;
    this.frame = requestAnimationFrame(() => this.draw());
  }

  candleAt(x) {
    const s = this.series();
    if (!s.length) return null;
    const i = Math.floor(this.view.start + x / (this.plotWidth() / this.view.count));
    return clamp(i, 0, s.length - 1);
  }

  showReadout(index) {
    const s = this.series();
    if (!s.length) {
      this.readout.textContent = "";
      return;
    }
    const i = index ?? clamp(Math.ceil(this.view.start + this.view.count) - 2, 0, s.length - 1);
    const c = s[i];
    const change = c.c - c.o;
    const dir = change > 0 ? "up" : change < 0 ? "down" : "flat";
    const pct = c.o ? (change / c.o) * 100 : 0;
    const field = (label, value) => h("span", { class: "chart-readout__field" }, h("b", { text: label }), this.fmt(value));
    replaceChildren(this.readout,
      h("span", { class: "chart-readout__time", text: stampOf(c.t, this.view.tf) }),
      field("O", c.o), field("H", c.h), field("L", c.l), field("C", c.c),
      h("span", { class: `chart-readout__change is-${dir}`, text: `${change > 0 ? "+" : ""}${this.fmt(change)} (${change > 0 ? "+" : ""}${pct.toFixed(2)}%)` }),
      h("span", { class: "chart-readout__field" }, h("b", { text: "Vol" }), formatInt(c.v)),
      c.k ? null : h("span", { class: "chart-readout__tag", text: "Left out by the filters" }));
  }

  draw() {
    this.frame = 0;
    const { w, h: height } = this.size;
    const series = this.series();
    if (!w || !height) return;
    const ctx = this.ctx;
    const c = this.colours;
    const dpr = this.dpr;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, w, height);
    this.drawn = [];
    if (!series.length) return;

    const v = this.view;
    const L = this.layout();
    const cw = L.pw / v.count;
    const X = (i) => (i - v.start + 0.5) * cw;
    const i0 = Math.max(0, Math.floor(v.start) - 1);
    const i1 = Math.min(series.length - 1, Math.ceil(v.start + v.count) + 1);
    const { from, to } = this.span();

    // Trades on screen (they are sorted by entry time and never span more than a day).
    const trades = [];
    if (v.trades && this.trades.length) {
      let k = lowerBound(this.trades, from - DAY);
      for (; k < this.trades.length && this.trades[k].t0 <= to; k++) {
        if (this.trades[k].t1 >= from) trades.push(this.trades[k]);
      }
    }

    // Price range.
    if (v.autoY) {
      let lo = Infinity;
      let hi = -Infinity;
      for (let i = Math.max(0, Math.floor(v.start)); i <= Math.min(series.length - 1, Math.ceil(v.start + v.count) - 1); i++) {
        lo = Math.min(lo, series[i].l);
        hi = Math.max(hi, series[i].h);
      }
      for (const t of trades) {
        lo = Math.min(lo, t.p0, t.p1);
        hi = Math.max(hi, t.p0, t.p1);
      }
      if (!Number.isFinite(lo)) {
        lo = series[i0].l;
        hi = series[i0].h;
      }
      const margin = (hi - lo || Math.abs(hi) * 0.01 || 1) * 0.08;
      v.yMin = lo - margin;
      v.yMax = hi + margin;
    }
    const priceH = L.priceBottom - L.top;
    const Y = (p) => L.priceBottom - ((p - v.yMin) / (v.yMax - v.yMin)) * priceH;

    // Plot background and watermark.
    ctx.fillStyle = c.field;
    ctx.fillRect(0, 0, L.pw, L.bottom);
    ctx.save();
    ctx.globalAlpha = 0.07;
    ctx.fillStyle = c.green;
    ctx.textAlign = "center";
    ctx.textBaseline = "middle";
    const markSize = clamp(L.pw / 13, 20, 52);
    ctx.font = `400 ${markSize}px ${c.caps}`;
    ctx.fillText(this.file.name.replace(/\.csv$/i, "").toUpperCase(), L.pw / 2, L.top + priceH / 2 - markSize * 0.25);
    ctx.globalAlpha = 0.16;
    ctx.font = `400 11px ${c.caps}`;
    ctx.fillText(`${tfWords(v.tf).toUpperCase()} CANDLES`, L.pw / 2, L.top + priceH / 2 + markSize * 0.55);
    ctx.restore();

    // Price grid and labels.
    const step = niceStep((v.yMax - v.yMin) / Math.max(2, priceH / 46));
    const priceTicks = [];
    for (let p = Math.ceil(v.yMin / step) * step, n = 0; p <= v.yMax && n < 60; n++, p = Math.ceil(v.yMin / step) * step + n * step) {
      priceTicks.push(p);
    }
    ctx.strokeStyle = c.hair;
    ctx.lineWidth = 1;
    ctx.beginPath();
    for (const p of priceTicks) {
      const y = Math.round(Y(p)) + 0.5;
      ctx.moveTo(0, y);
      ctx.lineTo(L.pw, y);
    }
    ctx.stroke();

    // Time grid: ticks where the step changes, stronger lines where a day starts.
    const tickStep = TICK_STEPS.find((st) => (st >= MONTH_STEP ? 30 * DAY : st) / v.tf * cw >= 80) ?? MONTH_STEP;
    const keyOf = (t) => {
      if (tickStep < WEEK) return Math.floor(t / tickStep);
      if (tickStep === WEEK) return slot(t, WEEK);
      const q = parts(t);
      return q.y * 12 + q.mo;
    };
    const timeTicks = [];
    const daySeparators = [];
    let lastX = -Infinity;
    for (let i = Math.max(0, i0); i <= i1; i++) {
      const t = series[i].t;
      const prev = i > 0 ? series[i - 1].t : null;
      const x = X(i) - cw / 2;
      const newDay = prev === null || Math.floor(prev / DAY) !== Math.floor(t / DAY);
      if (newDay && tickStep < DAY && i > 0) daySeparators.push(x);
      if (prev !== null && keyOf(prev) === keyOf(t)) continue;
      if (x - lastX < 64) continue;
      lastX = x;
      let label;
      if (tickStep >= MONTH_STEP) label = `${MONTHS[parts(t).mo]} ${parts(t).y}`;
      else if (tickStep >= DAY) label = `${parts(t).d} ${MONTHS[parts(t).mo]}`;
      else label = newDay ? dateOf(t, false) : clockOf(t);
      timeTicks.push({ x, label, strong: newDay && tickStep < DAY });
    }
    ctx.beginPath();
    for (const tk of timeTicks) {
      const x = Math.round(tk.x) + 0.5;
      ctx.moveTo(x, L.top);
      ctx.lineTo(x, L.bottom);
    }
    ctx.stroke();
    ctx.strokeStyle = c.hairStrong;
    ctx.setLineDash([2, 3]);
    ctx.beginPath();
    for (const dx of daySeparators) {
      const x = Math.round(dx) + 0.5;
      ctx.moveTo(x, 0);
      ctx.lineTo(x, L.bottom);
    }
    ctx.stroke();
    ctx.setLineDash([]);

    ctx.save();
    ctx.beginPath();
    ctx.rect(0, 0, L.pw, L.bottom);
    ctx.clip();

    // Trade windows behind the candles.
    for (const t of trades) {
      const xa = this.tradeX(t.t0, series, cw);
      const xb = this.tradeX(t.t1, series, cw);
      const ya = Y(t.p0);
      const yb = Y(t.p1);
      this.drawn.push({ trade: t, xa, xb, ya, yb });
      if (xb - xa < 3) continue;
      const highlighted = t === this.hoverTrade || t === this.trades[this.focused];
      ctx.fillStyle = c.gold;
      ctx.globalAlpha = highlighted ? 0.2 : t.n % 2 ? 0.07 : 0.12;
      ctx.fillRect(xa, L.top, xb - xa, L.priceBottom - L.top);
      if (highlighted) {
        ctx.globalAlpha = 1;
        ctx.strokeStyle = c.gold700;
        ctx.beginPath();
        ctx.moveTo(Math.round(xa) + 0.5, L.top);
        ctx.lineTo(Math.round(xa) + 0.5, L.priceBottom);
        ctx.moveTo(Math.round(xb) + 0.5, L.top);
        ctx.lineTo(Math.round(xb) + 0.5, L.priceBottom);
        ctx.stroke();
      }
    }
    ctx.globalAlpha = 1;

    // Volume.
    if (v.volume) {
      let maxVol = 0;
      for (let i = i0; i <= i1; i++) maxVol = Math.max(maxVol, series[i].v);
      if (maxVol > 0) {
        const barW = Math.max(1, Math.min(cw * 0.7, cw - 1.5));
        for (const [dir, colour] of [["up", c.up], ["down", c.down], ["flat", c.flat]]) {
          for (const kept of [true, false]) {
            const path = new Path2D();
            for (let i = i0; i <= i1; i++) {
              const cd = series[i];
              const d = cd.c > cd.o ? "up" : cd.c < cd.o ? "down" : "flat";
              if (d !== dir || cd.k !== kept) continue;
              const hgt = Math.max(1, (cd.v / maxVol) * (L.volume - 4));
              path.rect(X(i) - barW / 2, L.bottom - hgt, barW, hgt);
            }
            ctx.globalAlpha = kept ? 0.32 : 0.1;
            ctx.fillStyle = colour;
            ctx.fill(path);
          }
        }
        ctx.globalAlpha = 1;
      }
      ctx.strokeStyle = c.hair;
      ctx.beginPath();
      ctx.moveTo(0, Math.round(L.volTop) - 4.5);
      ctx.lineTo(L.pw, Math.round(L.volTop) - 4.5);
      ctx.stroke();
      ctx.fillStyle = c.ink3;
      ctx.font = `400 9px ${c.caps}`;
      ctx.textAlign = "left";
      ctx.textBaseline = "top";
      ctx.fillText("VOLUME", 8, L.volTop);
    }

    // Candles, batched by colour.
    const bodyW = Math.max(1, Math.min(cw * 0.72, cw - 2));
    for (const [dir, colour] of [["up", c.up], ["down", c.down], ["flat", c.flat]]) {
      for (const kept of [true, false]) {
        const wicks = new Path2D();
        const bodies = new Path2D();
        for (let i = i0; i <= i1; i++) {
          const cd = series[i];
          const d = cd.c > cd.o ? "up" : cd.c < cd.o ? "down" : "flat";
          if (d !== dir || cd.k !== kept) continue;
          const x = X(i);
          const xr = Math.round(x) + 0.5;
          wicks.moveTo(xr, Math.round(Y(cd.h)));
          wicks.lineTo(xr, Math.round(Y(cd.l)) + 1);
          if (bodyW >= 2.5) {
            const top = Y(Math.max(cd.o, cd.c));
            const bottom = Y(Math.min(cd.o, cd.c));
            bodies.rect(Math.round(x - bodyW / 2), Math.round(top), Math.max(1, Math.round(bodyW)), Math.max(1, Math.round(bottom - top)));
          }
        }
        ctx.globalAlpha = kept ? 1 : 0.28;
        ctx.strokeStyle = colour;
        ctx.fillStyle = colour;
        ctx.lineWidth = 1;
        ctx.stroke(wicks);
        ctx.fill(bodies);
      }
    }
    ctx.globalAlpha = 1;

    // Trades: entry to exit, on top of the candles.
    const outcomeColour = (t) => (t.move === "up" ? c.up : t.move === "down" ? c.down : c.ink3);
    const highlightedSpots = [];
    for (const spot of this.drawn) {
      const t = spot.trade;
      if (t === this.hoverTrade || t === this.trades[this.focused]) {
        highlightedSpots.push(spot);
        continue;
      }
      drawTrade(ctx, spot, outcomeColour(t), c, false);
    }
    for (const spot of highlightedSpots) drawTrade(ctx, spot, outcomeColour(spot.trade), c, true);
    ctx.restore();

    // Axes.
    ctx.fillStyle = c.paper;
    ctx.fillRect(L.pw, 0, w - L.pw, height);
    ctx.fillRect(0, L.bottom, L.pw, height - L.bottom);
    ctx.strokeStyle = c.hairStrong;
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.moveTo(Math.round(L.pw) + 0.5, 0);
    ctx.lineTo(Math.round(L.pw) + 0.5, L.bottom);
    ctx.moveTo(0, Math.round(L.bottom) + 0.5);
    ctx.lineTo(L.pw, Math.round(L.bottom) + 0.5);
    ctx.stroke();

    ctx.font = `400 11px ${c.mono}`;
    ctx.fillStyle = c.ink3;
    ctx.textAlign = "left";
    ctx.textBaseline = "middle";
    for (const p of priceTicks) {
      const y = Y(p);
      if (y < L.top - 2 || y > L.priceBottom + 2) continue;
      ctx.fillText(this.fmt(p), L.pw + 8, y);
    }
    ctx.textAlign = "center";
    ctx.textBaseline = "alphabetic";
    let labelRight = -Infinity;
    for (const tk of timeTicks) {
      ctx.font = tk.strong ? `700 11px ${c.text}` : `400 11px ${c.text}`;
      ctx.fillStyle = tk.strong ? c.ink2 : c.ink3;
      const width = ctx.measureText(tk.label).width;
      const x = clamp(tk.x, width / 2 + 2, L.pw - width / 2 - 2);
      if (x - width / 2 < labelRight + 10) continue;
      labelRight = x + width / 2;
      ctx.fillText(tk.label, x, L.bottom + 18);
    }

    // Crosshair.
    if (this.hover && !this.drag && this.zoneAt(this.hover) === "plot") {
      const i = this.candleAt(this.hover.x);
      const x = Math.round(X(i)) + 0.5;
      const y = Math.round(this.hover.y) + 0.5;
      ctx.strokeStyle = c.ink2;
      ctx.globalAlpha = 0.55;
      ctx.setLineDash([3, 3]);
      ctx.beginPath();
      ctx.moveTo(x, 0);
      ctx.lineTo(x, L.bottom);
      if (y <= L.priceBottom) {
        ctx.moveTo(0, y);
        ctx.lineTo(L.pw, y);
      }
      ctx.stroke();
      ctx.setLineDash([]);
      ctx.globalAlpha = 1;
      if (y <= L.priceBottom) {
        const price = v.yMin + ((L.priceBottom - this.hover.y) / priceH) * (v.yMax - v.yMin);
        axisLabel(ctx, c, this.fmt(price), L.pw + 3, y - 10, w - L.pw - 6, 20, "left");
      }
      ctx.font = `400 11px ${c.text}`;
      const text = stampOf(series[i].t, v.tf);
      const tw = ctx.measureText(text).width + 16;
      axisLabel(ctx, c, text, clamp(x - tw / 2, 0, L.pw - tw), L.bottom + 4, tw, 20, "center");
    }

    // The read-out follows the pointer, or shows the last candle on screen.
    this.showReadout(this.hover ? this.candleAt(this.hover.x) : undefined);
    this.drawNav();
  }

  drawNav() {
    const { w, h: height } = this.navSize;
    if (!w || !height) return;
    const ctx = this.navCtx;
    const c = this.colours;
    ctx.setTransform(this.dpr, 0, 0, this.dpr, 0, 0);
    ctx.clearRect(0, 0, w, height);
    const s = this.navSeries();
    if (!s.length) return;
    let lo = Infinity;
    let hi = -Infinity;
    for (const cd of s) {
      lo = Math.min(lo, cd.c);
      hi = Math.max(hi, cd.c);
    }
    const range = hi - lo || 1;
    const x = (i) => ((i + 0.5) / s.length) * w;
    const y = (p) => height - 5 - ((p - lo) / range) * (height - 12);
    const line = new Path2D();
    s.forEach((cd, i) => (i ? line.lineTo(x(i), y(cd.c)) : line.moveTo(x(i), y(cd.c))));
    const area = new Path2D(line);
    area.lineTo(x(s.length - 1), height);
    area.lineTo(x(0), height);
    area.closePath();
    ctx.fillStyle = c.green;
    ctx.globalAlpha = 0.1;
    ctx.fill(area);
    ctx.globalAlpha = 0.6;
    ctx.strokeStyle = c.green;
    ctx.lineWidth = 1;
    ctx.stroke(line);
    ctx.globalAlpha = 1;

    const { left, right } = this.navWindow();
    const l = clamp(left, 0, w);
    const r = clamp(right, 0, w);
    ctx.fillStyle = c.paper;
    ctx.globalAlpha = 0.72;
    ctx.fillRect(0, 0, l, height);
    ctx.fillRect(r, 0, w - r, height);
    ctx.globalAlpha = 1;
    ctx.fillStyle = c.gold;
    ctx.globalAlpha = 0.12;
    ctx.fillRect(l, 0, r - l, height);
    ctx.globalAlpha = 1;
    ctx.strokeStyle = c.gold700;
    ctx.strokeRect(Math.round(l) + 0.5, 0.5, Math.max(1, Math.round(r - l) - 1), height - 1);
    for (const gx of [l, r]) {
      ctx.fillStyle = c.paper;
      ctx.strokeStyle = c.gold700;
      ctx.beginPath();
      ctx.roundRect(Math.round(gx) - 3.5, height / 2 - 9.5, 7, 19, 2);
      ctx.fill();
      ctx.stroke();
    }
  }

  // --- extras ------------------------------------------------------------------------

  toggleFullscreen() {
    if (document.fullscreenElement === this.card) document.exitFullscreen?.();
    else this.card.requestFullscreen?.().catch(() => {});
  }

  /** Saves what is on screen, with a title band, as a PNG. */
  saveImage() {
    const hover = this.hover;
    this.hover = null;
    hideTip();
    this.draw();
    const c = this.colours;
    const dpr = this.dpr;
    const band = 52;
    const out = document.createElement("canvas");
    out.width = this.canvas.width;
    out.height = this.canvas.height + Math.round(band * dpr);
    const ctx = out.getContext("2d");
    ctx.fillStyle = c.paper;
    ctx.fillRect(0, 0, out.width, out.height);
    ctx.drawImage(this.canvas, 0, Math.round(band * dpr));
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.fillStyle = c.green;
    ctx.font = `400 20px ${c.caps}`;
    ctx.textBaseline = "alphabetic";
    ctx.fillText(this.file.name.replace(/\.csv$/i, "").toUpperCase(), 10, 26);
    ctx.font = `italic 400 13px ${c.text}`;
    ctx.fillStyle = c.ink3;
    const { from, to } = this.span();
    ctx.fillText(`${tfWords(this.view.tf)} candles · ${stampOf(Math.max(from, this.series()[0].t), this.view.tf)} to ${stampOf(Math.min(to, this.series().at(-1).t), this.view.tf)} · ${plural(this.trades.length, "trade")} · Sobek II`, 10, 44);
    ctx.strokeStyle = c.gold;
    ctx.beginPath();
    ctx.moveTo(0, band - 0.5);
    ctx.lineTo(out.width / dpr, band - 0.5);
    ctx.stroke();
    this.hover = hover;
    this.draw();
    const name = `${this.file.name.replace(/\.csv$/i, "")}-chart.png`;
    out.toBlob((blob) => { if (blob) downloadBlob(name, blob); }, "image/png");
  }
}

function drawTrade(ctx, spot, colour, c, highlighted) {
  const { xa, xb, ya, yb } = spot;
  const wide = xb - xa >= 10;
  if (xb - xa >= 4) {
    ctx.lineCap = "round";
    ctx.strokeStyle = c.field;
    ctx.lineWidth = highlighted ? 6 : 4.5;
    ctx.beginPath();
    ctx.moveTo(xa, ya);
    ctx.lineTo(xb, yb);
    ctx.stroke();
    ctx.strokeStyle = colour;
    ctx.lineWidth = highlighted ? 3 : 2;
    ctx.stroke();
  }
  if (wide || highlighted) {
    ctx.lineWidth = 1.5;
    ctx.beginPath();
    ctx.arc(xa, ya, highlighted ? 4.5 : 3.5, 0, Math.PI * 2);
    ctx.fillStyle = c.field;
    ctx.fill();
    ctx.strokeStyle = c.ink;
    ctx.stroke();
  }
  ctx.beginPath();
  ctx.arc(xb, yb, highlighted ? 5.5 : wide ? 4 : 2.5, 0, Math.PI * 2);
  ctx.fillStyle = colour;
  ctx.fill();
  if (wide || highlighted) {
    ctx.strokeStyle = c.field;
    ctx.lineWidth = 1.5;
    ctx.stroke();
  }
}

function axisLabel(ctx, c, text, x, y, width, height, align) {
  ctx.fillStyle = c.green900;
  ctx.beginPath();
  ctx.roundRect(x, y, width, height, 3);
  ctx.fill();
  ctx.fillStyle = c.gold100;
  ctx.textBaseline = "middle";
  ctx.textAlign = align;
  ctx.font = align === "left" ? `400 11px ${c.mono}` : `400 11px ${c.text}`;
  ctx.fillText(text, align === "left" ? x + 5 : x + width / 2, y + height / 2 + 0.5);
  ctx.textBaseline = "alphabetic";
}

function distanceToSegment(p, { xa, ya, xb, yb }) {
  const dx = xb - xa;
  const dy = yb - ya;
  const length = dx * dx + dy * dy;
  const t = length ? clamp(((p.x - xa) * dx + (p.y - ya) * dy) / length, 0, 1) : 0;
  return Math.hypot(p.x - (xa + t * dx), p.y - (ya + t * dy));
}

function lowerBound(trades, time) {
  let lo = 0;
  let hi = trades.length;
  while (lo < hi) {
    const mid = (lo + hi) >> 1;
    if (trades[mid].t0 < time) lo = mid + 1;
    else hi = mid;
  }
  return lo;
}

/** "2017.09.25" for a minute count, for the date-range helper. */
function dottedDate(t) {
  const p = parts(t);
  return `${p.y}.${pad2(p.mo + 1)}.${pad2(p.d)}`;
}

/** Keeps pointer events coming to `el` during a drag; harmless if the pointer is already gone. */
function capture(el, pointerId) {
  try {
    el.setPointerCapture(pointerId);
  } catch {
    // the pointer ended before the drag started
  }
}
