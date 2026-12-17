// The guided tour: a glowing spotlight walks through the page one step at a time while the
// rest of the page is dimmed and blurred. The page under the spotlight stays live, so every
// step can be tried as it is explained. The tour opens any time from the Tour button, and
// Esc, × or "End tour" close it at any step; the next start offers to pick up from there.

import { h, icon, replaceChildren, prefersReducedMotion } from "./dom.js";

const STORE = "sobek-ii.tour";
const MARGIN = 14; // between the card and the edge of the window
const GAP = 18; // between the spotlight and the card, room for the arrow
const PAD = 8; // around the highlighted part of the page
const TWEEN_MS = 480;
const SWAP_MS = 150;
const NARROW = "(max-width: 640px)";
const SIDES = ["right", "bottom", "left", "top"];

/**
 * A step:
 *   id, title, body() -> nodes, tryIt() -> nodes, section,
 *   target: selector, element, list of them, or a function returning one (none: a centred card),
 *   placement: preferred side of the card, padding, radius,
 *   before(): prepares the page, needsResults: skipped until a backtest has run,
 *   nextLabel, action() -> {label, busyLabel, perform() -> true | false | step id}, welcome: bool.
 */
export class Tour {
  constructor(steps, { toast, launcher } = {}) {
    this.steps = steps;
    this.toast = toast;
    this.launcher = launcher;
    this.index = -1;
    this.isOpen = false;
    this.token = 0;
    this.raf = 0;
    this.still = 0;
    this.elements = [];
    this.clips = [];
    this.shown = null;
    this.tween = null;
    this.side = null;
    this.busy = false;
    this.frame = this.frame.bind(this);
    this.wake = this.wake.bind(this);
    this.onKey = this.onKey.bind(this);
    if (!this.load().seen) launcher?.classList.add("is-new");
  }

  // --- opening and closing ---------------------------------------------------------

  /** Opens the tour at its first step, or at the step with this id. */
  start(stepId) {
    if (!this.root) this.build();
    const from = stepId ? Math.max(0, this.steps.findIndex((s) => s.id === stepId)) : 0;
    if (this.isOpen) {
      this.go(from, 1);
      return;
    }
    document.querySelectorAll("dialog[open]").forEach((dialog) => dialog.close());
    this.returnFocus = document.activeElement;
    this.isOpen = true;
    this.reduced = prefersReducedMotion();
    this.side = null;
    this.shown = centre();
    this.root.hidden = false;
    this.root.classList.remove("is-leaving");
    this.card.classList.remove("is-swapping");
    document.addEventListener("keydown", this.onKey, true);
    document.addEventListener("scroll", this.wake, { capture: true, passive: true });
    window.addEventListener("resize", this.wake);
    this.resizer.observe(this.card);
    this.save({ seen: true });
    this.launcher?.classList.remove("is-new");
    this.launcher?.setAttribute("aria-expanded", "true");
    this.go(from, 1);
  }

  /** Closes the tour. `finished` means the last step was completed. */
  close(finished = false) {
    if (!this.isOpen) return;
    this.token += 1;
    this.isOpen = false;
    cancelAnimationFrame(this.raf);
    this.raf = 0;
    document.removeEventListener("keydown", this.onKey, true);
    document.removeEventListener("scroll", this.wake, { capture: true });
    window.removeEventListener("resize", this.wake);
    this.resizer.disconnect();
    this.launcher?.setAttribute("aria-expanded", "false");

    const step = this.steps[this.index];
    if (finished) this.save({ done: true, resume: null });
    else if (this.index > 0) this.save({ resume: step.id });

    this.root.classList.add("is-leaving");
    setTimeout(() => {
      if (!this.isOpen) this.root.hidden = true;
    }, this.reduced ? 0 : 260);

    if (!finished && this.index > 0) {
      this.toast?.(`Tour closed at step ${this.index + 1}. Open Tour at the top of the page any time to pick it up again.`);
    }
    const back = this.returnFocus;
    if (back && back.isConnected && back !== document.body) back.focus({ preventScroll: true });
    this.index = -1;
  }

