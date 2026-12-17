package com.brianlukonsolo.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The web API's logic, called directly. The numbers for the sample data are the same
/// independently computed ones that `BacktesterTest` checks for the command line.
class BacktestApiTest {

    private static final Path SAMPLES = Path.of("INPUTS");
    private static final Path PROJECT_CONFIG = Path.of("configuration.properties");
    private static final String GOOD_CSV = """
            2017.09.25,08:00,1,1,1,1.10000,10
            2017.09.25,09:00,1,1,1,1.10050,10
            2017.09.25,10:00,1,1,1,1.10020,10
            2017.09.25,11:00,1,1,1,1.10020,10
            """;
    private static final Map<String, Object> GOOD_SETTINGS = Map.of(
            "filterTime_start", "08:00",
            "filterTime_stop", "11:00",
            "consecutiveTradesWithInterval", "01:00");

    @TempDir
    Path folder;

    private final BacktestApi api = new BacktestApi(new PriceLibrary(SAMPLES), PROJECT_CONFIG, 1_000_000);

    @Test
    void defaultsAreTheConfigurationFileAsWritten() {
        Map<String, Object> defaults = api.defaults();

        assertEquals("file", defaults.get("source"));
        Map<?, ?> values = (Map<?, ?>) defaults.get("values");
        assertEquals("filterDate_start", values.keySet().iterator().next(), "keys come in README order");
        assertEquals("2017.09.25", values.get("filterDate_start"));
        assertEquals("01:00", values.get("consecutiveTradesWithInterval"));
        assertEquals(List.of(), defaults.get("warnings"));
    }

    @Test
    void builtInDefaultsAreUsedWithoutAFileAndAreValid() {
        BacktestApi withoutFile = new BacktestApi(new PriceLibrary(SAMPLES), folder.resolve("none.properties"), 1);

        Map<String, Object> defaults = withoutFile.defaults();

        assertEquals("built-in", defaults.get("source"));
        assertNull(defaults.get("file"));
        Map<String, Object> request = Map.of("config", defaults.get("values"));
        assertEquals(true, withoutFile.validate(request).get("valid"));
    }

    @Test
    void libraryListsTheSampleFilesWithTheirDates() {
        Map<String, Object> library = api.library();

        assertEquals(true, library.get("available"));
        List<?> files = (List<?>) library.get("files");
        assertEquals(List.of("CHFJPY.m5.csv", "EURUSD.m5.csv"), files.stream().map(f -> ((Map<?, ?>) f).get("name")).toList());
        Map<?, ?> eurusd = (Map<?, ?>) files.get(1);
        assertTrue(((String) eurusd.get("firstDate")).matches("\\d{4}\\.\\d{2}\\.\\d{2}"), eurusd.toString());
        assertTrue(((String) eurusd.get("firstDate")).compareTo((String) eurusd.get("lastDate")) <= 0);
    }

    @Test
    void backtestOfTheLibraryMatchesTheCommandLine() {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("config", api.defaults().get("values"));
        request.put("library", List.of("EURUSD.m5.csv", "CHFJPY.m5.csv"));

        Map<String, Object> answer = api.backtest(request);

        assertEquals("ok", answer.get("status"));
        List<?> files = (List<?>) answer.get("files");
        Map<?, ?> chfjpy = (Map<?, ?>) files.get(0);
        Map<?, ?> eurusd = (Map<?, ?>) files.get(1);
        assertEquals("CHFJPY.m5.csv", chfjpy.get("name"), "sorted by name like the command line");
        assertEquals("library", eurusd.get("source"));
        assertEquals(2048, eurusd.get("barsRead"));
        assertEquals(960, eurusd.get("barsAfterFilters"));
        assertEquals(75, eurusd.get("tradeCount"));
        assertEquals(0, eurusd.get("skippedCount"));
        assertStats(eurusd.get("buy"), 32, 42, 1, "42.67");
        assertStats(eurusd.get("sell"), 42, 32, 1, "56.00");
        assertStats(chfjpy.get("buy"), 41, 34, 0, "54.67");

        List<?> days = (List<?>) eurusd.get("days");
        assertEquals(5, days.size());
        Map<?, ?> monday = (Map<?, ?>) days.getFirst();
        assertEquals("MONDAY", monday.get("day"));
        assertEquals("Monday", monday.get("label"));
        assertStats(monday.get("buy"), 4, 10, 1, "26.67");
        assertEquals(75, ((List<?>) eurusd.get("trades")).size());

        String report = (String) answer.get("report");
        assertTrue(report.contains("== EURUSD.m5.csv"), report);
        assertTrue(report.contains("EURUSD.m5.csv                 75      42.7%      56.0%        0"), report);
        assertTrue(((String) answer.get("filters")).contains("dates 2017.09.25 to 2017.09.29"));
        assertEquals(15, ((Map<?, ?>) answer.get("schedule")).get("perDay"));
    }

