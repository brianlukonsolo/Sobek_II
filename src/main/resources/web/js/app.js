// Sobek II web app: wires the settings, the price files and the results together.

import { $, $$, h, replaceChildren, icon, formatBytes, formatDateRange, plural, download, stamp } from "./dom.js";
import { api, ApiError } from "./api.js";
import { SettingsForm, humanise } from "./settings.js";
import { installTooltip } from "./tooltip.js";
import { Tour } from "./tour.js";
import { tourSteps } from "./tour-steps.js";
import { refitOnResize, renderResults, renderWelcome, tradesCsv } from "./results.js";

const state = {
  info: null,
  library: { folder: "", available: false, files: [] },
  uploads: [], // {name, content, size, firstDate, lastDate}
  baseline: "",
  sourceText: "",
  result: null,
  ranAt: null,
  running: false,
};

let settings;
let tour;

// --- start-up -------------------------------------------------------------------

async function start() {
  installTooltip();
  refitOnResize();
  settings = new SettingsForm({ onChange: settingsChanged, dataRange, toast });
  tour = new Tour(tourSteps({ run }), { toast, launcher: $("#tour-open") });
  bindPage();
  renderWelcome($("#results-body"), { canRun: false, onRun: run, onGuide: openGuide, onTour: () => tour.start() });

  const [info, library, defaults] = await Promise.allSettled([api.info(), api.library(), api.defaults()]);

  if (info.status === "fulfilled") {
    state.info = info.value;
    const java = String(info.value.java).split("+")[0];
    const engine = $("#engine-status");
    engine.classList.add("is-ready");
    $(".engine__text", engine).textContent = `Engine ready · Java ${java}`;
    $("#colophon-meta").textContent =
      `Sobek II ${info.value.version} · Java ${java} · up to ${formatBytes(info.value.maxRequestBytes)} per backtest`;
  } else {
    const engine = $("#engine-status");
    engine.classList.add("is-down");
    $(".engine__text", engine).textContent = "Engine unreachable";
    toast(info.reason.message, "error");
  }

  if (library.status === "fulfilled") {
    state.library = library.value;
    renderLibrary(true);
  } else {
    replaceChildren($("#library-list"), h("li", { class: "library__empty", text: "The price library could not be loaded." }));
  }

  if (defaults.status === "fulfilled") {
    applySettings(defaults.value, null);
  } else {
    settings.load({});
    state.baseline = JSON.stringify(settings.values());
    setSource("Built-in defaults");
  }
}

/** Keeps the settings column, and so its Run button, inside the window. */
function fitLedger() {
  const top = Math.max(20, $(".layout").getBoundingClientRect().top + 30);
  document.documentElement.style.setProperty("--ledger-top", `${Math.round(top)}px`);
}

function bindPage() {
  fitLedger();
  window.addEventListener("scroll", fitLedger, { passive: true });
  window.addEventListener("resize", fitLedger);

  $("#settings").addEventListener("submit", (event) => {
    event.preventDefault();
    run();
  });
  document.addEventListener("keydown", (event) => {
    if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
      event.preventDefault();
      run();
    }
  });

  // library
  $("#library-all").addEventListener("click", () => {
    const boxes = $$('#library-list input[type="checkbox"]');
    const select = !boxes.every((box) => box.checked);
    boxes.forEach((box) => { box.checked = select; });
    libraryChanged();
  });
  $("#library-list").addEventListener("change", libraryChanged);

  // uploads
  const input = $("#upload-input");
  input.addEventListener("change", () => {
    addUploads([...input.files]);
    input.value = "";
  });
  const zone = $("#dropzone");
  zone.addEventListener("dragover", (event) => {
    event.preventDefault();
    event.dataTransfer.dropEffect = "copy";
    zone.classList.add("is-over");
  });
  zone.addEventListener("dragleave", () => zone.classList.remove("is-over"));
  zone.addEventListener("drop", (event) => {
    event.preventDefault();
    zone.classList.remove("is-over");
    addUploads([...event.dataTransfer.files]);
  });
  // A file dropped anywhere else must not replace the page.
  window.addEventListener("dragover", (event) => event.preventDefault());
  window.addEventListener("drop", (event) => event.preventDefault());

  // settings files
  $("#settings-export").addEventListener("click", () => {
    download("configuration.properties", settings.toProperties());
    toast("Settings saved as configuration.properties.");
  });
  const importInput = $("#import-input");
  $("#settings-import").addEventListener("click", () => importInput.click());
  importInput.addEventListener("change", async () => {
    const file = importInput.files[0];
    importInput.value = "";
    if (!file) return;
    try {
      if (file.size > 1024 * 1024) throw new ApiError("That file is too large to be a settings file.");
      const answer = await api.importSettings(await file.text());
      applySettings(answer, file.name);
    } catch (error) {
      toast(error.message, "error");
    }
  });
  $("#settings-reset").addEventListener("click", async () => {
    try {
      applySettings(await api.defaults(), null);
      toast("Settings returned to the server's defaults.");
    } catch (error) {
      toast(error.message, "error");
    }
  });

  // guide
  const guide = $("#guide");
  $("#guide-open").addEventListener("click", openGuide);
  $("#guide-close").addEventListener("click", () => guide.close());
  guide.addEventListener("click", (event) => {
    if (event.target === guide) guide.close();
  });

  // tour
  $("#tour-open").addEventListener("click", () => tour.start());
  $("#guide-tour").addEventListener("click", () => tour.start());
}