  next() {
    if (!this.isOpen || this.busy) return;
    const step = this.steps[this.index];
    const action = step.action?.();
    if (action) {
      this.perform(action);
      return;
    }
    if (this.index >= this.steps.length - 1) this.close(true);
    else this.go(this.index + 1, 1);
  }

  back() {
    if (!this.isOpen || this.busy || this.index <= 0) return;
    this.go(this.index - 1, -1);
  }

  async perform(action) {
    this.busy = true;
    this.nextButton.classList.add("is-busy");
    this.nextButton.disabled = true;
    this.backButton.disabled = true;
    this.nextLabel.textContent = action.busyLabel || action.label;
    let answer = false;
    try {
      answer = await action.perform();
    } finally {
      this.busy = false;
      this.nextButton.classList.remove("is-busy");
      this.nextButton.disabled = false;
    }
    if (!this.isOpen) return;
    if (answer === false) {
      this.fill(this.steps[this.index]); // the step explains what is missing
      this.nudge();
    } else if (typeof answer === "string") {
      this.go(this.steps.findIndex((s) => s.id === answer), 1);
    } else if (this.index >= this.steps.length - 1) {
      this.close(true);
    } else {
      this.go(this.index + 1, 1);
    }
  }

  // --- moving between steps ----------------------------------------------------------

  async go(wanted, direction) {
    const token = ++this.token;
    let i = wanted;
    let elements = [];
    for (; i >= 0 && i < this.steps.length; i += direction) {
      const step = this.steps[i];
      if (step.needsResults && !document.getElementById("results-heading")) continue;
      if (step.before) await step.before();
      if (token !== this.token) return;
      elements = step.target ? this.resolve(step) : [];
      if (!step.target || elements.length) break;
    }
    if (i >= this.steps.length) {
      this.close(true);
      return;
    }
    if (i < 0) return;

    const first = this.index < 0;
    this.index = i;
    const step = this.steps[i];
    if (!first) {
      this.card.classList.add("is-swapping");
      await wait(this.reduced ? 0 : SWAP_MS);
      if (token !== this.token) return;
    }
    this.elements = elements;
    this.clips = elements.length ? clipAncestors(elements[0], elements) : [];
    this.side = null;
    this.narrow = window.matchMedia(NARROW).matches;
    this.root.classList.toggle("is-centered", !elements.length);
    this.root.classList.toggle("is-narrow", this.narrow);
    this.fill(step);
    if (elements.length) this.reveal(elements);
    this.tween = { from: this.shown || centre(), start: performance.now(), ms: this.reduced ? 0 : TWEEN_MS };
    this.ping();
    this.card.classList.remove("is-swapping");
    this.card.focus({ preventScroll: true });
    if (i > 0 && i < this.steps.length - 1) this.save({ resume: step.id });
    this.wake();
  }

  /** The elements a step points at, leaving out any that are not displayed. */
  resolve(step) {
    const raw = typeof step.target === "function" ? step.target() : step.target;
    return (Array.isArray(raw) ? raw : [raw])
      .map((t) => (typeof t === "string" ? document.querySelector(t) : t))
      .filter((el) => el && el.isConnected && el.getClientRects().length);
  }

  // --- the card ---------------------------------------------------------------------

