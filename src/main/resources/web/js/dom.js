// Small DOM and formatting helpers. Everything that comes from data (file names,
// messages, prices) is inserted as text, never as HTML.

const SVG_NS = "http://www.w3.org/2000/svg";

/**
 * Creates an element. `attrs` may hold:
 *   class, text, dataset (object), on (object of event listeners), style (object of
 *   CSS properties set through the CSSOM), and any other attribute (false/null skips it).
 * Children may be nodes, strings or arrays of them; null and false are skipped.
 */
export function h(tag, attrs = {}, ...children) {
  const el = document.createElement(tag);
  applyAttrs(el, attrs);
  append(el, children);
  return el;
}

/** Same as {@link h} for SVG elements. */
export function s(tag, attrs = {}, ...children) {
  const el = document.createElementNS(SVG_NS, tag);
  applyAttrs(el, attrs);
  append(el, children);
  return el;
}

function applyAttrs(el, attrs) {
  for (const [name, value] of Object.entries(attrs)) {
    if (value === null || value === undefined || value === false) continue;
    if (name === "class") el.setAttribute("class", value);
    else if (name === "text") el.textContent = value;
    else if (name === "dataset") Object.assign(el.dataset, value);
    else if (name === "on") for (const [type, fn] of Object.entries(value)) el.addEventListener(type, fn);
    else if (name === "style") for (const [prop, v] of Object.entries(value)) el.style.setProperty(prop, v);
    else el.setAttribute(name, value === true ? "" : String(value));
  }
}

