// The settings form: every key of configuration.properties, checked live by the server.

import { $, $$, h, s, replaceChildren, debounce, icon, formatDateRange, plural } from "./dom.js";
import { api } from "./api.js";

const DAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"];
const WEEKDAYS = DAYS.slice(0, 5);
const INTERVAL_OFF = new Set(["", "none", "0", "false", "off", "no", "00:00", "0:00"]);
const SNAP_MINUTES = 5;

/** Words used in messages instead of the property names. */
const LABELS = {
  filterDate_start: "Period from",
  filterDate_stop: "Period to",
  filterTime_start: "Session opens",
  filterTime_stop: "Session closes",
  filterDays_specific: "Trading days",
  filterVolume_min: "Minimum volume",
  filterVolume_max: "Maximum volume",
  tradeWindows: "Trade windows",
  tradeOpenedAtTime: "Enter at",
  tradeClosedAtTime: "Exit at",
  consecutiveTradesWithInterval: "Window length",
  closePriceDecimalPlaces: "Price decimals",
};
const KEYS = Object.keys(LABELS);
/** The keys the web app writes. A single window is written as tradeWindows, which replaces the two older keys. */
const EXPORT_KEYS = KEYS.filter((key) => key !== "tradeOpenedAtTime" && key !== "tradeClosedAtTime");

/** Rewrites a server message so it names fields the way the form does. */
export function humanise(message, key) {
  let text = message;
  if (key && text.startsWith(`${key} = `)) text = text.slice(key.length + 3);
  else if (key && text.startsWith(`${key}: `)) text = text.slice(key.length + 2);
  for (const k of KEYS) text = text.split(k).join(LABELS[k]);
  return text.charAt(0).toUpperCase() + text.slice(1);
}

export class SettingsForm {
  /**
   * @param {object} hooks
   * @param {() => void} hooks.onChange  called whenever validity or the schedule changes
   * @param {() => {from: string, to: string} | null} hooks.dataRange  dates covered by the chosen files
   * @param {(message: string, kind?: string) => void} hooks.toast
   */
  constructor({ onChange, dataRange, toast }) {
    this.onChange = onChange;
    this.dataRange = dataRange;
    this.toast = toast;
    this.state = { checking: true, valid: false, problems: [], warnings: [], schedule: null, filters: "" };
    this.controller = null;
    this.rows = []; // trade windows: {open, close} as typed
    this.geometry = { pad: 8, width: 240 };

    this.f = {
      dateStart: $("#f-date-start"),
      dateStop: $("#f-date-stop"),
      timeStart: $("#f-time-start"),
      timeStop: $("#f-time-stop"),
      volMin: $("#f-vol-min"),
      volMax: $("#f-vol-max"),
      interval: $("#f-interval"),
      decimals: $("#f-decimals"),
      verbose: $("#f-verbose"),
    };
    this.days = $$('input[name="day"]');
    this.modes = $$('input[name="mode"]');

    this.scheduleCheck = debounce(() => this.check(), 220);
    this.bind();
  }