function openGuide() {
  $("#guide").showModal();
}

// --- settings ----------------------------------------------------------------------

/** Loads an answer from /api/defaults or /api/settings/import into the form. */
function applySettings(answer, importedFrom) {
  const notes = settings.load(answer.values || {});
  state.baseline = JSON.stringify(settings.values());
  const fileName = baseName(answer.file || "configuration.properties");
  if (importedFrom) setSource(`Imported from ${importedFrom}`, "");
  else if (answer.source === "file") setSource(`Loaded from ${fileName}`, answer.file);
  else setSource(`Built-in defaults: ${fileName} was not found`, answer.file || "");

  const messages = [...(answer.warnings || []), ...notes].map((message) => humanise(message));
  if (importedFrom) toast(`Settings imported from ${importedFrom}.`, messages.length ? "warning" : "info", messages);
  else if (messages.length) toast("Some saved settings need attention.", "warning", messages);
}

function setSource(text, path = "") {
  state.sourceText = text;
  $("#settings-source").title = path;
  showSource();
}

const baseName = (path) => String(path).split(/[\\/]/).filter(Boolean).at(-1) || String(path);

function showSource() {
  const edited = state.baseline && JSON.stringify(settings.values()) !== state.baseline;
  $("#settings-source").textContent = edited ? `${state.sourceText} · edited` : state.sourceText;
}

function settingsChanged() {
  showSource();
  updateRunState();
}

// --- price files --------------------------------------------------------------------

function renderLibrary(selectAll) {
  const { folder, available, files } = state.library;
  $("#library-folder").textContent = baseName(folder);
  $("#library-folder").title = folder;
  const list = $("#library-list");
  if (!available) {
    replaceChildren(list, h("li", { class: "library__empty", text: "The server has no price library folder. Add your own files below." }));
  } else if (files.length === 0) {
    replaceChildren(list, h("li", { class: "library__empty", text: "The library folder holds no .csv files yet. Add your own below." }));
  } else {
    replaceChildren(list, files.map((file) =>
      h("li", {},
        h("label", { class: "file" },
          h("input", { type: "checkbox", value: file.name, checked: selectAll }),
          h("span", { class: "file__check", "aria-hidden": "true" }),
          h("span", { class: "file__name", text: file.name }),
          h("span", { class: "file__meta", text: file.firstDate ? formatDateRange(file.firstDate, file.lastDate) : "No candles" }),
          h("span", { class: "file__size", text: formatBytes(file.size) })))));
  }
  $("#library-all").hidden = !available || files.length < 2;
  libraryChanged();
}

function libraryChanged() {
  const boxes = $$('#library-list input[type="checkbox"]');
  $("#library-all").textContent = boxes.length && boxes.every((box) => box.checked) ? "Clear all" : "Select all";
  settings.updateNotes();
  updateRunState();
}

const chosenLibrary = () => $$('#library-list input[type="checkbox"]:checked').map((box) => box.value);

async function addUploads(files) {
  const limit = state.info?.maxRequestBytes ?? 64 * 1024 * 1024;
  let added = 0;
  for (const file of files) {
    if (!/\.csv$/i.test(file.name) && file.type !== "text/csv") {
      toast(`${file.name} is not a .csv file, so it was not added.`, "error");
      continue;
    }
    const others = state.uploads.filter((u) => u.name !== file.name).reduce((sum, u) => sum + u.size, 0);
    if (others + file.size > limit * 0.95) {
      toast(`${file.name} would take the uploads past the ${formatBytes(limit)} limit of one backtest. Put large files in the server's library folder instead.`, "error");
      continue;
    }
    let content;
    try {
      content = await file.text();
    } catch {
      toast(`${file.name} could not be read.`, "error");
      continue;
    }
    const range = dateRangeOf(content);
    const upload = { name: file.name, content, size: file.size, ...range };
    const index = state.uploads.findIndex((u) => u.name === file.name);
    if (index >= 0) state.uploads[index] = upload;
    else state.uploads.push(upload);
    added += 1;
  }
  if (added) {
    renderUploads();
    toast(`${plural(added, "file")} added. ${added === 1 ? "It stays" : "They stay"} in your browser until you run a backtest.`);
  }
}

/** The first and last candle dates of a CSV text, if the lines look like candles. */
function dateRangeOf(text) {
  const lines = text.replace(/^﻿/, "").split(/\r\n|\r|\n/).filter((line) => line.trim());
  const dateOf = (line) => /^\s*(\d{4}\.\d{2}\.\d{2}),/.exec(line || "")?.[1] || null;
  return { firstDate: dateOf(lines[0]), lastDate: dateOf(lines.at(-1)), lines: lines.length };
}

