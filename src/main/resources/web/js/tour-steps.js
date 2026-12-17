// The steps of the guided tour, in page order. Each step points at a part of the page and
// explains it in a few sentences; "Try it" suggests something to do while it is highlighted.

import { $, $$, h } from "./dom.js";

const p = (...parts) => h("p", {}, parts);
const b = (text) => h("b", { text });
const i = (text) => h("i", { text });
const kbd = (text) => h("kbd", { text });
const narrow = () => window.matchMedia("(max-width: 640px)").matches;
const touch = () => window.matchMedia("(pointer: coarse)").matches;
const choosingTimes = () => $('input[name="mode"]:checked')?.value !== "interval";
const cardTitled = (title) => $$(".card__title").find((el) => el.textContent === title)?.closest(".card");
const hasResults = () => Boolean($("#results-heading"));
const canRun = () => !$("#run").disabled;

/** Opens the first instrument that has results, unless one is open already. */
function openInstrument() {
  if ($(".verdict") || $(".chart-card")) return;
  const tab = $$('.tab[id^="tab-file-"]').find((t) => $(".tab__count", t));
  tab?.click();
}

/** @param {{run: () => Promise<void>}} app */
export function tourSteps({ run }) {
  return [
    {
      id: "welcome",
      welcome: true,
      title: "Welcome to Sobek II",
      body: () => [
        p("Sobek II replays your historical candles, simulates a BUY and a SELL in every trade window you choose, and shows which side would have won."),
        p("This tour walks through the whole page in about two minutes. The page stays live, so you can try each part as it is explained. Leave at any step with ",
          kbd("Esc"), " or ×, and come back any time from ", b("Tour"), " at the top of the page."),
      ],
      nextLabel: "Start the tour",
    },
    {
      id: "settings",
      section: "Settings",
      title: "Your backtest settings",
      target: () => (narrow() ? ".ledger__head" : "#settings"),
      radius: 9,
      padding: 6,
      body: () => [
        p("Everything the command line can do is set here, in seven sections. Each setting shows its name in ",
          h("code", { text: "configuration.properties" }), ", and the engine checks your settings as you type."),
        p(b("Export"), " saves them as a file for the command line, ", b("Import"), " loads one, and ", b("Reset"), " returns to the server's settings."),
      ],
    },
    {
      id: "data",
      section: "Settings",
      title: "Choose the price data",
      target: "#article-data",
      body: () => [
        p("Tick the files to test in the server's library, or drop your own MetaTrader CSV exports on the dashed box: one candle per line, with date, time, open, high, low, close and volume."),
        p("Files you add stay in your browser until you run a backtest."),
      ],
      tryIt: () => "Untick a file to leave it out of the test.",
    },
    {
      id: "when",
      section: "Settings",
      title: "When to look",
      target: ["#article-period", "#article-session"],
      body: () => [
        p(b("Period"), " limits the dates tested, both ends included. ", b("Session"),
          " keeps only the candles between two times of day, for example 08:00 to 17:00 for the London session."),
        p("Every trade window has to fit inside the session."),
      ],
      tryIt: () => ["Press ", i("Use the data's range"), " to fill in the dates your files cover."],
    },
    {
      id: "candles",
      section: "Settings",
      title: "Which candles count",
      target: ["#article-days", "#article-volume"],
      body: () => [
        p("Pick the weekdays to test, and leave out quiet or frantic candles by their tick volume. A maximum of 0 means no limit."),
        p("Candles the filters leave out are still drawn on the chart, faded, so you can see what was ignored."),
      ],
      tryIt: () => "Click a day to switch it on or off.",
    },
    {
      id: "trades",
      section: "Settings",
      title: "When to trade",
      target: () => [".segmented", choosingTimes() ? "#mode-windows" : "#mode-interval"],
      body: () => (choosingTimes()
        ? [
          p(b("Times I choose"), " lists your own trade windows. Each row is one trade a day: it enters at the close of the first candle and exits at the close of the second. Add as many as you like; they may overlap."),
          p(b("Back-to-back windows"), " fills the session with windows of one length instead."),
        ]
        : [
          p(b("Back-to-back windows"), " fills the session with windows of one length, one after the other. ",
            b("Times I choose"), " lets you list your own windows instead."),
          p(i("Edit these windows one by one"), " turns the windows you have now into a list you can change."),
        ]),
      tryIt: () => (choosingTimes() ? "Add a window, or change a time, and watch it being checked." : "Pick a length from the chips."),
    },
    {
      id: "schedule",
      section: "Settings",
      title: "See the schedule",
      target: "#preview",
      body: () => [
        p("Before anything runs, this 24-hour timeline shows the session as a pale band with every trade window on it. Windows that overlap are stacked so each one stays visible."),
        p("The line underneath says how many trades a day that makes."),
      ],
      tryIt: () => (choosingTimes() ? "Drag across the timeline to draw a new window." : null),
    },
    {
      id: "run",
      section: "Settings",
      title: "Run the backtest",
      target: ".ledger__actions",
      placement: "right",
      body: () => [
        p("When the settings are ready, run the backtest here, or press ", kbd("Ctrl"), " + ", kbd("Enter"),
          " anywhere on the page. If something is missing, the line under the button says what."),
        hasResults()
          ? p("You already have results, so the tour carries on with them.")
          : canRun()
            ? p("Press ", b("Run it for me"), " and the tour will run it with these settings, then show you the results.")
            : p(i($("#run-hint").textContent || "The settings need attention first."), " Once that is fixed, press Next to run it."),
      ],
      action: () => {
        if (hasResults()) return null;
        if (!canRun()) return { label: "Skip the results", perform: async () => "help" };
        return {
          label: "Run it for me",
          busyLabel: "Running…",
          perform: async () => {
            await run();
            return hasResults();
          },
        };
      },
    },
    {
      id: "report",
      section: "Results",
      title: "Your report",
      needsResults: true,
      target: ".results__head",
      body: () => [
        p("The heading sums up what was tested: the files, the filters and the trade schedule."),
        p(b("Download report"), " saves the text report the command line prints, and ", b("Export trades"),
          " saves every trade as a CSV file for a spreadsheet."),
      ],
    },
    {
      id: "tabs",
      section: "Results",
      title: "One tab per instrument",
      needsResults: true,
      target: ".tabs",
      body: () => [
        p("Each price file has its own tab. With more than one file, ", b("Overview"), " compares them side by side, and ",
          b("Text report"), " shows exactly what the command line prints."),
        p("With a tab selected, ", kbd("←"), " and ", kbd("→"), " move between them."),
      ],
    },
    {
      id: "verdict",
      section: "Results",
      title: "The verdict",
      needsResults: true,
      before: openInstrument,
      target: ".verdict",
      body: () => [
        p("The big number is the win rate of the side that won more often. The bar splits every window into BUY wins, flat trades and SELL wins."),
        p("Underneath: the trades, both win rates, flat trades, windows skipped for missing candles, and how many candles the filters kept."),
      ],
    },
    {
      id: "chart",
      section: "Results",
      title: "Every trade, on the candles",
      needsResults: true,
      before: openInstrument,
      target: ".chart__stage",
      radius: 6,
      body: () => [
        p("Japanese candlesticks of the tested period. Each trade is a line from its entry ○ to its exit ●, green when BUY won and red when SELL won. The gold bands are your trade windows."),
        p("Hover over a trade for its details. ", b("Auto"), " picks the candle size that suits how far you have zoomed in."),
      ],
      tryIt: () => (touch()
        ? "Pinch to zoom and drag to move around."
        : ["Hold ", kbd("Ctrl"), " and scroll to zoom, drag to move, and double-click to see everything again."]),
    },
    {
      id: "chart-tools",
      section: "Results",
      title: "Chart controls",
      needsResults: true,
      before: openInstrument,
      target: () => {
        const card = $(".chart-card");
        return card ? [$(".card__head", card), $(".chart-bar", card)] : [];
      },
      body: () => [
        p("Choose a candle size or leave it on Auto, show or hide the trades and the volume, zoom, fit everything, unlock the price scale, go full screen, or save the view as a PNG image."),
        p("The arrows beside the trade count step through the trades one at a time; ", kbd("["), " and ", kbd("]"), " do the same from the keyboard."),
      ],
      tryIt: () => "Press the right arrow beside the trade count to jump to the first trade.",
    },
    {
      id: "patterns",
      section: "Results",
      title: "Patterns by day and by hour",
      needsResults: true,
      before: openInstrument,
      target: () => cardTitled("By day of the week"),
      body: () => [
        p("This table and the next split the results by weekday and by trade window, so you can see which days and which hours favoured BUY or SELL."),
      ],
    },
    {
      id: "ledger",
      section: "Results",
      title: "Every single trade",
      needsResults: true,
      before: openInstrument,
      target: () => cardTitled("Trade ledger"),
      placement: "top",
      body: () => [
        p("The ledger lists every simulated trade with its prices and the side that won. Filter it by day, by window or by how the price moved."),
        p("The target button on a row shows that trade on the chart."),
      ],
      tryIt: () => "Press the target button on any row.",
    },
    {
      id: "help",
      title: "Help is always here",
      target: ["#tour-open", "#guide-open"],
      radius: 8,
      body: () => [
        p(b("Guide"), " explains the rules behind every number. ", b("Tour"),
          " starts this tour again whenever you like, and offers to pick up where you stopped."),
        p("That is the whole page. Time to test your own ideas."),
      ],
      nextLabel: "Finish",
    },
  ];
}
