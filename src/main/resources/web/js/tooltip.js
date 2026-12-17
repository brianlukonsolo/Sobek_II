// One tooltip for the whole page. Marks register their content with tip(); the price
// chart, which draws on a canvas, places it directly with showTipAt().

import { $, h, replaceChildren } from "./dom.js";

const tips = new WeakMap();
let box = null;
let active = null;

function render(data, x, y) {
  replaceChildren(box,
    h("p", { class: "tooltip__title", text: data.title }),
    data.rows.map((row) => h("div", { class: "tooltip__row" },
      h("span", { class: "tooltip__key", style: { background: row.colour || "transparent" } }),
      h("span", { class: "tooltip__value", text: row.value }),
      h("span", { class: "tooltip__name", text: row.name }))));
  box.hidden = false;
  const { width, height } = box.getBoundingClientRect();
  const left = Math.min(window.innerWidth - width - 12, x + 16);
  const top = y + height + 24 > window.innerHeight ? y - height - 14 : y + 18;
  box.style.setProperty("left", `${Math.max(12, left)}px`);
  box.style.setProperty("top", `${Math.max(12, top)}px`);
}

export function installTooltip() {
  box = $("#tooltip");
  const show = (target, x, y) => {
    const data = tips.get(target);
    if (!data) return;
    active?.classList.remove("is-active");
    active = target;
    target.classList.add("is-active");
    render(data, x, y);
  };
  const hide = () => {
    if (!active) return;
    hideTip();
  };
  document.addEventListener("pointermove", (event) => {
    const target = event.target.closest?.("[data-tip]");
    if (target) show(target, event.clientX, event.clientY);
    else hide();
  });
  document.addEventListener("focusin", (event) => {
    const target = event.target.closest?.("[data-tip]");
    if (!target) return;
    const rect = target.getBoundingClientRect();
    show(target, rect.left + rect.width / 2, rect.bottom);
  });
  document.addEventListener("focusout", hide);
  window.addEventListener("scroll", hideTip, { passive: true });
}

/** Registers tooltip content for `el`: a title and rows of {colour, value, name}. */
export function tip(el, title, rows) {
  el.dataset.tip = "";
  tips.set(el, { title, rows });
  return el;
}

/** Shows the tooltip next to a point on the screen (for marks that are not elements). */
export function showTipAt(title, rows, x, y) {
  if (!box) return;
  active?.classList.remove("is-active");
  active = null;
  render({ title, rows }, x, y);
}

export function hideTip() {
  if (!box) return;
  box.hidden = true;
  active?.classList.remove("is-active");
  active = null;
}
