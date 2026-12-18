<p align="center">🌐 <strong><a href="https://brianlukonsolo.github.io/Sobek_II/">Explore the live project page →</a></strong></p>

<p align="center">
  <img src="docs/images/sobek-ii-logo.webp" alt="Sobek II – Forex Price Analysis, built with Java" width="100%">
</p>

<p align="center">
  <b>Backtest time-of-day forex trades on historical candle data.</b><br>
  <i>"If I had bought EURUSD at 09:00 and sold at 10:00 every weekday, how often would I have been right?"</i><br>
  Sobek II answers questions like that in a fraction of a second, in your browser or on the command line.
</p>

<p align="center">
  <img alt="Java 27" src="https://img.shields.io/badge/Java-27-B68D3D?logo=openjdk&amp;logoColor=FAE3B8&amp;labelColor=183913">
  <img alt="Maven 3.10" src="https://img.shields.io/badge/Maven-3.10-B68D3D?logo=apachemaven&amp;logoColor=FAE3B8&amp;labelColor=183913">
  <img alt="Tests: JUnit 6" src="https://img.shields.io/badge/tests-JUnit%206-B68D3D?logo=junit5&amp;logoColor=FAE3B8&amp;labelColor=183913">
  <img alt="Docker ready" src="https://img.shields.io/badge/Docker-ready-B68D3D?logo=docker&amp;logoColor=FAE3B8&amp;labelColor=183913">
  <img alt="Runtime dependencies: 0" src="https://img.shields.io/badge/runtime%20dependencies-0-820F09?labelColor=183913">
</p>

---

<!-- project-demo:start -->
## 🎬 30-second recorded demo


<!-- source-stats:start -->
📏 **8,843 source lines of code** · **Languages:** Java, JavaScript, CSS, HTML, XML, Dockerfile, YAML.

<details>
<summary>Exact source lines by language</summary>

| Language | Source lines |
| --- | ---: |
| Java | 3,925 |
| JavaScript | 3,474 |
| CSS | 1,019 |
| HTML | 283 |
| XML | 84 |
| Dockerfile | 39 |
| YAML | 19 |
| **Total** | **8,843** |

</details>

<sub>First-party source + tests; scc 4.1.0; excludes blank/comment, vendor, generated, docs and data Counted 18 Dec 2026.</sub>
<!-- source-stats:end -->

<p align="center"><img src="docs/site/demo.gif" width="840" alt="Sobek II — 30-second recorded demonstration"></p>

30-second browser chart and close-price comparison using the repository’s 48 sample EURUSD bars. This does not run the Java backtester or place trades.
<!-- project-demo:end -->

## 📚 Contents