    @Test
    void uploadedFilesAreBacktestedTradeByTrade() {
        Map<String, Object> answer = api.backtest(Map.of(
                "config", GOOD_SETTINGS,
                "uploads", List.of(Map.of("name", "C:\\data\\TEST.csv", "content", GOOD_CSV))));

        Map<?, ?> file = (Map<?, ?>) ((List<?>) answer.get("files")).getFirst();
        assertEquals("TEST.csv", file.get("name"));
        assertEquals("upload", file.get("source"));
        List<?> trades = (List<?>) file.get("trades");
        assertEquals(3, trades.size());
        assertEquals(Map.ofEntries(Map.entry("date", "2017.09.25"), Map.entry("day", "Mon"),
                Map.entry("open", "08:00"), Map.entry("close", "09:00"),
                Map.entry("entry", "1.10000"), Map.entry("exit", "1.10050"), Map.entry("change", "+0.00050"),
                Map.entry("entryPrice", new BigDecimal("1.10000")), Map.entry("exitPrice", new BigDecimal("1.10050")),
                Map.entry("move", "up"), Map.entry("buy", "WIN"), Map.entry("sell", "LOSS")), trades.get(0));
        assertEquals("-0.00030", ((Map<?, ?>) trades.get(1)).get("change"));
        assertEquals("down", ((Map<?, ?>) trades.get(1)).get("move"));
        assertEquals("0.00000", ((Map<?, ?>) trades.get(2)).get("change"));
        assertEquals("FLAT", ((Map<?, ?>) trades.get(2)).get("sell"));
        assertEquals("2017.09.25", file.get("firstDate"));
    }

    @Test
    void missingBarsAreListedPerWindow() {
        Map<String, Object> answer = api.backtest(Map.of(
                "config", GOOD_SETTINGS,
                "uploads", List.of(Map.of("name", "GAP.csv",
                        "content", GOOD_CSV.replace("2017.09.25,10:00,1,1,1,1.10020,10\n", "")))));

        Map<?, ?> file = (Map<?, ?>) ((List<?>) answer.get("files")).getFirst();
        assertEquals(1, file.get("tradeCount"));
        assertEquals(List.of(
                Map.of("date", "2017.09.25", "day", "Mon", "open", "09:00", "close", "10:00", "missing", List.of("10:00")),
                Map.of("date", "2017.09.25", "day", "Mon", "open", "10:00", "close", "11:00", "missing", List.of("10:00"))),
                file.get("missed"));
    }

    @Test
    void aBadUploadIsReportedWhileTheOthersStillRun() {
        Map<String, Object> answer = api.backtest(Map.of(
                "config", GOOD_SETTINGS,
                "uploads", List.of(
                        Map.of("name", "B_BAD.csv", "content", "2017.09.25,08:00,1,1,1,1.1,10\nnot,a,bar\n"),
                        Map.of("name", "A_GOOD.csv", "content", GOOD_CSV))));

        assertEquals("partial", answer.get("status"));
        List<?> files = (List<?>) answer.get("files");
        assertEquals("ok", ((Map<?, ?>) files.get(0)).get("status"));
        Map<?, ?> bad = (Map<?, ?>) files.get(1);
        assertEquals("error", bad.get("status"));
        assertTrue(((String) bad.get("error")).startsWith("B_BAD.csv line 2:"), bad.toString());
        assertTrue(((String) answer.get("report")).contains("Error: B_BAD.csv line 2:"), (String) answer.get("report"));
    }