  build() {
    this.veil = h("div", { class: "tour__veil", on: { click: () => this.nudge() } });
    this.spot = h("div", { class: "tour__spot", "aria-hidden": "true" });
    this.arrow = h("span", { class: "tour__arrow", "aria-hidden": "true" });
    this.numeral = h("span", { class: "numeral tour__numeral", "aria-hidden": "true" });
    this.eyebrow = h("p", { class: "eyebrow tour__eyebrow" });
    this.title = h("h2", { class: "tour__title", id: "tour-title" });
    this.crest = h("div", { class: "tour__crest", "aria-hidden": "true" },
      h("img", { src: "/img/medallion.webp", alt: "", width: "96", height: "96" }));
    this.body = h("div", { class: "tour__body", id: "tour-body" });
    this.progress = h("ol", { class: "tour__progress", "aria-hidden": "true" });
    this.endButton = h("button", { type: "button", class: "link-btn tour__end", on: { click: () => this.close() } });
    this.keys = h("p", { class: "tour__keys", "aria-hidden": "true", text: "← → to move · Esc to close" });
    this.backButton = h("button", { type: "button", class: "btn btn--quiet tour__back", on: { click: () => this.back() } },
      icon("prev"), "Back");
    this.nextLabel = h("span", {});
    this.nextButton = h("button", { type: "button", class: "btn tour__next", on: { click: () => this.next() } },
      this.nextLabel, icon("next"));
    this.card = h("section", {
      class: "tour__card", role: "dialog", "aria-modal": "false",
      "aria-labelledby": "tour-title", "aria-describedby": "tour-body", tabindex: "-1",
    },
    this.arrow,
    h("div", { class: "tour__inner" },
      h("div", { class: "tour__band", "aria-hidden": "true" }),
      h("div", { class: "tour__head" },
        this.numeral, this.eyebrow,
        h("button", {
          type: "button", class: "icon-btn tour__close", "aria-label": "End the tour", title: "End the tour (Esc)",
          on: { click: () => this.close() },
        }, icon("close"))),
      this.crest, this.title, this.body, this.progress, this.keys,
      h("div", { class: "tour__foot" }, this.endButton, this.backButton, this.nextButton)));
    this.root = h("div", { class: "tour", hidden: true }, this.veil, this.spot, this.card);
    this.resizer = new ResizeObserver(this.wake);
    document.body.append(this.root);
  }

  fill(step) {
    const n = this.index + 1;
    const total = this.steps.length;
    const last = this.index === total - 1;
    this.numeral.textContent = roman(n);
    this.numeral.hidden = Boolean(step.welcome);
    this.eyebrow.textContent = step.welcome ? "Guided tour" : `${step.section ? `${step.section} · ` : ""}Step ${n} of ${total}`;
    this.title.textContent = typeof step.title === "function" ? step.title() : step.title;

    this.crest.hidden = !step.welcome;
    const parts = [step.body()];
    const tryIt = step.tryIt?.();
    if (tryIt) parts.push(h("p", { class: "tour__try" }, icon("spark"), h("span", {}, h("b", { text: "Try it" }), " ", tryIt)));
    const resume = step.welcome ? this.resumable() : null;
    if (resume) {
      parts.push(h("p", { class: "tour__resume" },
        h("button", {
          type: "button", class: "link-btn",
          on: { click: () => this.go(resume.index, 1) },
        }, `Pick up at step ${resume.index + 1}: ${resume.title}`)));
    }
    replaceChildren(this.body, parts);

    replaceChildren(this.progress, this.steps.map((_, k) =>
      h("li", { class: k < this.index ? "is-done" : k === this.index ? "is-current" : null })));

    const action = step.action?.();
    this.nextLabel.textContent = action?.label || step.nextLabel || (last ? "Finish" : "Next");
    this.nextButton.disabled = false;
    this.backButton.hidden = this.index === 0;
    this.backButton.disabled = this.index === 0;
    this.endButton.textContent = this.index === 0 ? "Not now" : "End tour";
  }

  resumable() {
    const { resume, done } = this.load();
    const index = this.steps.findIndex((s) => s.id === resume);
    if (done && !resume) return null;
    if (index < 2 || index >= this.steps.length - 1) return null;
    const step = this.steps[index];
    return { index, title: typeof step.title === "function" ? step.title() : step.title };
  }

  /** Draws attention to the card, for a click outside it. */
  nudge() {
    if (this.reduced || !this.card.animate) {
      this.card.focus({ preventScroll: true });
      return;
    }
    this.card.animate([
      { translate: "0 0" }, { translate: "-6px 0" }, { translate: "5px 0" }, { translate: "-3px 0" }, { translate: "0 0" },
    ], { duration: 420, easing: "ease-out" });
    this.card.focus({ preventScroll: true });
  }

  ping() {
    this.spot.classList.remove("is-ping");
    void this.spot.offsetWidth; // restarts the animation
    this.spot.classList.add("is-ping");
  }