  bind() {
    const form = $("#settings");
    form.addEventListener("input", (event) => {
      if (event.target === this.f.verbose) return;
      this.changed();
    });
    form.addEventListener("change", (event) => {
      if (event.target.name === "mode") this.showMode();
      if (event.target === this.f.verbose) return;
      this.changed();
    });
    for (const input of [this.f.timeStart, this.f.timeStop, this.f.interval]) {
      input.addEventListener("blur", () => {
        const tidy = tidyTime(input.value);
        if (tidy !== input.value) {
          input.value = tidy;
          this.changed();
        }
      });
    }
    $$(".chip[data-interval]").forEach((chip) =>
      chip.addEventListener("click", () => {
        this.f.interval.value = chip.dataset.interval;
        this.changed();
      }));
    $("#days-weekdays").addEventListener("click", () => this.setDays(WEEKDAYS));
    $("#days-all").addEventListener("click", () => this.setDays(DAYS));
    $("#period-clear").addEventListener("click", () => {
      this.f.dateStart.value = "";
      this.f.dateStop.value = "";
      this.changed();
    });
    $("#period-fit").addEventListener("click", () => {
      const range = this.dataRange();
      if (!range) {
        this.toast("Choose or upload a price file first, so its dates are known.", "error");
        return;
      }
      this.f.dateStart.value = range.from.replaceAll(".", "-");
      this.f.dateStop.value = range.to.replaceAll(".", "-");
      this.changed();
    });

    // trade windows
    $("#window-add").addEventListener("click", () => this.addRow());
    $("#windows-clear").addEventListener("click", () => {
      const count = this.rows.length;
      this.rows = [];
      this.renderRows();
      this.changed();
      $("#window-add").focus();
      this.toast(`${plural(count, "window")} removed.`);
    });
    $("#interval-to-windows").addEventListener("click", () => {
      const schedule = this.state.schedule;
      if (!this.valid || schedule?.mode !== "interval" || !schedule.windows.length) {
        this.toast("Fix the back-to-back settings first, so there are windows to edit.", "error");
        return;
      }
      this.rows = schedule.windows.map((w) => ({ open: w.open, close: w.close }));
      this.setMode("windows");
      this.renderRows();
      this.changed();
      this.toast(`${plural(schedule.windows.length, "window")} copied into the list. Remove or change any of them.`);
    });

    const preview = $("#preview-chart");
    preview.addEventListener("pointerdown", (event) => this.drawWindow(event));
    new ResizeObserver(debounce(() => this.renderPreview(), 80)).observe(preview);
  }

  get mode() {
    return this.modes.find((radio) => radio.checked)?.value || "windows";
  }

  get verbose() {
    return this.f.verbose.checked;
  }

  get valid() {
    return this.state.valid && !this.state.checking;
  }

  get checking() {
    return this.state.checking;
  }

  get schedule() {
    return this.state.schedule;
  }

  /** Fills the form from raw setting values (from the server or an imported file). */
  load(values) {
    const notes = [];
    const date = (key, input) => {
      const raw = (values[key] || "").trim();
      const m = /^(\d{4})[.-](\d{2})[.-](\d{2})$/.exec(raw);
      input.value = m ? `${m[1]}-${m[2]}-${m[3]}` : "";
      if (raw && !m) notes.push(`${LABELS[key]} '${raw}' is not a yyyy.MM.dd date, so it was left empty.`);
    };
    const number = (key, input) => {
      const raw = (values[key] || "").trim();
      input.value = /^\d+$/.test(raw) ? raw : "";
      if (raw && !/^\d+$/.test(raw)) notes.push(`${LABELS[key]} '${raw}' is not a whole number, so it was left empty.`);
    };

    date("filterDate_start", this.f.dateStart);
    date("filterDate_stop", this.f.dateStop);
    this.f.timeStart.value = (values.filterTime_start || "").trim();
    this.f.timeStop.value = (values.filterTime_stop || "").trim();
    number("filterVolume_min", this.f.volMin);
    number("filterVolume_max", this.f.volMax);
    number("closePriceDecimalPlaces", this.f.decimals);

    const chosen = new Set();
    for (const token of (values.filterDays_specific || "").split(",")) {
      const name = token.trim().toLowerCase();
      if (!name) continue;
      const day = DAYS.find((d) => d === name || (name.length === 3 && d.startsWith(name)));
      if (day) chosen.add(day);
      else notes.push(`'${token.trim()}' is not a day of the week, so it was ignored.`);
    }
    this.days.forEach((box) => { box.checked = chosen.has(box.value); });

    // Trade windows: the list if there is one, otherwise the older single window.
    const listed = (values.tradeWindows || "").trim();
    this.rows = [];
    if (listed) {
      for (const part of listed.split(",")) {
        const text = part.trim();
        if (!text) continue;
        const m = /^(\S+?)\s*(?:->|→|–|-)\s*(\S+)$/.exec(text);
        if (m) this.rows.push({ open: tidyTime(m[1]), close: tidyTime(m[2]) });
        else notes.push(`'${text}' is not a trade window like 09:00-10:00, so it was left out.`);
      }
    } else {
      const open = (values.tradeOpenedAtTime || "").trim();
      const close = (values.tradeClosedAtTime || "").trim();
      if (open || close) this.rows.push({ open, close });
    }
    this.renderRows();

    const interval = (values.consecutiveTradesWithInterval || "").trim();
    const off = INTERVAL_OFF.has(interval.toLowerCase());
    if (!off) this.f.interval.value = interval;
    else if (!this.f.interval.value) this.f.interval.value = "01:00";
    this.setMode(off ? "windows" : "interval");
    this.changed();
    return notes;
  }