function renderUploads() {
  replaceChildren($("#uploads"), state.uploads.map((upload) =>
    h("li", { class: "upload" },
      h("span", { class: "upload__name", text: upload.name }),
      h("span", { class: "upload__meta",
        text: [upload.firstDate && upload.lastDate ? formatDateRange(upload.firstDate, upload.lastDate) : "Dates not recognised", plural(upload.lines, "line"), formatBytes(upload.size)].join(" · ") }),
      h("button", {
        type: "button", class: "icon-btn", "aria-label": `Remove ${upload.name}`, title: "Remove",
        on: { click: () => {
          state.uploads = state.uploads.filter((u) => u !== upload);
          renderUploads();
        } },
      }, icon("trash")))));
  settings.updateNotes();
  updateRunState();
}

/** The dates covered by every chosen file, for the period shortcut. */
function dataRange() {
  const chosen = new Set(chosenLibrary());
  const ranges = [
    ...state.library.files.filter((f) => chosen.has(f.name)),
    ...state.uploads,
  ].filter((f) => f.firstDate && f.lastDate);
  if (!ranges.length) return null;
  return {
    from: ranges.map((r) => r.firstDate).sort()[0],
    to: ranges.map((r) => r.lastDate).sort().at(-1),
  };
}

// --- running --------------------------------------------------------------------------

function blocker() {
  if (state.running) return "Running…";
  const count = chosenLibrary().length + state.uploads.length;
  if (count === 0) return "Choose a library file or add your own to begin.";
  if (settings.checking) return null;
  if (!settings.valid) return "Fix the settings marked in red to run the backtest.";
  return null;
}

function updateRunState() {
  const reason = blocker();
  const count = chosenLibrary().length + state.uploads.length;
  const button = $("#run");
  button.disabled = Boolean(reason) || state.running;
  const shortcut = window.matchMedia("(pointer: fine)").matches ? " · Ctrl + Enter" : "";
  $("#run-hint").textContent = reason
    || `${plural(count, "file")} ready${settings.checking ? " · checking settings…" : ""}${shortcut}`;
  const welcomeRun = $(".welcome__cta .btn--primary");
  if (welcomeRun) welcomeRun.disabled = button.disabled;
}

async function run() {
  if (state.running) return;
  if (settings.checking) await settings.check();
  const reason = blocker();
  if (reason) {
    updateRunState();
    toast(reason, "error");
    return;
  }

  state.running = true;
  const button = $("#run");
  const results = $("#results");
  button.classList.add("is-busy");
  $(".btn__label", button).textContent = "Running…";
  results.setAttribute("aria-busy", "true");
  $("#results-busy").hidden = false;
  updateRunState();
  if (window.matchMedia("(max-width: 1180px)").matches) results.scrollIntoView({ behavior: "smooth", block: "start" });

  try {
    const result = await api.backtest({
      config: settings.values(),
      library: chosenLibrary(),
      uploads: state.uploads.map(({ name, content }) => ({ name, content })),
      verbose: settings.verbose,
      chart: true,
    });
    state.result = result;
    state.ranAt = new Date();
    renderResults($("#results-body"), result, {
      ranAt: state.ranAt,
      onDownloadReport: downloadReport,
      onExportTrades: exportTrades,
    });
    const top = results.getBoundingClientRect().top;
    if (top < 0 || top > window.innerHeight * 0.6) results.scrollIntoView({ behavior: "smooth", block: "start" });
    $("#results-heading")?.focus({ preventScroll: true });
    if (result.status === "failed") toast("No file could be read. The details are in the results.", "error");
  } catch (error) {
    if (error.status === 422 && error.problems.length) {
      settings.showProblems(error.problems);
      toast("The settings need attention before the backtest can run.", "error");
    } else {
      toast(error.message, "error");
    }
  } finally {
    state.running = false;
    button.classList.remove("is-busy");
    $(".btn__label", button).textContent = "Run backtest";
    results.setAttribute("aria-busy", "false");
    $("#results-busy").hidden = true;
    updateRunState();
  }
}

function downloadReport() {
  if (!state.result) return;
  download(`sobek-ii-report-${stamp(state.ranAt)}.txt`, state.result.report);
}

function exportTrades() {
  if (!state.result) return;
  download(`sobek-ii-trades-${stamp(state.ranAt)}.csv`, tradesCsv(state.result), "text/csv;charset=utf-8");
}

// --- toasts ----------------------------------------------------------------------------

function toast(message, kind = "info", details = []) {
  const box = $("#toasts");
  const close = () => {
    clearTimeout(timer);
    item.remove();
  };
  const item = h("div", { class: `toast toast--${kind}`, role: kind === "error" ? "alert" : "status" },
    icon(kind === "error" ? "alert" : kind === "warning" ? "info" : "check"),
    h("div", {},
      message,
      details.length ? h("ul", { class: "notice__list" }, details.map((d) => h("li", { text: d }))) : null),
    h("button", { type: "button", class: "icon-btn", "aria-label": "Dismiss", on: { click: close } }, icon("close")));
  box.append(item);
  while (box.children.length > 4) box.firstElementChild.remove();
  const timer = setTimeout(close, kind === "error" || details.length ? 12000 : 5000);
}

start();