  // --- keyboard ---------------------------------------------------------------------

  onKey(event) {
    if (event.key === "Escape") {
      event.preventDefault();
      event.stopPropagation();
      this.close();
      return;
    }
    const active = document.activeElement;
    const inCard = this.card.contains(active) || active === document.body;
    if (!inCard) return;
    if (event.key === "ArrowRight" && active.tagName !== "INPUT") {
      event.preventDefault();
      this.next();
    } else if (event.key === "ArrowLeft" && active.tagName !== "INPUT") {
      event.preventDefault();
      this.back();
    } else if (event.key === "Tab") {
      // Keep the keyboard on the card; the highlighted part of the page stays usable with a pointer.
      const stops = [...this.card.querySelectorAll("button:not([disabled]):not([hidden])")];
      if (!stops.length) return;
      const index = stops.indexOf(active);
      if (event.shiftKey && (index <= 0)) {
        event.preventDefault();
        stops.at(-1).focus();
      } else if (!event.shiftKey && (index === stops.length - 1 || index < 0)) {
        event.preventDefault();
        stops[0].focus();
      }
    }
  }

  // --- following the page -------------------------------------------------------------

  wake() {
    this.still = 0;
    if (this.isOpen && !this.raf) this.raf = requestAnimationFrame(this.frame);
  }

  frame(now) {
    this.raf = 0;
    if (!this.isOpen || this.index < 0) return;
    const step = this.steps[this.index];
    if (step.target && this.elements.some((el) => !el.isConnected)) {
      this.elements = this.resolve(step); // the results were drawn again
      this.clips = this.elements.length ? clipAncestors(this.elements[0], this.elements) : [];
    }
    const live = this.elements.length ? this.measure(step) : null;
    let rect = live || centre();
    if (this.tween) {
      const t = this.tween.ms ? Math.min(1, (now - this.tween.start) / this.tween.ms) : 1;
      rect = mix(this.tween.from, rect, easeOut(t));
      if (t >= 1) this.tween = null;
    }
    if (!same(rect, this.shown) || this.still === 0) {
      this.paint(rect, Boolean(live));
      this.still = 1;
    } else {
      this.still += 1;
    }
    this.shown = rect;
    if (this.tween || this.still < 40) this.raf = requestAnimationFrame(this.frame);
  }

  /** The highlighted rectangle: the targets with padding, cut to what can be seen. */
  measure(step) {
    let box = null;
    for (const el of this.elements) {
      const r = el.getBoundingClientRect();
      if (!r.width && !r.height) continue;
      box = box ? union(box, r) : { left: r.left, top: r.top, right: r.right, bottom: r.bottom };
    }
    if (!box) return null;
    for (const clip of this.clips) {
      const c = clip.el.getBoundingClientRect();
      box = { left: Math.max(box.left, c.left), top: Math.max(box.top, c.top), right: Math.min(box.right, c.right), bottom: Math.min(box.bottom, c.bottom - clip.covered()) };
    }
    const pad = step.padding ?? PAD;
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    const left = clamp(box.left - pad, 3, vw - 3);
    const top = clamp(box.top - pad, 3, vh - 3);
    const right = clamp(box.right + pad, 3, vw - 3);
    const bottom = clamp(box.bottom + pad, 3, vh - 3);
    if (right - left < 2 || bottom - top < 2) return null;
    return { x: left, y: top, w: right - left, h: bottom - top, r: step.radius ?? 10 };
  }