  /** The complete trade windows as tradeWindows text, e.g. "09:00-10:00,14:00-15:30". */
  windowsText() {
    return this.rows.filter(isComplete).map((row) => `${row.open.trim()}-${row.close.trim()}`).join(",");
  }

  /** The settings as configuration.properties keys and text values. */
  values() {
    const dotted = (input) => input.value.replaceAll("-", ".");
    return {
      filterDate_start: dotted(this.f.dateStart),
      filterDate_stop: dotted(this.f.dateStop),
      filterTime_start: this.f.timeStart.value.trim(),
      filterTime_stop: this.f.timeStop.value.trim(),
      filterDays_specific: this.days.filter((box) => box.checked).map((box) => box.value).join(","),
      filterVolume_min: this.f.volMin.value.trim(),
      filterVolume_max: this.f.volMax.value.trim(),
      tradeWindows: this.windowsText(),
      consecutiveTradesWithInterval: this.mode === "interval" ? this.f.interval.value.trim() : "none",
      closePriceDecimalPlaces: this.f.decimals.value.trim(),
    };
  }

  /** The settings as a configuration.properties file for the command line. */
  toProperties() {
    const values = this.values();
    const when = new Date().toISOString().slice(0, 16).replace("T", " ");
    const lines = [
      "# Sobek II settings, exported from the web app on " + when + " (UTC).",
      "# Use them with: java -jar sobek-ii.jar --config <this file>",
      "# consecutiveTradesWithInterval wins over tradeWindows unless it is none.",
      "",
    ];
    for (const key of EXPORT_KEYS) lines.push(`${key}=${values[key]}`);
    return lines.join("\n") + "\n";
  }

  setDays(days) {
    this.days.forEach((box) => { box.checked = days.includes(box.value); });
    this.changed();
  }

  setMode(mode) {
    this.modes.forEach((radio) => { radio.checked = radio.value === mode; });
    this.showMode();
  }

  showMode() {
    const mode = this.mode;
    $("#mode-windows").hidden = mode !== "windows";
    $("#mode-interval").hidden = mode !== "interval";
    $("#preview").classList.toggle("is-drawable", mode === "windows");
  }

  // --- trade windows ---------------------------------------------------------

  /**
   * Adds a window. Without times it follows the last one with the same length (09:00 → 10:00
   * for the first) and is focused; a drawn window goes in time order and keeps the focus where it is.
   */
  addRow(open, close) {
    const drawn = open !== undefined;
    if (!drawn) {
      const last = [...this.rows].reverse().find((row) => isTime(row.open) && isTime(row.close));
      if (last) {
        const length = Math.max(SNAP_MINUTES, minutes(last.close) - minutes(last.open));
        const start = minutes(last.close);
        open = clock(Math.min(start, 1439 - SNAP_MINUTES));
        close = clock(Math.min(1439, minutes(open) + length));
      } else {
        open = "09:00";
        close = "10:00";
      }
    }
    let index = this.rows.length;
    if (drawn) {
      const at = this.rows.findIndex((row) => isTime(row.open) && minutes(row.open) > minutes(open));
      if (at >= 0) index = at;
    }
    this.rows.splice(index, 0, { open, close });
    this.renderRows(drawn ? undefined : index);
    this.changed();
    return index;
  }

  removeRow(index) {
    this.rows.splice(index, 1);
    this.renderRows();
    this.changed();
    const buttons = $$("#windows .window-row .icon-btn");
    (buttons[Math.min(index, buttons.length - 1)] || $("#window-add")).focus();
  }

