package com.brianlukonsolo.web;

import com.brianlukonsolo.Backtester;
import com.brianlukonsolo.config.BacktestConfig;
import com.brianlukonsolo.config.ConfigException;
import com.brianlukonsolo.data.CsvPriceReader;
import com.brianlukonsolo.data.PriceBar;
import com.brianlukonsolo.data.PriceDataException;
import com.brianlukonsolo.report.BacktestResult;
import com.brianlukonsolo.report.ReportPrinter;
import com.brianlukonsolo.report.SideStats;
import com.brianlukonsolo.trade.MissedWindow;
import com.brianlukonsolo.trade.Side;
import com.brianlukonsolo.trade.Trade;
import com.brianlukonsolo.trade.TradeSchedule;
import com.brianlukonsolo.trade.TradeWindow;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.Reader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/// What the web app can ask for, as plain request and response maps (see [Json]).
///
/// Every answer reuses the command-line pieces, [BacktestConfig] for validation,
/// [Backtester] for the numbers and [ReportPrinter] for the text report, so the web
/// app and the command line can never disagree.
final class BacktestApi {

    /// Settings the web app starts with when there is no configuration file.
    static final Map<String, String> BUILT_IN_DEFAULTS = Collections.unmodifiableMap(orderedMap(
            BacktestConfig.FILTER_DATE_START, "",
            BacktestConfig.FILTER_DATE_STOP, "",
            BacktestConfig.FILTER_TIME_START, "08:00",
            BacktestConfig.FILTER_TIME_STOP, "23:59",
            BacktestConfig.FILTER_DAYS, "monday,tuesday,wednesday,thursday,friday",
            BacktestConfig.FILTER_VOLUME_MIN, "0",
            BacktestConfig.FILTER_VOLUME_MAX, "0",
            BacktestConfig.TRADE_WINDOWS, "",
            BacktestConfig.TRADE_OPEN_TIME, "09:00",
            BacktestConfig.TRADE_CLOSE_TIME, "10:00",
            BacktestConfig.TRADE_INTERVAL, "01:00",
            BacktestConfig.PRICE_DECIMALS, "5"));

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu.MM.dd");
    private static final int MAX_FILE_NAME = 200;

    private final PriceLibrary library;
    private final Path configFile;
    private final long maxRequestBytes;

    /// @param library         the server-side price files
    /// @param configFile      settings to start with; may not exist
    /// @param maxRequestBytes largest request body the server accepts (reported to the app)
    BacktestApi(PriceLibrary library, Path configFile, long maxRequestBytes) {
        this.library = Objects.requireNonNull(library, "library");
        this.configFile = Objects.requireNonNull(configFile, "configFile").toAbsolutePath().normalize();
        this.maxRequestBytes = maxRequestBytes;
    }

    // --- read-only endpoints ------------------------------------------------