  paint(rect, hasTarget) {
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    const { x, y, w, h: ht } = rect;
    if (w > 2 && ht > 2) {
      const r = Math.min(rect.r, w / 2, ht / 2);
      const n = (v) => Math.round(v * 10) / 10;
      const hole = `M${n(x + r)},${n(y)} H${n(x + w - r)} A${n(r)},${n(r)} 0 0 1 ${n(x + w)},${n(y + r)} V${n(y + ht - r)} `
        + `A${n(r)},${n(r)} 0 0 1 ${n(x + w - r)},${n(y + ht)} H${n(x + r)} A${n(r)},${n(r)} 0 0 1 ${n(x)},${n(y + ht - r)} `
        + `V${n(y + r)} A${n(r)},${n(r)} 0 0 1 ${n(x + r)},${n(y)} Z`;
      this.veil.style.setProperty("clip-path", `path(evenodd, "M0,0 H${vw} V${vh} H0 Z ${hole}")`);
    } else {
      this.veil.style.removeProperty("clip-path");
    }
    this.veil.style.setProperty("--cx", `${Math.round(x + w / 2)}px`);
    this.veil.style.setProperty("--cy", `${Math.round(y + ht / 2)}px`);
    this.spot.style.setProperty("transform", `translate(${x}px, ${y}px)`);
    this.spot.style.setProperty("width", `${w}px`);
    this.spot.style.setProperty("height", `${ht}px`);
    this.spot.style.setProperty("--r", `${rect.r}px`);
    this.place(hasTarget ? rect : null);
  }

  /** Puts the card beside the spotlight, on the first side where it fits. */
  place(rect) {
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    const cw = this.card.offsetWidth;
    const ch = this.card.offsetHeight;
    let x;
    let y;
    let side = null;

    if (!rect) {
      x = (vw - cw) / 2;
      y = Math.max(MARGIN, (vh - ch) / 2);
    } else if (this.narrow) {
      // A sheet along the bottom, or the top when the highlight is down there.
      x = (vw - cw) / 2;
      const below = vh - ch - 8;
      y = rect.y + rect.h / 2 > below && rect.y > ch + 16 ? 8 : below;
    } else {
      const step = this.steps[this.index];
      const order = step.placement ? [step.placement, ...SIDES.filter((s) => s !== step.placement)] : SIDES;
      const candidates = (this.side ? [this.side] : []).concat(order);
      for (const s of candidates) {
        const spot = sideSpot(s, rect, cw, ch, vw, vh);
        if (spot) {
          ({ x, y } = spot);
          side = s;
          break;
        }
      }
      if (!side) {
        // Nowhere beside it: a corner away from the middle of the highlight.
        x = rect.x + rect.w / 2 > vw / 2 ? MARGIN : vw - cw - MARGIN;
        y = vh - ch - MARGIN;
      }
    }
    this.side = side;
    this.card.dataset.side = side || "none";
    this.card.style.setProperty("transform", `translate3d(${Math.round(x)}px, ${Math.round(y)}px, 0)`);
    if (side === "left" || side === "right") {
      this.card.style.setProperty("--arrow", `${Math.round(clamp(rect.y + rect.h / 2 - y, 24, ch - 24))}px`);
    } else if (side) {
      this.card.style.setProperty("--arrow", `${Math.round(clamp(rect.x + rect.w / 2 - x, 24, cw - 24))}px`);
    }
  }

  /** Scrolls the targets into view, in the settings column too, leaving room for the card. */
  reveal(elements) {
    const behavior = this.reduced ? "auto" : "smooth";
    let box = unionOf(elements);
    const scroller = scrollParent(elements[0]);
    if (scroller) {
      const b = scroller.getBoundingClientRect();
      let d = centring(box, b.top + 16, b.bottom - 16 - coveredBottom(scroller, elements));
      d = clamp(d, -scroller.scrollTop, scroller.scrollHeight - scroller.clientHeight - scroller.scrollTop);
      if (d) {
        scroller.scrollBy({ top: d, behavior });
        box = { ...box, top: box.top - d, bottom: box.bottom - d };
      }
    }
    const reserve = this.narrow ? this.card.offsetHeight + 16 : 0;
    const d = centring(box, 20, window.innerHeight - reserve - 20);
    // A long smooth scroll is slow and leaves the card waiting, so far-off steps are jumped to.
    if (d) window.scrollBy({ top: d, behavior: Math.abs(d) > window.innerHeight * 1.5 ? "auto" : behavior });
  }

  // --- remembering progress -------------------------------------------------------------

  load() {
    try {
      return JSON.parse(localStorage.getItem(STORE)) || {};
    } catch {
      return {};
    }
  }