    @Test
    void verboseReportsListEveryTrade() {
        Map<String, Object> answer = api.backtest(Map.of("config", GOOD_SETTINGS, "verbose", true,
                "uploads", List.of(Map.of("name", "TEST.csv", "content", GOOD_CSV))));

        String report = (String) answer.get("report");
        assertTrue(report.contains("2017.09.25 Mon 08:00 -> 09:00      1.10000      1.10050 up    WIN  LOSS"), report);
        assertTrue(report.contains("Config  : settings from the Sobek II web app"), report);
        assertTrue(report.contains("Input   : uploaded in the web app (1 CSV file)"), report);
    }

    @Test
    void invalidSettingsStopTheBacktestWithEveryProblem() {
        Map<String, Object> settings = new LinkedHashMap<>(GOOD_SETTINGS);
        settings.put("filterTime_start", "25:00");
        settings.put("filterDays_specific", "monday,funday");

        ApiException e = assertThrows(ApiException.class, () -> api.backtest(Map.of("config", settings,
                "uploads", List.of(Map.of("name", "TEST.csv", "content", GOOD_CSV)))));

        assertEquals(422, e.status());
        assertEquals(2, e.problems().size(), e.problems().toString());
        assertEquals("filterTime_start", ((Map<?, ?>) e.problems().get(0)).get("key"));
        assertEquals("filterDays_specific", ((Map<?, ?>) e.problems().get(1)).get("key"));
    }

    @Test
    void validationPreviewsTheTradeWindows() {
        Map<String, Object> answer = api.validate(Map.of("config", api.defaults().get("values")));

        assertEquals(true, answer.get("valid"));
        Map<?, ?> schedule = (Map<?, ?>) answer.get("schedule");
        assertEquals("interval", schedule.get("mode"));
        assertEquals("01:00", schedule.get("interval"));
        assertEquals(15, schedule.get("perDay"));
        List<?> windows = (List<?>) schedule.get("windows");
        assertEquals(Map.of("open", "08:00", "close", "09:00"), windows.getFirst());
        assertEquals(Map.of("open", "22:00", "close", "23:00"), windows.getLast());
        assertEquals("back-to-back 01:00 windows from 08:00 to 23:59 (15 per day)", schedule.get("description"));
    }

    @Test
    void validationExplainsProblemsAndWarnings() {
        Map<String, Object> answer = api.validate(Map.of("config", Map.of(
                "filterTime_start", "8 o'clock", "filterDate_strat", "2017.09.25")));

        assertEquals(false, answer.get("valid"));
        List<?> problems = (List<?>) answer.get("problems");
        assertEquals(Map.of("key", "filterTime_start",
                "message", "filterTime_start = '8 o'clock' is not a valid time in HH:mm format"), problems.get(0));
        Map<?, ?> noTrades = (Map<?, ?>) problems.get(1);
        assertNull(noTrades.get("key"), "a problem about several keys has no single key");
        assertTrue(((String) noTrades.get("message")).startsWith("no trades defined"));
        assertEquals(List.of("unknown configuration key 'filterDate_strat' is ignored (check the spelling)"),
                answer.get("warnings"));
    }

    @Test
    void importReadsPropertiesExactlyLikeTheCommandLine() {
        Map<String, Object> answer = api.importSettings("""
                # comment
                ! another comment
                filterTime_start : 07:00
                filterDays_specific = mon,\\
                    tue
                tradeOpenedAtTime=09:00 \s
                colour=green
                """);

        assertEquals("import", answer.get("source"));
        Map<?, ?> values = (Map<?, ?>) answer.get("values");
        assertEquals("07:00", values.get("filterTime_start"));
        assertEquals("mon,tue", values.get("filterDays_specific"));
        assertEquals("09:00", values.get("tradeOpenedAtTime"), "trailing spaces are dropped");
        assertEquals("", values.get("filterDate_start"), "absent keys are blank");
        assertEquals("green", values.get("colour"));
        assertEquals(List.of("unknown configuration key 'colour' is ignored (check the spelling)"), answer.get("warnings"));
    }

    @Test
    void requestsWithoutFilesOrWithUnknownFilesAreRejected() {
        assertEquals(400, assertThrows(ApiException.class,
                () -> api.backtest(Map.of("config", GOOD_SETTINGS))).status());
        ApiException unknown = assertThrows(ApiException.class,
                () -> api.backtest(Map.of("config", GOOD_SETTINGS, "library", List.of("../pom.xml"))));
        assertEquals(400, unknown.status());
        assertTrue(unknown.getMessage().contains("no file called '../pom.xml'"), unknown.getMessage());
    }