  /** Draws the list. `focusIndex` focuses that row's first time. */
  renderRows(focusIndex) {
    const list = $("#windows");
    if (!this.rows.length) {
      replaceChildren(list, h("li", { class: "windows__empty", text: "No windows yet. Add one, or drag across the timeline below." }));
    } else {
      replaceChildren(list, this.rows.map((row, i) => this.rowElement(row, i)));
    }
    $("#windows-clear").hidden = this.rows.length < 2;
    if (focusIndex !== undefined) $$("#windows input")[focusIndex * 2]?.focus();
  }

  rowElement(row, index) {
    const n = index + 1;
    const length = h("span", { class: "window-row__length" });
    const showLength = () => {
      const span = isTime(row.open) && isTime(row.close) ? minutes(row.close) - minutes(row.open) : null;
      length.textContent = span > 0 ? duration(span) : "";
    };
    const time = (field, words) => {
      const input = h("input", {
        class: "input input--time", type: "text", inputmode: "numeric", autocomplete: "off", maxlength: "5",
        placeholder: field === "open" ? "09:00" : "10:00", value: row[field], "aria-label": `Window ${n} ${words}`,
      });
      // Runs before the form's own input listener, so the form always sees the new value.
      input.addEventListener("input", () => {
        row[field] = input.value;
        showLength();
      });
      input.addEventListener("blur", () => {
        const tidy = tidyTime(input.value);
        if (tidy === input.value) return;
        input.value = tidy;
        row[field] = tidy;
        showLength();
        this.changed();
      });
      return input;
    };
    showLength();
    return h("li", { class: "window-row" },
      h("span", { class: "window-row__n", "aria-hidden": "true", text: String(n) }),
      time("open", "enters at"),
      h("span", { class: "window-row__arrow", "aria-hidden": "true", text: "→" }),
      time("close", "exits at"),
      length,
      h("button", {
        type: "button", class: "icon-btn", "aria-label": `Remove window ${n}`, title: "Remove this window",
        on: { click: () => this.removeRow(index) },
      }, icon("trash")));
  }

  /** Drag across the timeline to add a window (only for "Times I choose"). */
  drawWindow(event) {
    if (this.mode !== "windows" || event.button !== 0) return;
    const box = $("#preview-chart");
    const svg = $("svg", box);
    if (!svg) return;
    event.preventDefault();
    const caption = $("#preview-caption");
    const before = [...caption.childNodes];
    const { pad, width } = this.geometry;
    const toMinute = (clientX) => {
      const rect = svg.getBoundingClientRect();
      const px = (clientX - rect.left) * (width / rect.width);
      const raw = ((px - pad) / (width - 2 * pad)) * 1440;
      const snapped = Math.round(raw / SNAP_MINUTES) * SNAP_MINUTES;
      return Math.max(0, Math.min(1439, snapped));
    };
    const xOf = (minute) => pad + (minute / 1440) * (width - 2 * pad);
    const from = toMinute(event.clientX);
    let to = from;
    const draft = s("rect", { class: "pv-draft", y: 12, height: 24, rx: 2, x: xOf(from), width: 1 });
    svg.append(draft);
    capture(box, event.pointerId);

    const update = () => {
      const a = Math.min(from, to);
      const b = Math.max(from, to);
      draft.setAttribute("x", xOf(a));
      draft.setAttribute("width", Math.max(1, xOf(b) - xOf(a)));
      caption.textContent = b - a >= SNAP_MINUTES ? `New window ${clock(a)} → ${clock(b)} (${duration(b - a)})` : "Drag to choose the window's length";
    };
    const move = (e) => {
      to = toMinute(e.clientX);
      update();
    };
    const finish = (e) => {
      box.removeEventListener("pointermove", move);
      box.removeEventListener("pointerup", finish);
      box.removeEventListener("pointercancel", finish);
      draft.remove();
      const a = Math.min(from, to);
      const b = Math.max(from, to);
      if (e.type === "pointerup" && b - a >= SNAP_MINUTES) {
        if (this.rows.some((row) => row.open === clock(a) && row.close === clock(b))) {
          this.toast(`${clock(a)} → ${clock(b)} is already in the list.`, "error");
          replaceChildren(caption, before);
        } else {
          this.addRow(clock(a), clock(b));
        }
      } else {
        replaceChildren(caption, before);
      }
    };
    update();
    box.addEventListener("pointermove", move);
    box.addEventListener("pointerup", finish);
    box.addEventListener("pointercancel", finish);
  }