  save(changes) {
    try {
      localStorage.setItem(STORE, JSON.stringify({ ...this.load(), ...changes }));
    } catch {
      // private browsing: the tour simply starts from the beginning next time
    }
  }
}

// --- geometry -----------------------------------------------------------------------

function sideSpot(side, r, cw, ch, vw, vh) {
  const midY = clamp(r.y + r.h / 2 - ch / 2, MARGIN, vh - ch - MARGIN);
  const midX = clamp(r.x + r.w / 2 - cw / 2, MARGIN, vw - cw - MARGIN);
  if (ch > vh - 2 * MARGIN && (side === "left" || side === "right")) return null;
  switch (side) {
    case "right": return r.x + r.w + GAP + cw <= vw - MARGIN ? { x: r.x + r.w + GAP, y: midY } : null;
    case "left": return r.x - GAP - cw >= MARGIN ? { x: r.x - GAP - cw, y: midY } : null;
    case "bottom": return r.y + r.h + GAP + ch <= vh - MARGIN ? { x: midX, y: r.y + r.h + GAP } : null;
    case "top": return r.y - GAP - ch >= MARGIN ? { x: midX, y: r.y - GAP - ch } : null;
    default: return null;
  }
}

/** How far to scroll so that `box` sits in the middle of [lo, hi], or 0 if it is already inside. */
function centring(box, lo, hi) {
  if (box.top >= lo && box.bottom <= hi) return 0;
  const room = hi - lo;
  const height = box.bottom - box.top;
  if (height > room) return box.top - lo;
  return box.top + height / 2 - (lo + room / 2);
}

function scrollParent(el) {
  for (let p = el.parentElement; p && p !== document.body; p = p.parentElement) {
    const style = getComputedStyle(p);
    if (/(auto|scroll)/.test(style.overflowY) && p.scrollHeight > p.clientHeight + 1) return p;
  }
  return null;
}

/** The ancestors that cut off what can be seen of `el`, each with the height its sticky footer covers. */
function clipAncestors(el, elements) {
  const clips = [];
  for (let p = el.parentElement; p && p !== document.body; p = p.parentElement) {
    const style = getComputedStyle(p);
    if (style.overflowY !== "visible" || style.overflowX !== "visible") {
      const scroller = p;
      clips.push({ el: scroller, covered: () => coveredBottom(scroller, elements) });
    }
  }
  return clips;
}

/** The height of the bottom of `scroller` hidden by its sticky footers (the Run bar of the settings). */
function coveredBottom(scroller, elements) {
  let covered = 0;
  for (const child of scroller.children) {
    if (elements.some((el) => child.contains(el))) continue;
    const style = getComputedStyle(child);
    if (style.position === "sticky" && style.bottom !== "auto") covered += child.offsetHeight;
  }
  return covered;
}

function unionOf(elements) {
  return elements.map((el) => el.getBoundingClientRect()).reduce(union, {
    left: Infinity, top: Infinity, right: -Infinity, bottom: -Infinity,
  });
}

function union(a, b) {
  return { left: Math.min(a.left, b.left), top: Math.min(a.top, b.top), right: Math.max(a.right, b.right), bottom: Math.max(a.bottom, b.bottom) };
}

const centre = () => ({ x: window.innerWidth / 2, y: window.innerHeight / 2, w: 0, h: 0, r: 0 });
const mix = (a, b, t) => ({ x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t, w: a.w + (b.w - a.w) * t, h: a.h + (b.h - a.h) * t, r: a.r + (b.r - a.r) * t });
const same = (a, b) => Boolean(b) && ["x", "y", "w", "h"].every((k) => Math.abs(a[k] - b[k]) < 0.25);
const easeOut = (t) => 1 - (1 - t) ** 3;
const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));
const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

function roman(n) {
  const numerals = [[10, "X"], [9, "IX"], [5, "V"], [4, "IV"], [1, "I"]];
  let out = "";
  for (const [value, letters] of numerals) {
    while (n >= value) {
      out += letters;
      n -= value;
    }
  }
  return out;
}