    @Test
    void malformedRequestsAreRejected() {
        List<Map<String, Object>> requests = List.of(
                Map.of("config", "filterTime_start=08:00"),
                Map.of("config", Map.of("filterTime_start", List.of("08:00"))),
                Map.of("config", GOOD_SETTINGS, "library", "EURUSD.m5.csv"),
                Map.of("config", GOOD_SETTINGS, "library", List.of(42)),
                Map.of("config", GOOD_SETTINGS, "uploads", List.of(Map.of("name", "x.csv"))));
        for (Map<String, Object> request : requests) {
            assertEquals(400, assertThrows(ApiException.class, () -> api.backtest(request)).status(), request.toString());
        }
    }

    @Test
    void uploadNamesAreReducedToAPlainFileName() {
        assertEquals("EURUSD.csv", BacktestApi.cleanFileName("C:\\Users\\me\\EURUSD.csv"));
        assertEquals("passwd", BacktestApi.cleanFileName("../../etc/passwd"));
        assertEquals("ab.csv", BacktestApi.cleanFileName("a\u0000b\n.csv"));
        assertEquals("upload.csv", BacktestApi.cleanFileName("  "));
        assertEquals(200, BacktestApi.cleanFileName("x".repeat(500)).length());
    }

    @Test
    void infoNamesTheAppAndItsLimits() {
        Map<String, Object> info = api.info();

        assertEquals("Sobek II", info.get("name"));
        assertEquals(1_000_000L, info.get("maxRequestBytes"));
        assertFalse(((String) info.get("java")).isBlank());
        assertEquals(12, ((List<?>) info.get("configKeys")).size());
    }

    @Test
    void validationDescribesListedWindows() {
        Map<String, Object> answer = api.validate(Map.of("config", Map.of(
                "tradeWindows", "14:00-15:30,09:00-10:00", "consecutiveTradesWithInterval", "none")));

        assertEquals(true, answer.get("valid"), answer.toString());
        Map<?, ?> schedule = (Map<?, ?>) answer.get("schedule");
        assertEquals("windows", schedule.get("mode"));
        assertEquals(2, schedule.get("perDay"));
        assertEquals("2 trades per day: 09:00 -> 10:00, 14:00 -> 15:30", schedule.get("description"));

        Map<String, Object> many = api.validate(Map.of("config", Map.of(
                "tradeWindows", "08:00-09:00,09:00-10:00,10:00-11:00,11:00-12:00,12:00-13:00,13:00-14:00,14:00-15:00")));
        assertEquals("7 trades per day: 08:00 -> 09:00, 09:00 -> 10:00, 10:00 -> 11:00, 11:00 -> 12:00 and 3 more",
                ((Map<?, ?>) many.get("schedule")).get("description"));
    }

    @Test
    void windowProblemsAreTiedToTheTradeWindowsSetting() {
        Map<String, Object> answer = api.validate(Map.of("config", Map.of("tradeWindows", "10:00-09:00")));

        List<?> problems = (List<?>) answer.get("problems");
        assertEquals("tradeWindows", ((Map<?, ?>) problems.getFirst()).get("key"));
    }

    @Test
    void theChartIsSentOnlyWhenAskedFor() {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("config", GOOD_SETTINGS);
        request.put("uploads", List.of(Map.of("name", "TEST.csv", "content", GOOD_CSV)));

        Map<?, ?> without = (Map<?, ?>) ((List<?>) api.backtest(request).get("files")).getFirst();
        request.put("chart", true);
        Map<?, ?> with = (Map<?, ?>) ((List<?>) api.backtest(request).get("files")).getFirst();

        assertFalse(without.containsKey("chart"));
        Map<?, ?> chart = (Map<?, ?>) with.get("chart");
        assertEquals(60, chart.get("timeframe"));
        assertEquals(60, chart.get("sourceTimeframe"));
        assertEquals(5, chart.get("decimals"));
        List<?> candles = (List<?>) chart.get("candles");
        assertEquals(4, candles.size());
        long monday0800 = java.time.LocalDate.of(2017, 9, 25).toEpochDay() * 1440 + 8 * 60;
        assertEquals(List.of(monday0800, new BigDecimal("1"), new BigDecimal("1"), new BigDecimal("1"),
                new BigDecimal("1.10000"), 10L, 1), candles.getFirst());
        Map<?, ?> trade = (Map<?, ?>) ((List<?>) with.get("trades")).getFirst();
        assertEquals(new BigDecimal("1.10000"), trade.get("entryPrice"));
        assertEquals(new BigDecimal("1.10050"), trade.get("exitPrice"));
    }