    /// Name, version and limits.
    Map<String, Object> info() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("name", "Sobek II");
        info.put("version", version());
        info.put("java", Runtime.version().toString());
        info.put("maxRequestBytes", maxRequestBytes);
        info.put("configKeys", BacktestConfig.KEYS);
        return info;
    }

    /// The price files on the server.
    Map<String, Object> library() {
        List<Map<String, Object>> files = new ArrayList<>();
        for (PriceLibrary.Entry entry : library.list()) {
            Map<String, Object> file = new LinkedHashMap<>();
            file.put("name", entry.name());
            file.put("size", entry.size());
            file.put("modified", entry.modified() == null ? null : entry.modified().toString());
            file.put("firstDate", entry.firstDate());
            file.put("lastDate", entry.lastDate());
            files.add(file);
        }
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("folder", library.folder().toString());
        answer.put("available", library.available());
        answer.put("files", files);
        return answer;
    }

    /// The settings the web app starts with: the configuration file if there is one,
    /// otherwise [#BUILT_IN_DEFAULTS]. Values are returned as written, even if invalid,
    /// so the app shows the file exactly and explains any problem.
    Map<String, Object> defaults() {
        if (!Files.isRegularFile(configFile)) {
            return settingsAnswer("built-in", null, new LinkedHashMap<>(BUILT_IN_DEFAULTS), List.of());
        }
        try (Reader reader = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
            Properties properties = new Properties();
            properties.load(reader);
            return settingsAnswer("file", configFile.toString(), valuesOf(properties), unknownKeyWarnings(properties));
        } catch (IOException | IllegalArgumentException e) {
            throw new ApiException(500, "cannot read configuration file " + configFile + " (" + e.getMessage() + ")");
        }
    }

    /// Reads the text of a `.properties` file exactly as the command line would.
    Map<String, Object> importSettings(String propertiesText) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(propertiesText));
        } catch (IOException | IllegalArgumentException e) {
            throw new ApiException(400, "this is not a readable .properties file (" + e.getMessage() + ")");
        }
        return settingsAnswer("import", null, valuesOf(properties), unknownKeyWarnings(properties));
    }

    // --- validation and backtests ------------------------------------------

    /// Checks settings without running anything. Always answers; `valid` says whether
    /// a backtest would accept them, and `problems` lists everything to fix.
    Map<String, Object> validate(Map<String, Object> request) {
        Properties properties = settings(request);
        List<String> warnings = new ArrayList<>();
        Map<String, Object> answer = new LinkedHashMap<>();
        try {
            BacktestConfig config = BacktestConfig.fromProperties(properties, warnings);
            answer.put("valid", true);
            answer.put("problems", List.of());
            answer.put("warnings", warnings);
            answer.putAll(describe(config));
        } catch (ConfigException e) {
            answer.put("valid", false);
            answer.put("problems", problems(e));
            answer.put("warnings", warnings);
        }
        return answer;
    }

    /// Backtests the chosen library files and uploaded files.
    ///
    /// Request: `{"config": {key: value}, "library": [name], "uploads": [{"name", "content"}],
    /// "verbose": bool, "chart": bool}`. A file with bad data is reported on its own; the rest
    /// still run. With `chart`, each file also carries the candles of the period (see [PriceChart]).
    ///
    /// @throws ApiException 422 with every problem if the settings are invalid, or 400
    ///                      if no file was chosen or a library file does not exist
    Map<String, Object> backtest(Map<String, Object> request) {
        List<String> warnings = new ArrayList<>();
        BacktestConfig config;
        try {
            config = BacktestConfig.fromProperties(settings(request), warnings);
        } catch (ConfigException e) {
            throw new ApiException(422, "the settings need attention before a backtest can run", problems(e));
        }

        List<Source> sources = sources(request);
        boolean verbose = Boolean.TRUE.equals(request.get("verbose"));
        boolean chart = Boolean.TRUE.equals(request.get("chart"));

        ByteArrayOutputStream reportBytes = new ByteArrayOutputStream();
        PrintStream reportOut = new PrintStream(reportBytes, true, StandardCharsets.UTF_8);
        ReportPrinter report = new ReportPrinter(reportOut, config, verbose);
        report.printHeader("settings from the Sobek II web app", describeInputs(sources), sources.size());
        warnings.forEach(warning -> reportOut.println("Warning: " + warning));

        Backtester backtester = new Backtester(config);
        CsvPriceReader reader = new CsvPriceReader();
        List<BacktestResult> results = new ArrayList<>();
        List<Map<String, Object>> files = new ArrayList<>();
        for (Source source : sources) {
            try {
                List<PriceBar> bars = source.path() != null
                        ? reader.read(source.path())
                        : reader.parse(source.name(), source.content().lines().toList());
                BacktestResult result = backtester.run(source.name(), bars);
                report.printResult(result);
                results.add(result);
                Map<String, Object> file = fileResult(source, result, config.priceDecimals());
                if (chart) {
                    file.put("chart", PriceChart.of(bars, config, PriceChart.MAX_CANDLES));
                }
                files.add(file);
            } catch (PriceDataException e) {
                reportOut.println("Error: " + e.getMessage() + " -> file skipped");
                reportOut.println();
                Map<String, Object> failed = new LinkedHashMap<>();
                failed.put("name", source.name());
                failed.put("source", source.kind());
                failed.put("status", "error");
                failed.put("error", e.getMessage());
                files.add(failed);
            }
        }
        report.printSummary(results);

        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("status", results.size() == sources.size() ? "ok" : results.isEmpty() ? "failed" : "partial");
        answer.put("warnings", warnings);
        answer.putAll(describe(config));
        answer.put("priceDecimals", config.priceDecimals());
        answer.put("files", files);
        answer.put("report", reportBytes.toString(StandardCharsets.UTF_8));
        return answer;
    }

    // --- request parsing ----------------------------------------------------

    /// One price file to test: from the library (`path`) or uploaded (`content`).
    private record Source(String name, String kind, Path path, String content) {
    }

    private static Properties settings(Map<String, Object> request) {
        Object config = request.get("config");
        if (config == null) {
            return new Properties();
        }
        if (!(config instanceof Map<?, ?> values)) {
            throw new ApiException(400, "'config' must be an object of setting names and values");
        }
        Properties properties = new Properties();
        values.forEach((key, value) -> {
            switch (value) {
                case null -> { }
                case String text -> properties.setProperty(String.valueOf(key), text);
                case BigDecimal number -> properties.setProperty(String.valueOf(key), number.toPlainString());
                case Boolean flag -> properties.setProperty(String.valueOf(key), flag.toString());
                default -> throw new ApiException(400, "setting '" + key + "' must be text");
            }
        });
        return properties;
    }

    private List<Source> sources(Map<String, Object> request) {
        List<Source> sources = new ArrayList<>();
        for (Object name : list(request, "library")) {
            if (!(name instanceof String fileName)) {
                throw new ApiException(400, "'library' must list file names");
            }
            sources.add(new Source(fileName, "library", library.resolve(fileName), null));
        }
        for (Object upload : list(request, "uploads")) {
            if (!(upload instanceof Map<?, ?> file)
                    || !(file.get("name") instanceof String name)
                    || !(file.get("content") instanceof String content)) {
                throw new ApiException(400, "each upload needs a 'name' and a 'content'");
            }
            sources.add(new Source(cleanFileName(name), "upload", null, content));
        }
        if (sources.isEmpty()) {
            throw new ApiException(400, "choose at least one price file from the library or upload one");
        }
        // Same order as the command line: by file name. The sort is stable, so ties keep request order.
        sources.sort(Comparator.comparing(Source::name));
        return sources;
    }

    private static List<?> list(Map<String, Object> request, String key) {
        Object value = request.get(key);
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> items)) {
            throw new ApiException(400, "'" + key + "' must be a list");
        }
        return items;
    }

    /// The last path segment of an uploaded file's name, trimmed to a sensible length.
    static String cleanFileName(String name) {
        String base = name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1).strip();
        base = base.codePoints().filter(c -> !Character.isISOControl(c))
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
        if (base.isEmpty()) {
            return "upload.csv";
        }
        return base.length() > MAX_FILE_NAME ? base.substring(0, MAX_FILE_NAME) : base;
    }

    private String describeInputs(List<Source> sources) {
        long fromLibrary = sources.stream().filter(source -> source.path() != null).count();
        long uploaded = sources.size() - fromLibrary;
        if (uploaded == 0) {
            return library.folder().toString();
        }
        return fromLibrary == 0 ? "uploaded in the web app" : library.folder() + " and uploads";
    }

    // --- response building --------------------------------------------------

    private static Map<String, Object> describe(BacktestConfig config) {
        List<Map<String, Object>> windows = new ArrayList<>();
        for (TradeWindow window : config.schedule().windows()) {
            windows.add(orderedMap("open", window.open().toString(), "close", window.close().toString()));
        }
        Map<String, Object> schedule = new LinkedHashMap<>();
        switch (config.schedule()) {
            case TradeSchedule.Fixed _ -> schedule.put("mode", "fixed");
            case TradeSchedule.Custom _ -> schedule.put("mode", "windows");
            case TradeSchedule.Interval interval -> {
                schedule.put("mode", "interval");
                schedule.put("interval", ReportPrinter.hoursAndMinutes(interval.length()));
            }
        }
        schedule.put("description", ReportPrinter.describeSchedule(config.schedule()));
        schedule.put("perDay", windows.size());
        schedule.put("windows", windows);

        Map<String, Object> described = new LinkedHashMap<>();
        described.put("filters", ReportPrinter.describeFilters(config));
        described.put("schedule", schedule);
        return described;
    }

    private static Map<String, Object> fileResult(Source source, BacktestResult result, int decimals) {
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("name", source.name());
        file.put("source", source.kind());
        file.put("status", "ok");
        file.put("barsRead", result.barsRead());
        file.put("barsAfterFilters", result.barsAfterFilters());
        file.put("tradeCount", result.trades().size());
        file.put("skippedCount", result.plan().missed().size());
        file.put("firstDate", result.trades().isEmpty() ? null : DATE.format(result.trades().getFirst().date()));
        file.put("lastDate", result.trades().isEmpty() ? null : DATE.format(result.trades().getLast().date()));
        file.put("buy", stats(result.stats(Side.BUY)));
        file.put("sell", stats(result.stats(Side.SELL)));

        List<Map<String, Object>> days = new ArrayList<>();
        result.tradesByDay().forEach((day, trades) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("day", day.name());
            row.put("label", day.getDisplayName(TextStyle.FULL, Locale.ENGLISH));
            row.put("trades", trades.size());
            row.put("buy", stats(SideStats.of(trades, Side.BUY)));
            row.put("sell", stats(SideStats.of(trades, Side.SELL)));
            days.add(row);
        });
        file.put("days", days);

        List<Map<String, Object>> trades = new ArrayList<>(result.trades().size());
        for (Trade trade : result.trades()) {
            BigDecimal entry = trade.entry().close();
            BigDecimal exit = trade.exit().close();
            BigDecimal change = exit.subtract(entry);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", DATE.format(trade.date()));
            row.put("day", shortDay(trade.date()));
            row.put("open", trade.window().open().toString());
            row.put("close", trade.window().close().toString());
            row.put("entry", ReportPrinter.formatPrice(entry, decimals));
            row.put("exit", ReportPrinter.formatPrice(exit, decimals));
            row.put("change", (change.signum() > 0 ? "+" : "") + ReportPrinter.formatPrice(change, decimals));
            row.put("entryPrice", entry);
            row.put("exitPrice", exit);
            row.put("move", switch (trade.outcome(Side.BUY)) {
                case WIN -> "up";
                case LOSS -> "down";
                case FLAT -> "flat";
            });
            row.put("buy", trade.outcome(Side.BUY).name());
            row.put("sell", trade.outcome(Side.SELL).name());
            trades.add(row);
        }
        file.put("trades", trades);

        List<Map<String, Object>> missed = new ArrayList<>();
        for (MissedWindow window : result.plan().missed()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", DATE.format(window.date()));
            row.put("day", shortDay(window.date()));
            row.put("open", window.window().open().toString());
            row.put("close", window.window().close().toString());
            row.put("missing", window.missingTimes().stream().map(Object::toString).toList());
            missed.add(row);
        }
        file.put("missed", missed);
        return file;
    }

    private static Map<String, Object> stats(SideStats stats) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("wins", stats.wins());
        map.put("losses", stats.losses());
        map.put("flats", stats.flats());
        double rate = stats.winRate();
        map.put("winRate", Double.isNaN(rate) ? null : BigDecimal.valueOf(rate).setScale(2, RoundingMode.HALF_UP));
        return map;
    }

    private static List<Map<String, Object>> problems(ConfigException e) {
        List<Map<String, Object>> problems = new ArrayList<>();
        for (String message : e.problems()) {
            String key = BacktestConfig.KEYS.stream().filter(message::startsWith).findFirst().orElse(null);
            problems.add(orderedMap("key", key, "message", message));
        }
        return problems;
    }

    private static Map<String, Object> settingsAnswer(String source, String file, Map<String, String> values,
                                                      List<String> warnings) {
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("source", source);
        answer.put("file", file);
        answer.put("values", values);
        answer.put("warnings", warnings);
        return answer;
    }

    /// Every known key with its stripped value ("" when absent), then any unknown keys.
    private static Map<String, String> valuesOf(Properties properties) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String key : BacktestConfig.KEYS) {
            values.put(key, properties.getProperty(key, "").strip());
        }
        properties.stringPropertyNames().stream().sorted()
                .filter(key -> !values.containsKey(key))
                .forEach(key -> values.put(key, properties.getProperty(key).strip()));
        return values;
    }

    private static List<String> unknownKeyWarnings(Properties properties) {
        List<String> warnings = new ArrayList<>();
        try {
            BacktestConfig.fromProperties(properties, warnings);
        } catch (ConfigException _) {
            // only the warnings matter here; problems are reported when the settings are validated
        }
        return warnings;
    }

    private static String shortDay(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        return day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
    }

    static String version() {
        String version = BacktestApi.class.getPackage().getImplementationVersion();
        return version == null ? "development" : version;
    }

    @SuppressWarnings("unchecked")
    private static <V> Map<String, V> orderedMap(Object... keysAndValues) {
        Map<String, V> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], (V) keysAndValues[i + 1]);
        }
        return map;
    }
}