- [✨ What it does](#-what-it-does)
- [🚀 Quick start](#-quick-start)
- [🖼️ The web app](#️-the-web-app)
- [🐳 Docker](#-docker)
- [📊 Example report](#-example-report)
- [⚙️ Configuration](#️-configuration)
- [📁 Price data format](#-price-data-format)
- [🖥️ Command line](#️-command-line)
- [🧮 How results are calculated](#-how-results-are-calculated)
- [🏗️ How it's built](#️-how-its-built)
- [🧪 Tests](#-tests)
- [🆕 What's new in 2.0](#-whats-new-in-20)
- [🛠️ Troubleshooting](#️-troubleshooting)
- [🎨 Brand colours](#-brand-colours)
- [🗺️ Ideas for later](#️-ideas-for-later)

---

## ✨ What it does

- 📥 Reads every `*.csv` price file in a folder (MetaTrader-style 5-minute, hourly or any candle size).
- 🧹 Filters the candles by **date range**, **time of day**, **days of the week** and **volume**.
- 🔁 Simulates a **BUY** and a **SELL** for each trade window: **any times you choose** (`09:00-10:00, 14:00-15:30`), one window per day, or back-to-back windows all day.
- 📈 Reports **wins, losses and flat trades** per weekday and in total, for every file, plus a side-by-side summary.
- 🕳️ Detects **gaps in the data** and reports the windows it had to skip, so missing candles never distort the numbers.
- 🖼️ Comes with a **web app**: every setting, live checking, a zoomable **candlestick chart with every trade drawn on it**, a filterable trade ledger, downloads and a **guided tour**.
- 🐳 Runs in **Docker** with one command, no Java needed.
- ⚡ Plain Java with **no runtime dependencies**: one jar under 1 MB, web app included, that starts instantly.

---

## 🚀 Quick start

### 🐳 The quickest way: Docker

With [Docker](https://www.docker.com/products/docker-desktop/) installed, run this in the project folder:

```powershell
docker compose up --build
```

Then open **http://localhost:8080**. That's it: no Java or Maven needed. See [🐳 Docker](#-docker) for more.

### ☕ Or with Java

#### 1️⃣ Install Java 27

Any JDK 27 works, for example [Eclipse Temurin](https://adoptium.net/):

```powershell
winget install EclipseAdoptium.Temurin.27.JDK
```

You do **not** need to install Maven: the included Maven Wrapper (`mvnw`) downloads the right version the first time it runs.

#### 2️⃣ Build

```powershell
.\mvnw.cmd package
```

```bash
./mvnw package          # macOS / Linux / Git Bash
```

This compiles the code, runs all the tests and creates `target/sobek-ii.jar`.

#### 3️⃣ Run

From the project folder:

```powershell
java -jar target\sobek-ii.jar
```

By default it reads `configuration.properties` and the `INPUTS/` folder from the current directory. You can point it anywhere:

```powershell
java -jar target\sobek-ii.jar --config my-strategy.properties --input D:\prices\2024
```

> [!TIP]
> Add `--verbose` to see every single trade and every skipped window.

For the web app instead of the text report:

```powershell
java -jar target\sobek-ii.jar --serve
```

---

## 🖼️ The web app

<p align="center">
  <img src="docs/images/web-app.webp" alt="The Sobek II web app: backtest settings on the left; on the right, the result for EURUSD with a 56.0% SELL win rate, a bar splitting the 75 windows into BUY wins, flat and SELL wins, tiles for trades, win rates, flat trades, skipped windows and candles kept, and below them a candlestick chart of 27 and 28 September with each one-hour trade drawn as a line from entry to exit over shaded trade windows, with a volume pane, an overview strip and controls for candle size, zoom and export." width="100%">
</p>

Everything the command line can do, in a browser, in the same engraved-banknote style as the logo.

| | |
|---|---|
| 📥 **Price data** | Tick the files in the server's library, or drop in your own CSV files. Uploads stay in your browser until you run a backtest. |
| ⚙️ **Settings** | Every key of `configuration.properties`, grouped and explained, with its property name shown. **Import** and **Export** read and write real `.properties` files, so the web app and the command line share settings. |
| 🕘 **Trade times** | Choose **when to trade**: list as many windows as you like (`09:00 → 10:00`, `14:00 → 15:30` …), type them in or **drag across the timeline** to draw one. Or let back-to-back windows fill the day, and turn those into an editable list with one click. |
| ✅ **Live checking** | Settings are checked by the engine as you type. Problems appear next to the field they belong to, and the Run button tells you what is missing. |
| 🗓️ **Schedule preview** | A 24-hour timeline shows the session and every trade window before you run anything. Overlapping windows are stacked so you can see each one. |
| 🕯️ **Price chart** | Japanese candlesticks for each instrument, with every trade drawn from its entry to its exit and coloured by the side that won. Zoom, pan, stretch the price scale, switch candle size (5m to 1D, or **Auto**), jump between trades, go full screen and save it as a PNG. See [the chart controls](#️-the-price-chart). |
| 📊 **Results** | A verdict per instrument, a comparison of all instruments, splits by weekday and by time window, skipped windows, and a filterable, paged ledger of every trade. |
| 💾 **Downloads** | The exact text report of the command line (`.txt`), and every trade as a spreadsheet-safe `.csv`. |
| 🧭 **Guided tour** | Press **Tour** at the top of the page for a step-by-step walk through everything: the page dims and blurs, and a glowing spotlight moves from part to part with a card explaining each one. The highlighted part stays usable, so you can try it as you go, and the tour can run a backtest for you to show the results. Leave at any step with <kbd>Esc</kbd> or ×; next time it offers to pick up where you stopped. |
| ♿ **Accessible** | Keyboard friendly (<kbd>Ctrl</kbd> + <kbd>Enter</kbd> runs, <kbd>←</kbd> <kbd>→</kbd> switch tabs), screen-reader labels on every chart, and calmer motion when your system asks for it. |

Start it with `--serve`. It listens on **this computer only** (127.0.0.1) unless you say otherwise:

```powershell
java -jar target\sobek-ii.jar --serve                         # http://localhost:8080
java -jar target\sobek-ii.jar --serve --port 9000             # another port
java -jar target\sobek-ii.jar --serve --input D:\prices       # another price library
java -jar target\sobek-ii.jar --serve --bind 0.0.0.0          # let other computers connect
```

With `--serve`, `--config` is the settings the page starts with and `--input` is the price library it offers.

> [!WARNING]
> The web app has no login. Only use `--bind 0.0.0.0` on a network you trust.

### 🕯️ The price chart

Each instrument's results open with a candlestick chart of the backtest period. Shaded gold bands mark the trade windows; each trade is a line from its entry (○) to its exit (●), green when BUY won and red when SELL won. Candles the filters left out (outside the session, the chosen days or the volume range) stay visible but faded, so you can see what was ignored. The 🎯 button on any row of the trade ledger takes you to that trade on the chart.

| To… | Mouse or touch | Keyboard (click the chart first) |
|---|---|---|
| 🔍 Zoom | <kbd>Ctrl</kbd> + scroll, pinch, or drag the time axis | <kbd>+</kbd> <kbd>−</kbd> |
| ✋ Move | Drag the chart, shift + scroll, or drag the window in the overview strip below | <kbd>←</kbd> <kbd>→</kbd> (with <kbd>Shift</kbd> for bigger steps), <kbd>Home</kbd> <kbd>End</kbd> |
| ↕️ Stretch the price scale | Drag the price axis. Double-click it to fit the prices again | – |
| 🎯 Step through trades | The ‹ › buttons, or hover a trade for its details | <kbd>[</kbd> <kbd>]</kbd> |
| ⤢ See everything | Double-click the chart, or the fit button | <kbd>0</kbd> |

**Auto** picks the finest candle size that still leaves each candle a few pixels wide, so zooming in on a week of 5-minute data gradually shows hourly, then 15-minute, then 5-minute candles. Pick a size yourself to keep it fixed. Files with more than 50,000 candles in the period are sent to the browser as larger candles to keep the page fast.

### 🔌 JSON API

The page talks to a small JSON API that you can script against too:

| Method | Path | What it does |
|---|---|---|
| `GET` | `/api/health` | `{"status":"ok"}` when the server is up |
| `GET` | `/api/info` | Version, Java version, request size limit, setting names |
| `GET` | `/api/library` | The price files on the server, with sizes and date ranges |
| `GET` | `/api/defaults` | The settings from the server's configuration file |
| `POST` | `/api/settings/import` | Reads a `.properties` file sent as plain text |
| `POST` | `/api/validate` | Checks settings and returns problems and the trade windows |
| `POST` | `/api/backtest` | Runs a backtest and returns every number, trade and the text report. Add `"chart": true` for the candles too |

```powershell
$body = @{ config = @{ consecutiveTradesWithInterval = "01:00" }; library = @("EURUSD.m5.csv") } | ConvertTo-Json
$result = Invoke-RestMethod http://localhost:8080/api/backtest -Method Post -ContentType application/json -Body $body
$result.files | Select-Object name, tradeCount, @{ n = "buyWinRate"; e = { $_.buy.winRate } }, @{ n = "sellWinRate"; e = { $_.sell.winRate } }
```

```bash
curl -s http://localhost:8080/api/backtest -H 'Content-Type: application/json' \
  -d '{"config":{"consecutiveTradesWithInterval":"01:00"},"library":["EURUSD.m5.csv"]}'
```

Settings you leave out use their defaults, not the server's configuration file.

Each trade comes with its prices as text (`entry`, `exit`, rounded as in the report) and as numbers (`entryPrice`, `exitPrice`). With `"chart": true` each file also gets a `chart` object: `timeframe` (candle size in minutes), `sourceTimeframe`, `decimals` and `candles`, one array per candle: `[minutes since 1970-01-01, open, high, low, close, volume, kept]`, where `kept` is `1` when the filters kept the candle.

Invalid settings return `422` with the list of problems. Requests are limited to 64 MB.

---

## 🐳 Docker

The image builds the jar, **runs all the tests**, and ships it on a Java runtime trimmed to the two modules the app uses. The result is a ~150 MB image that runs as a non-root user.

### ▶️ Run the web app

```powershell
docker compose up --build        # add -d to run it in the background
```

Open **http://localhost:8080**. Your project's `INPUTS/` folder and `configuration.properties` are mounted read-only, so edit them as usual: new price files appear when you reload the page, and changed settings after `docker compose restart`.

Port 8080 already taken? Pick another one:

```powershell
$env:SOBEK_PORT=8091; docker compose up --build
```

```bash
SOBEK_PORT=8091 docker compose up --build    # macOS / Linux / Git Bash
```

### 🖨️ Use the command line in Docker

Any arguments replace the web app with the command-line report:

```powershell
docker build -t sobek-ii .
docker run --rm sobek-ii --verbose
docker run --rm -v "${PWD}\INPUTS:/app/INPUTS:ro" -v "${PWD}\my.properties:/app/my.properties:ro" sobek-ii --config my.properties
```

The image contains the two sample files and the sample settings, so it also works without any mounts.

### 🛡️ How the container is locked down

- 👤 Runs as an unprivileged user, never as root.
- 🔒 `compose.yaml` makes the file system read-only, drops all Linux capabilities, blocks privilege escalation and caps memory at 1 GB.
- 🏠 The port is published on 127.0.0.1 only. Remove `127.0.0.1:` from `compose.yaml` to share the app on your network.
- ❤️ A built-in health check calls `/api/health` every 30 seconds, so `docker compose ps` shows `healthy`.
- 🧾 The page sends strict security headers (a content security policy with no inline scripts, no framing, no sniffing).

---

## 📊 Example report

This is the real output for the two sample files in `INPUTS/` with the included configuration (hourly back-to-back trades, Mon–Fri, 25–29 Sep 2017):

```text
Sobek II - forex time-window backtest
==============================================================================
Config  : C:\...\Sobek_II\configuration.properties
Input   : C:\...\Sobek_II\INPUTS (2 CSV files)
Filters : dates 2017.09.25 to 2017.09.29, times 08:00-23:59, Mon Tue Wed Thu Fri, any volume
Trades  : back-to-back 01:00 windows from 08:00 to 23:59 (15 per day)

== EURUSD.m5.csv =============================================================
Bars: 2048 read, 960 after filters | Trades: 75 | Skipped windows: 0

  Day         Trades    BUY    win%   SELL    win%   Flat
  Monday          15      4   26.7%     10   66.7%      1
  Tuesday         15      5   33.3%     10   66.7%      0
  Wednesday       15      7   46.7%      8   53.3%      0
  Thursday        15      8   53.3%      7   46.7%      0
  Friday          15      8   53.3%      7   46.7%      0
  --------------------------------------------------------
  All days        75     32   42.7%     42   56.0%      1

== Summary ===================================================================
  File                      Trades   BUY win%  SELL win%  Skipped
  CHFJPY.m5.csv                 75      54.7%      45.3%        0
  EURUSD.m5.csv                 75      42.7%      56.0%        0
```

With `--verbose` you also get one line per trade:

```text
  Date       Day Window                Entry         Exit Move  BUY  SELL
  2017.09.25 Mon 09:00 -> 10:00      1.19271      1.19067 down  LOSS WIN
  2017.09.27 Wed 09:00 -> 10:00      1.17720      1.17553 down  LOSS WIN

! 2017.09.26 Tue 09:00 -> 10:00 skipped: no bar at 10:00
```

---

## ⚙️ Configuration

All settings live in [`configuration.properties`](configuration.properties). Every key is optional **except the ones that define the trades**. Blank values count as "not set".

### 🎛️ All keys

| Key | Format | Default | What it does |
|---|---|---|---|
| `filterDate_start` | `yyyy.MM.dd` | no limit | 📅 First date included |
| `filterDate_stop` | `yyyy.MM.dd` | no limit | 📅 Last date included |
| `filterTime_start` | `HH:mm` | `00:00` | 🕗 Earliest candle time included. Also where interval mode starts |
| `filterTime_stop` | `HH:mm` | `23:59` | 🕚 Latest candle time included (`24:00` is read as `23:59`) |
| `filterDays_specific` | list of days | all 7 days | 📆 e.g. `monday,tuesday` or `mon,tue,FRI` (any case) |
| `filterVolume_min` | whole number | `0` | 📉 Minimum candle volume |
| `filterVolume_max` | whole number | `0` | 📈 Maximum candle volume. `0` means no upper limit |
| `tradeWindows` | `HH:mm-HH:mm, …` | – | 🕘 **Chosen windows:** every window to trade each day |
| `tradeOpenedAtTime` | `HH:mm` | – | 🟢 **Single window:** entry time |
| `tradeClosedAtTime` | `HH:mm` | – | 🔴 **Single window:** exit time |
| `consecutiveTradesWithInterval` | `HH:mm` or `none` | `none` | 🔁 Turns on **interval mode** with this window length |
| `closePriceDecimalPlaces` | `0`–`10` | `5` | 🔢 Decimals used when printing prices |

All ranges include both ends. Overnight time ranges (for example 22:00–02:00) are not supported.

### 🎯 Three ways to define trades

**🕘 Chosen windows**: trade at the times you pick, as many as you like.

```properties
tradeWindows=09:00-10:00, 11:00-12:00, 14:00-15:30
```

Each day it trades every window: it enters at the close of the first candle and exits at the close of the second candle, on the same day. Windows may overlap, and their order does not matter: they are traded in time order. `09:00->10:00` and `09:00–10:00` are accepted too. Every window must lie inside the time filter, and each is checked on its own, so a problem names the window:

```text
  - tradeWindows: window 2 (11:00-10:00) must open before it closes; overnight windows are not supported
```

**🟢 Single window**: one trade per day, the original way to set it.

```properties
consecutiveTradesWithInterval=none
tradeOpenedAtTime=09:00
tradeClosedAtTime=10:00
```

Each day it enters at the close of the 09:00 candle and exits at the close of the 10:00 candle on the **same day**. Both times must lie inside the time filter. This is the same as `tradeWindows=09:00-10:00`; if both are set, `tradeWindows` wins and you get a warning.

**🔁 Interval mode**: back-to-back trades all day.

```properties
filterTime_start=08:00
filterTime_stop=23:59
consecutiveTradesWithInterval=01:00
```

Windows start at `filterTime_start` and continue as long as a whole window fits before `filterTime_stop`:

<p align="center">
  <img src="docs/images/interval-mode.svg" alt="Interval mode: with a 01:00 interval and a time filter of 08:00 to 23:59, there are 15 back-to-back one-hour trades from 08:00 to 23:00. The last 59 minutes are too short for another window." width="100%">
</p>

`tradeWindows`, `tradeOpenedAtTime` and `tradeClosedAtTime` are ignored in this mode. Use `none`, `0`, `false`, `off` or `00:00` to switch it off.

In short: an interval, when set, wins; otherwise `tradeWindows`; otherwise `tradeOpenedAtTime` and `tradeClosedAtTime`.

> [!IMPORTANT]
> Choose an interval that is a multiple of your candle size. `00:05` makes no sense for hourly data, because there are no candles at 08:05.

### 🛡️ Validation

Sobek II checks the whole file before it touches any data and lists **every** problem at once:

```text
Configuration error (bad.properties):
  - filterDays_specific contains 'funday', which is not a day of the week (use e.g. monday or mon)
  - tradeOpenedAtTime (07:00) is outside the time filter 08:00-17:00, so no bar at that time is kept
```

Misspelled keys get a warning instead of being silently ignored, e.g. `Warning: unknown configuration key 'filterDate_strat'`.

---

## 📁 Price data format

One candle per line, no header row. This is the format MetaTrader 4 uses when you export history:

```text
2017.09.25,08:00,1.19329,1.19347,1.19323,1.19327,512
   date    time    open    high     low    close  volume
```

- ✅ Windows (`\r\n`), Unix (`\n`) and old Mac (`\r`) line endings all work.
- ✅ Blank lines and a UTF-8 byte-order mark are ignored.
- ✅ Prices keep their exact precision. They are never converted to floating point.
- ❌ A malformed line or a repeated timestamp stops **that file** with a precise message, e.g. `EURUSD.m5.csv line 812: invalid close price: "1.1x"`. The other files are still processed.

Only files ending in `.csv` (any case) are read, so stray files like `Thumbs.db` are ignored.

---

## 🖥️ Command line

```text
Usage: java -jar sobek-ii.jar [options]
       java -jar sobek-ii.jar --serve [--port <number>] [--bind <address>] [options]

  -c, --config <file>    configuration file (default: ./configuration.properties)
                         with --serve: the settings the web app starts with
  -i, --input <folder>   folder holding the CSV price files (default: ./INPUTS)
                         with --serve: the price library the web app offers
  -v, --verbose          also list every trade and every skipped window
  -s, --serve            start the web app at http://localhost:8080
  -p, --port <number>    web app port (default: 8080)
  -b, --bind <address>   network address the web app listens on (default:
                         127.0.0.1, this computer only; 0.0.0.0 allows others)
  -h, --help             show this help and exit
```

`--config=file` and `--input=folder` work too.

| Exit code | Meaning |
|:---:|---|
| `0` ✅ | Everything was processed |
| `1` ⚠️ | At least one price file had bad data (the others were still reported) |
| `2` ❌ | Bad options, invalid configuration, no CSV files found, or the web app could not start |

---

## 🧮 How results are calculated

| Step | Rule |
|---|---|
| 🎫 Entry | Close price of the candle at the window's **opening** time |
| 🏁 Exit | Close price of the candle at the window's **closing** time, on the **same date** |
| 🟢 BUY wins | Exit close is **higher** than entry close |
| 🔴 SELL wins | Exit close is **lower** than entry close |
| ⚪ Flat | Exit close **equals** entry close. Counted separately, never as a win or a loss |
| 📐 Win % | `wins ÷ all trades × 100`, so flat trades count as "not a win" |
| 🕳️ Gaps | If either candle is missing, that window is **skipped and reported**, never paired with another day |

> [!NOTE]
> This measures **direction only**: how often the price moved your way. It does not model spread, commission, slippage, position size or profit in pips.

---

## 🏗️ How it's built

<p align="center">
  <img src="docs/images/pipeline.svg" alt="How Sobek II works: price files go through CsvPriceReader, BarFilters, TradePlanner and ReportPrinter to produce the report. BacktestConfig validates the configuration file and supplies its settings to BarFilters and TradePlanner." width="100%">
</p>

```text
src/main/java/com/brianlukonsolo/
├── Application.java          🚪 command line, exit codes
├── Backtester.java           🔗 read → filter → plan for one file
├── config/
│   ├── BacktestConfig.java   ⚙️ parses + validates the properties file
│   └── ConfigException.java
├── data/
│   ├── PriceBar.java         🕯️ one candle (record, exact BigDecimal prices)
│   ├── CsvPriceReader.java   📥 tolerant of line endings, strict about content
│   └── PriceDataException.java
├── filter/
│   └── BarFilters.java       🧹 date / time / day / volume predicates
├── trade/
│   ├── TradeSchedule.java    🗓️ Fixed, Custom or Interval (sealed interface)
│   ├── TradePlanner.java     🎯 matches candles by date + time
│   └── Trade, TradeWindow, MissedWindow, TradePlan, Side, Outcome
├── report/
│   ├── SideStats.java        🧮 wins / losses / flats
│   ├── BacktestResult.java   📦 everything about one file
│   └── ReportPrinter.java    🖨️ the text report
└── web/
    ├── WebServer.java        🌐 the JDK's built-in HTTP server, security headers, static files
    ├── BacktestApi.java      🔌 the JSON API, free of any HTTP code
    ├── PriceChart.java       🕯️ the candles for the chart, combined when there are too many
    ├── PriceLibrary.java     📚 the price files the server offers
    ├── Json.java             🔤 a small, strict JSON reader and writer
    └── HealthCheck.java      ❤️ the Docker health check

src/main/resources/web/       🖼️ the web app: plain HTML, CSS and JavaScript modules, no build step
```

The web server is the one built into the JDK, so the app still has **no runtime dependencies**. The page uses no frameworks and no fonts or scripts from the internet: it works offline.

It uses modern Java: records, a sealed interface with pattern-matching `switch`, unnamed variables (`_`), sequenced collections and Markdown doc comments (`///`).

---

## 🧪 Tests

```powershell
.\mvnw.cmd test
```

**150 tests** in JUnit 6 cover:

- 🔬 every class on its own (parsing, filters, schedules, outcomes, statistics),
- 🐞 one regression test per bug fixed in 2.0 (look for `Regression:` in the test comments),
- 🧾 end-to-end runs on the real sample files. Their expected numbers were **calculated independently** from the raw CSV text, not copied from this program's output,
- 🖥️ the command line itself: options, exit codes, error and warning messages,
- 🌐 the web server over real HTTP: every API answer and error code, security headers, caching, compression, size limits and path traversal attempts.

---

## 🆕 What's new in 2.0

Version 2.0 is a rewrite of the 2017 version.

### 🧱 Stack

| | 1.x | 2.0 |
|---|---|---|
| ☕ Java | 8 | **27** |
| 🧩 Framework | Spring Boot 1.5 + Apache Camel 2.18 | **none** (plain Java) |
| 📦 Jar size | ~12.5 MB | **< 1 MB**, web app included |
| ⏱️ Run time | ~8 s (fixed 5-second sleep) | **< 0.5 s** |
| 🧪 Tests | 13, mostly "is not null" | **150**, with checked numbers |
| 🖼️ Interface | log output only | **web app** with a candlestick chart + text report |
| 🐳 Docker | – | **yes**, tested during the image build |

**Why drop Camel?** Camel is great for connecting systems: queues, APIs, many file formats. Here it only read files from one folder and passed them through seven steps in a row. Plain Java does that in a few lines. It is also easier to read and debug, and runs on the newest Java (Camel 4.22 officially supports up to Java 25). Spring Boot went for the same reason.

### 🐞 Bugs fixed

1. 🔀 **Trades could pair different days.** One missing candle shifted every later trade, e.g. Tuesday 09:00 → Wednesday 09:00, without any warning. Trades are now matched by date and time, and gaps are reported.
2. 🔁 **Interval mode repeated and dropped results.** Every day was evaluated 5 times, nothing was totalled, and trades ran every *other* hour (08→09, 10→11…). Windows are now truly back-to-back, counted once, and totalled.
3. ↩️ **Unix line endings broke parsing.** Any line ending now works.
4. 📂 **It only ran from the repo root on Windows.** Paths are now configurable and work on any OS.
5. 💥 **A weekend day or empty date range crashed** with `IndexOutOfBoundsException`. Now it simply produces no trades.
6. ☕ **It needed Java 8.** It now targets Java 27.
7. ⏳ **The app lived for a fixed 5 seconds** and retried a bad file every half-second. It now processes everything and exits with a meaningful code.
8. 🏷️ **The BUY and SELL result flags shared one name.** That code is gone.
9. 🕳️ **Missing settings caused `NullPointerException`s.** The configuration is validated up front.

### ⚠️ Behaviour changes to be aware of

- 📍 `configuration.properties` moved from `src/main/resources/` to the project root, so you can edit it without rebuilding.
- 🔁 Interval mode now trades **every** window (15 per day for 08:00–23:59 hourly, not 8), so totals differ from 1.x.
- ⚪ Unchanged prices are reported as **flat** instead of a loss for both BUY and SELL.
- 📉 `filterVolume_min` now applies even when `filterVolume_max=0`.
- 🧾 Output is a compact table instead of thousands of log lines.

---

## 🛠️ Troubleshooting

| Message | Fix |
|---|---|
| `release version 27 not supported` | Maven is running on an older JDK. Point `JAVA_HOME` at JDK 27. |
| `UnsupportedClassVersionError ... class file version 71.0` | You ran the jar with an older `java`. Use JDK 27's `java`. |
| `configuration file not found` | Run from the project folder, or pass `--config <file>`. |
| `no .csv files found in ...` | Check the `--input` folder, and that the files end in `.csv`. |
| `... line N: ...` | That line of the CSV is malformed. Fix or remove it. The message says exactly what is wrong. |
| `cannot start the web app on 127.0.0.1:8080` | Another program uses the port. Add `--port 9000`, or in Docker set `SOBEK_PORT`. |
| `failed to bind port 127.0.0.1:8080` in Docker | Same: the port is taken. Set `SOBEK_PORT` (see [🐳 Docker](#-docker)). |
| `WARNING: sun.misc.Unsafe ...` during the build | Comes from Maven's own libraries on new JDKs. Harmless, and not from this project. |

> [!TIP]
> Prefer a long-term-support Java? Change `<maven.compiler.release>27</maven.compiler.release>` in `pom.xml` to `25`. The code uses nothing newer than Java 25.

---

## 🎨 Brand colours

The logo and all the diagrams share one look: an engraved banknote on parchment. These colours are sampled from the logo. Use them, with a serif font such as Georgia, for any new diagram or image so it matches.

| Colour | Hex | Used for |
|---|---|---|
| 📜 Parchment | `#FAE3B8` | Backgrounds |
| 🌲 Banknote green | `#183913` | Text, lines, arrows |
| 🌿 Engraving green | `#274E25` | Borders, filled shapes |
| 🟥 Seal red | `#820F09` | The "II", outputs, warnings |
| 🪙 Gold | `#B68D3D` | Fine trim, highlights |
| 🕯️ Candle green / red | `#327634` / `#820F09` | Rising / falling candles |

The web app uses the same palette. Its charts use a slightly lighter pair, **BUY `#358A57`** and **SELL `#952617`**, checked to stay distinguishable for colour-blind readers, and every chart also has labels and a table, so colour is never the only clue.

The images live in [`docs/images/`](docs/images/). The diagrams are plain SVG files, so you can edit them in any text editor.

---

## 🗺️ Ideas for later

- 💰 Profit in pips, with per-instrument pip sizes and a configurable spread
- 🔐 Optional sign-in for running the web app on a shared network
- 🗂️ Saved strategies in the web app
- 🌙 Overnight windows (e.g. 22:00 → 02:00)
- 🤖 A GitHub Actions workflow running `./mvnw verify` and the Docker build on every push

---

<p align="center">Made with ☕ and 🐊 by Brian Lukonsolo</p>

## GitHub Pages

The [public project page](https://brianlukonsolo.github.io/Sobek_II/) introduces the Java project and includes a local JavaScript CSV/chart preview. It uses 48 original rows from `INPUTS/EURUSD.m5.csv`; it does not run the Java engine or place trades. Pages publishes automatically from `main` → `/docs`. Edit `docs/index.html` and `docs/site/` to update the static site.