  // --- checking ----------------------------------------------------------------

  changed() {
    this.state.checking = true;
    this.updateNotes();
    this.onChange();
    this.scheduleCheck();
  }

  /** Problems the browser can spot before asking the server. */
  localProblems() {
    const problems = [];
    const numbers = [["filterVolume_min", this.f.volMin], ["filterVolume_max", this.f.volMax], ["closePriceDecimalPlaces", this.f.decimals]];
    for (const [key, input] of numbers) {
      if (input.validity.badInput) problems.push({ key, message: "Enter a whole number." });
    }
    if (this.mode === "interval") {
      const value = this.f.interval.value.trim().toLowerCase();
      if (!value) problems.push({ key: "consecutiveTradesWithInterval", message: "Enter a window length in HH:mm, for example 01:00." });
      else if (INTERVAL_OFF.has(value)) problems.push({ key: "consecutiveTradesWithInterval", message: "A length of 00:00 means no windows; choose “Times I choose” instead." });
    } else {
      if (!this.rows.length) problems.push({ key: "tradeWindows", message: "Add at least one window, or switch to back-to-back windows.", rows: [] });
      this.rows.forEach((row, i) => {
        const open = row.open.trim();
        const close = row.close.trim();
        if (!open && !close) problems.push({ key: "tradeWindows", message: `Window ${i + 1} is empty; fill it in or remove it.`, rows: [i] });
        else if (!open || !close) problems.push({ key: "tradeWindows", message: `Window ${i + 1} needs both an entry and an exit time.`, rows: [i] });
      });
    }
    return problems;
  }

  async check() {
    this.controller?.abort();
    const controller = new AbortController();
    this.controller = controller;
    const local = this.localProblems();
    try {
      const answer = await api.validate(this.values(), controller.signal);
      if (controller.signal.aborted) return;
      const fromServer = answer.problems
        // The browser's own message is clearer than the server's for the same field...
        .filter((p) => p.key === "tradeWindows" || !local.some((l) => l.key && l.key === p.key))
        // ...and an empty or unfinished list already says why there are no trades.
        .filter((p) => !(p.message.startsWith("no trades defined") && local.some((l) => l.key === "tradeWindows")))
        .map((p) => (p.key === "tradeWindows" ? { ...p, rows: this.rowsNamedIn(p.message) } : p));
      const problems = [...local, ...fromServer];
      this.state = {
        checking: false,
        valid: answer.valid && local.length === 0,
        problems,
        warnings: answer.warnings || [],
        schedule: answer.schedule || null,
        filters: answer.filters || "",
      };
    } catch (error) {
      if (error.name === "AbortError") return;
      this.state = { checking: false, valid: false, problems: [{ key: null, message: error.message }], warnings: [], schedule: null, filters: "" };
    }
    this.showProblems(this.state.problems, this.state.warnings);
    this.renderPreview();
    this.onChange();
  }

  /** The rows a server message is about: "window 2" counts only the complete rows that were sent. */
  rowsNamedIn(message) {
    const m = /window (\d+)\b/i.exec(message);
    if (!m) return null;
    const complete = this.rows.map((row, i) => (isComplete(row) ? i : -1)).filter((i) => i >= 0);
    const index = complete[Number(m[1]) - 1];
    return index === undefined ? null : [index];
  }