    @Test
    void chartCandlesCoverThePeriodAndSayWhatTheFiltersKept() {
        Map<String, Object> settings = new LinkedHashMap<>(GOOD_SETTINGS);
        settings.put("filterTime_start", "09:00");
        String csv = "2017.09.22,09:00,1,1,1,1,1\n" + GOOD_CSV; // the Friday before is outside the period
        settings.put("filterDate_start", "2017.09.25");

        Map<?, ?> file = (Map<?, ?>) ((List<?>) api.backtest(Map.of("config", settings, "chart", true,
                "uploads", List.of(Map.of("name", "TEST.csv", "content", csv)))).get("files")).getFirst();

        List<?> candles = (List<?>) ((Map<?, ?>) file.get("chart")).get("candles");
        assertEquals(List.of(0, 1, 1, 1), candles.stream().map(c -> ((List<?>) c).get(6)).toList(),
                "08:00 is outside the session, so it is drawn but marked as left out");
    }

    @Test
    void longFilesAreCombinedIntoLargerCandles() {
        StringBuilder csv = new StringBuilder();
        for (int minute = 0; minute < 24 * 60; minute += 5) {
            String price = "1.%05d".formatted(10000 + minute);
            csv.append("2017.09.25,%02d:%02d,%s,%s,%s,%s,1%n".formatted(minute / 60, minute % 60, price, price, price, price));
        }
        var bars = new com.brianlukonsolo.data.CsvPriceReader().parse("DAY.csv", csv.toString().lines().toList());
        var config = com.brianlukonsolo.config.BacktestConfig.fromProperties(propertiesOf(GOOD_SETTINGS), new java.util.ArrayList<>());

        Map<String, Object> chart = PriceChart.of(bars, config, 50);

        assertEquals(5, chart.get("sourceTimeframe"));
        assertEquals(30, chart.get("timeframe"), "288 five-minute bars become 48 half-hour candles");
        List<?> candles = (List<?>) chart.get("candles");
        assertEquals(48, candles.size());
        assertEquals(List.of(java.time.LocalDate.of(2017, 9, 25).toEpochDay() * 1440, new BigDecimal("1.10000"),
                new BigDecimal("1.10025"), new BigDecimal("1.10000"), new BigDecimal("1.10025"), 6L, 0), candles.getFirst());
    }

    @Test
    void theCandleSizeIsTheMostCommonGapBetweenBars() {
        var bars = new com.brianlukonsolo.data.CsvPriceReader().parse("GAPS.csv", List.of(
                "2017.09.25,22:00,1,1,1,1,1", "2017.09.25,22:15,1,1,1,1,1", "2017.09.25,22:30,1,1,1,1,1",
                "2017.09.26,08:00,1,1,1,1,1", "2017.09.26,08:15,1,1,1,1,1", "2017.09.26,09:00,1,1,1,1,1"));

        assertEquals(15, PriceChart.timeframe(bars));
        assertEquals(1, PriceChart.timeframe(List.of()));
    }

    private static java.util.Properties propertiesOf(Map<String, Object> settings) {
        java.util.Properties properties = new java.util.Properties();
        settings.forEach((key, value) -> properties.setProperty(key, String.valueOf(value)));
        return properties;
    }

    private static void assertStats(Object stats, int wins, int losses, int flats, String winRate) {
        Map<?, ?> map = (Map<?, ?>) stats;
        assertEquals(wins, map.get("wins"), map.toString());
        assertEquals(losses, map.get("losses"), map.toString());
        assertEquals(flats, map.get("flats"), map.toString());
        assertEquals(new BigDecimal(winRate), map.get("winRate"), map.toString());
    }
}