function append(el, children) {
  for (const child of children.flat(Infinity)) {
    if (child === null || child === undefined || child === false) continue;
    el.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
}

/** Removes every child of `el`, then appends `children`. */
export function replaceChildren(el, ...children) {
  el.replaceChildren();
  append(el, children);
  return el;
}

export const $ = (selector, root = document) => root.querySelector(selector);
export const $$ = (selector, root = document) => [...root.querySelectorAll(selector)];

/** An icon from a small built-in set, drawn with strokes in the current text colour. */
export function icon(name) {
  const paths = {
    alert: ["M10 2.8 18 17H2z", "M10 8v4", "M10 14.6v.1"],
    info: ["M10 1.75a8.25 8.25 0 1 0 0 16.5 8.25 8.25 0 0 0 0-16.5z", "M10 9v5", "M10 6.2v.1"],
    check: ["M4 10.5 8 14.5 16 5.5"],
    close: ["M5 5l10 10M15 5 5 15"],
    download: ["M10 3v10M6 9.5 10 13.5 14 9.5", "M3.5 15v1.25c0 .69.56 1.25 1.25 1.25h10.5c.69 0 1.25-.56 1.25-1.25V15"],
    table: ["M3 4.5h14v11H3z", "M3 8.5h14M8 8.5v7"],
    doc: ["M5 2.5h7l3.5 3.5v11.5H5z", "M12 2.5V6h3.5", "M7.5 10h5M7.5 13h5"],
    trash: ["M4 6h12M8 6V4h4v2M6 6l.8 10.5h6.4L14 6"],
    plus: ["M10 4.5v11M4.5 10h11"],
    minus: ["M4.5 10h11"],
    fit: ["M3 7.5V3h4.5M12.5 3H17v4.5M17 12.5V17h-4.5M7.5 17H3v-4.5"],
    expand: ["M11.5 3H17v5.5M17 3l-6 6M8.5 17H3v-5.5M3 17l6-6"],
    image: ["M3 4.5h14v11H3z", "M3 13l4-4 3.5 3.5L13 10l4 4", "M12.75 7.25v.1"],
    prev: ["M12 4.5 6.5 10l5.5 5.5"],
    next: ["M8 4.5l5.5 5.5L8 15.5"],
    target: ["M10 2.5v3M10 14.5v3M2.5 10h3M14.5 10h3", "M10 5.5a4.5 4.5 0 1 0 0 9 4.5 4.5 0 0 0 0-9z", "M10 9.6v.8"],
    scale: ["M10 2.5v15M7 5.5l3-3 3 3M7 14.5l3 3 3-3"],
    compass: ["M10 1.75a8.25 8.25 0 1 0 0 16.5 8.25 8.25 0 0 0 0-16.5z", "m13.2 6.8-1.9 4.5-4.5 1.9 1.9-4.5z"],
    spark: ["M10 2.5c.6 3.6 1.9 4.9 5.5 5.5-3.6.6-4.9 1.9-5.5 5.5-.6-3.6-1.9-4.9-5.5-5.5 3.6-.6 4.9-1.9 5.5-5.5z", "M15.5 13.5v3M14 15h3"],
  };
  return s("svg", { class: "icon", viewBox: "0 0 20 20", "aria-hidden": "true" },
    (paths[name] || paths.info).map((d) => s("path", { d })));
}

// --- formatting ------------------------------------------------------------

const integer = new Intl.NumberFormat("en-US");
const months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

export const formatInt = (n) => integer.format(n);

/** One decimal and a % sign, like the command-line report; "–" when there is no rate. */
export const formatPercent = (rate) =>
  rate === null || rate === undefined || Number.isNaN(Number(rate)) ? "–" : `${Number(rate).toFixed(1)}%`;

export const share = (part, whole) => (whole > 0 ? (100 * part) / whole : null);

export function formatBytes(bytes) {
  if (bytes == null || bytes < 0) return "";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(bytes < 10240 ? 1 : 0)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}

/** "2017.09.25" → "25 Sep 2017". Anything else is returned unchanged. */
export function formatDate(dotted) {
  const m = /^(\d{4})\.(\d{2})\.(\d{2})$/.exec(dotted || "");
  return m ? `${Number(m[3])} ${months[Number(m[2]) - 1]} ${m[1]}` : dotted || "";
}

/** A date range in words: "20 – 29 Sep 2017", "28 Sep – 3 Oct 2017", "1 Dec 2016 – 2 Jan 2017". */
export function formatDateRange(from, to) {
  if (!from || !to) return "";
  if (from === to) return formatDate(from);
  const [fy, fm, fd] = from.split(".");
  const [ty, tm, td] = to.split(".");
  if (fy === ty && fm === tm) return `${Number(fd)} – ${Number(td)} ${months[Number(tm) - 1]} ${ty}`;
  if (fy === ty) return `${Number(fd)} ${months[Number(fm) - 1]} – ${Number(td)} ${months[Number(tm) - 1]} ${ty}`;
  return `${formatDate(from)} – ${formatDate(to)}`;
}

export const plural = (n, one, many = `${one}s`) => `${formatInt(n)} ${n === 1 ? one : many}`;

// --- behaviour -------------------------------------------------------------

export function debounce(fn, wait) {
  let timer;
  return (...args) => {
    clearTimeout(timer);
    timer = setTimeout(() => fn(...args), wait);
  };
}

export const prefersReducedMotion = () => window.matchMedia("(prefers-reduced-motion: reduce)").matches;

/** Saves `text` as a file through the browser's download. */
export function download(fileName, text, type = "text/plain;charset=utf-8") {
  downloadBlob(fileName, new Blob([text], { type }));
}

/** Saves a blob (an image, say) as a file through the browser's download. */
export function downloadBlob(fileName, blob) {
  const url = URL.createObjectURL(blob);
  const link = h("a", { href: url, download: fileName });
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/** A file-name-safe timestamp, e.g. 20261217-0942. */
export function stamp(date = new Date()) {
  const p = (n) => String(n).padStart(2, "0");
  return `${date.getFullYear()}${p(date.getMonth() + 1)}${p(date.getDate())}-${p(date.getHours())}${p(date.getMinutes())}`;
}

/** Counts a number up from zero, unless the reader prefers less motion. */
export function countUp(el, target, { decimals = 0, suffix = "", duration = 900 } = {}) {
  const render = (v) => { el.firstChild.nodeValue = v.toFixed(decimals); };
  el.replaceChildren(document.createTextNode(""), suffix ? h("small", { text: suffix }) : "");
  if (prefersReducedMotion() || !Number.isFinite(target)) {
    el.firstChild.nodeValue = Number.isFinite(target) ? target.toFixed(decimals) : "–";
    return;
  }
  const start = performance.now();
  const tick = (now) => {
    const t = Math.min(1, (now - start) / duration);
    render(target * (1 - Math.pow(1 - t, 3)));
    if (t < 1) requestAnimationFrame(tick);
  };
  requestAnimationFrame(tick);
}