  /** Shows problems next to their fields; problems without a field go in the notice area. */
  showProblems(problems, warnings = []) {
    $$(".field__error").forEach((el) => { el.hidden = true; el.textContent = ""; });
    $$("#settings [aria-invalid]").forEach((el) => el.removeAttribute("aria-invalid"));
    $$("#windows .window-row").forEach((row) => row.classList.remove("is-invalid"));
    const general = [];
    for (const problem of problems) {
      const slot = problem.key && $(`#err-${problem.key}`);
      if (slot && !slot.parentElement.closest("[hidden]")) {
        const text = humanise(problem.message, problem.key);
        slot.textContent = slot.textContent ? `${slot.textContent} ${text}` : text;
        slot.hidden = false;
        if (problem.key === "tradeWindows") {
          const rows = $$("#windows .window-row");
          for (const i of problem.rows ?? rows.map((_, index) => index)) {
            if (!rows[i]) continue;
            rows[i].classList.add("is-invalid");
            $$("input", rows[i]).forEach((input) => input.setAttribute("aria-invalid", "true"));
          }
        } else {
          $$("input", slot.closest("[data-key]")).forEach((input) => input.setAttribute("aria-invalid", "true"));
        }
      } else {
        general.push(humanise(problem.message, problem.key));
      }
    }
    const notices = $("#settings-notices");
    replaceChildren(notices,
      general.length ? notice("problem", general.length === 1 ? "One thing to fix" : `${general.length} things to fix`, general) : null,
      warnings.length ? notice("warning", "Note", warnings.map((w) => humanise(w))) : null);
  }

  updateNotes() {
    const chosen = this.days.filter((box) => box.checked).map((box) => box.value);
    $("#days-note").textContent = chosen.length === 0
      ? "No day chosen, so every day is included."
      : chosen.length === 7 ? "Every day is included."
        : `Trading on ${chosen.map((d) => d.charAt(0).toUpperCase() + d.slice(1, 3)).join(", ")}.`;

    const range = this.dataRange();
    $("#period-note").textContent = range
      ? `Your data covers ${formatDateRange(range.from, range.to)}. Both dates are included.`
      : "Both dates are included. Leave a date empty for no limit.";

    const interval = this.f.interval.value.trim();
    $$(".chip[data-interval]").forEach((chip) => chip.setAttribute("aria-pressed", String(chip.dataset.interval === interval)));
  }

  /** The session and its trade windows on a 24-hour line. */
  renderPreview() {
    const box = $("#preview-chart");
    const figure = $("#preview");
    const caption = $("#preview-caption");
    const width = Math.max(240, box.clientWidth);
    const height = 70;
    const pad = 8;
    this.geometry = { pad, width };
    const x = (time) => pad + (minutes(time) / 1440) * (width - 2 * pad);
    const schedule = this.state.schedule;
    const values = this.values();
    const sessionFrom = isTime(values.filterTime_start) ? values.filterTime_start : "00:00";
    const sessionTo = isTime(values.filterTime_stop) ? values.filterTime_stop : "23:59";

    const svg = s("svg", { viewBox: `0 0 ${width} ${height}`, role: "img", "aria-label": "Trade windows across the day" });
    svg.append(s("rect", { class: "pv-track", x: pad, y: 6, width: width - 2 * pad, height: 36 }));
    svg.append(s("line", { class: "pv-axis", x1: pad, x2: width - pad, y1: 42, y2: 42 }));
    const labelEvery = width < 460 ? 6 : 3;
    for (let hour = 0; hour <= 24; hour += 3) {
      const tx = pad + (hour / 24) * (width - 2 * pad);
      svg.append(s("line", { class: "pv-tick", x1: tx, x2: tx, y1: 42, y2: hour % labelEvery ? 44 : 46 }));
      if (hour % labelEvery) continue;
      svg.append(s("text", { class: "pv-label", x: tx, y: 60, "text-anchor": hour === 0 ? "start" : hour === 24 ? "end" : "middle", text: `${String(hour).padStart(2, "0")}:00` }));
    }
    svg.append(s("rect", { class: "pv-session", x: x(sessionFrom), y: 10, width: Math.max(1, x(sessionTo) - x(sessionFrom)), height: 28, rx: 3 }));
    const windows = schedule?.windows || [];
    // Overlapping windows are stacked in up to three lanes so each stays visible.
    const depth = Math.min(3, overlapDepth(windows));
    const laneHeight = 18 / depth;
    const lanes = [];
    windows.forEach((w, i) => {
      let lane = lanes.findIndex((end) => minutes(w.open) >= end);
      if (lane < 0) lane = Math.min(lanes.length, depth - 1);
      lanes[lane] = Math.max(lanes[lane] ?? 0, minutes(w.close));
      const x1 = x(w.open);
      const x2 = x(w.close);
      svg.append(s("rect", {
        class: i % 2 ? "pv-window pv-window--alt" : "pv-window",
        x: x1 + 0.5, y: 15 + lane * laneHeight, width: Math.max(1, x2 - x1 - 1), height: Math.max(3, laneHeight - (depth > 1 ? 1 : 0)), rx: 2,
      }, s("title", { text: `${w.open} → ${w.close}` })));
    });
    replaceChildren(box, svg);

    figure.classList.toggle("is-invalid", !this.state.valid && !this.state.checking);
    const draw = this.mode === "windows" ? " Drag across the line to add a window." : "";
    if (this.state.checking && !schedule) {
      caption.textContent = "Checking the schedule…";
    } else if (!this.state.valid || !schedule) {
      caption.textContent = `Fix the settings above to see the trade windows.${draw}`;
    } else if (windows.length === 1) {
      replaceChildren(caption, h("b", { text: "One trade a day" }), `, ${windows[0].open} → ${windows[0].close}.${draw}`);
    } else if (windows.length <= 4) {
      const listed = windows.map((w) => `${w.open} → ${w.close}`);
      replaceChildren(caption, h("b", { text: `${plural(windows.length, "trade")} a day` }),
        `: ${listed.slice(0, -1).join(", ")} and ${listed.at(-1)}.${draw}`);
    } else {
      replaceChildren(caption, h("b", { text: `${plural(windows.length, "trade")} a day` }),
        `, from ${windows[0].open} → ${windows[0].close} to ${windows.at(-1).open} → ${windows.at(-1).close}.${draw}`);
    }
  }
}

function notice(kind, title, items) {
  return h("div", { class: `notice notice--${kind}`, role: kind === "problem" ? "alert" : null },
    icon(kind === "problem" ? "alert" : "info"),
    h("p", { class: "notice__title", text: title }),
    h("ul", { class: "notice__list" }, items.map((item) => h("li", { text: item }))));
}

const isTime = (text) => /^([01]?\d|2[0-4]):[0-5]\d$/.test((text || "").trim());
const isComplete = (row) => Boolean(row.open.trim() && row.close.trim());
const minutes = (time) => {
  const [hh, mm] = time.trim().split(":").map(Number);
  return Math.min(1439, hh * 60 + mm);
};
const clock = (minute) => `${String(Math.floor(minute / 60)).padStart(2, "0")}:${String(minute % 60).padStart(2, "0")}`;
const duration = (span) => {
  const hours = Math.floor(span / 60);
  const mins = span % 60;
  return hours && mins ? `${hours} h ${mins} min` : hours ? `${hours} h` : `${mins} min`;
};

/** The most windows open at the same moment (at least 1). A window closing as another opens does not overlap it. */
function overlapDepth(windows) {
  const events = windows.flatMap((w) => [[minutes(w.open), 1], [minutes(w.close), -1]]).sort((a, b) => a[0] - b[0] || a[1] - b[1]);
  let open = 0;
  let depth = 1;
  for (const [, change] of events) {
    open += change;
    depth = Math.max(depth, open);
  }
  return depth;
}

/** "800" → "08:00", "8" → "08:00", "8:5" stays as typed so the server can explain it. */
function tidyTime(text) {
  const value = text.trim();
  if (/^\d{1,2}$/.test(value)) return `${value.padStart(2, "0")}:00`;
  if (/^\d{3,4}$/.test(value)) return `${value.slice(0, -2).padStart(2, "0")}:${value.slice(-2)}`;
  if (/^\d:\d{2}$/.test(value)) return `0${value}`;
  return value;
}

/** Keeps pointer events coming to `el` during a drag; harmless if the pointer is already gone. */
function capture(el, pointerId) {
  try {
    el.setPointerCapture(pointerId);
  } catch {
    // the pointer ended before the drag started
  }
}
