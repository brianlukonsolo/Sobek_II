package com.brianlukonsolo;

import com.brianlukonsolo.config.BacktestConfig;
import com.brianlukonsolo.report.BacktestResult;
import com.brianlukonsolo.report.SideStats;
import com.brianlukonsolo.trade.Side;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// End-to-end checks against the sample data in `INPUTS/`.
///
/// The expected numbers were computed independently (in Python, from the raw CSV text)
/// rather than copied from this program's output.
class BacktesterTest {

    private static final Path PROJECT_CONFIG = Path.of("configuration.properties");

    @TempDir
    Path folder;

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            // file,          trades, BUY wins, SELL wins, flats
            "EURUSD.m5.csv,   75,     32,       42,        1",
            "CHFJPY.m5.csv,   75,     41,       34,        0"
    })
    void hourlyBackToBackWindowsOnTheSampleData(String file, int trades, int buyWins, int sellWins, int flats) {
        BacktestResult result = backtester(projectConfig()).run(Path.of("INPUTS", file));

        assertEquals(2048, result.barsRead());
        assertEquals(960, result.barsAfterFilters());
        assertEquals(trades, result.trades().size());
        assertTrue(result.plan().missed().isEmpty());
        assertEquals(new SideStats(buyWins, trades - buyWins - flats, flats), result.stats(Side.BUY));
        assertEquals(new SideStats(sellWins, trades - sellWins - flats, flats), result.stats(Side.SELL));
    }

    /// Regression: results used to be logged 5 times per day and never totalled.
    @Test
    void everyWeekdayIsCountedOnce() {
        BacktestResult result = backtester(projectConfig()).run(Path.of("INPUTS", "EURUSD.m5.csv"));

        var byDay = result.tradesByDay();
        assertEquals(List.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY,
                DayOfWeek.FRIDAY), List.copyOf(byDay.keySet()));
        byDay.values().forEach(trades -> assertEquals(15, trades.size()));
        assertEquals(new SideStats(4, 10, 1), SideStats.of(byDay.get(DayOfWeek.MONDAY), Side.BUY));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "EURUSD.m5.csv, 2, 3",
            "CHFJPY.m5.csv, 3, 2"
    })
    void fixedNineToTenWindowOnTheSampleData(String file, int buyWins, int sellWins) {
        Properties properties = projectProperties();
        properties.setProperty(BacktestConfig.TRADE_INTERVAL, "none");

        BacktestResult result = backtester(properties).run(Path.of("INPUTS", file));

        assertEquals(5, result.trades().size());
        assertEquals(buyWins, result.stats(Side.BUY).wins());
        assertEquals(sellWins, result.stats(Side.SELL).wins());
    }

    /// Several listed windows give exactly the trades of each window run on its own.
    @Test
    void listedWindowsTradeEachWindowEveryDay() {
        Properties listed = projectProperties();
        listed.setProperty(BacktestConfig.TRADE_INTERVAL, "none");
        listed.setProperty(BacktestConfig.TRADE_WINDOWS, "14:00-15:30,09:00-10:00,09:30-10:30");

        BacktestResult result = backtester(listed).run(Path.of("INPUTS", "EURUSD.m5.csv"));

        assertEquals(15, result.trades().size());
        int buyWins = 0;
        for (String window : List.of("09:00-10:00", "09:30-10:30", "14:00-15:30")) {
            Properties single = projectProperties();
            single.setProperty(BacktestConfig.TRADE_INTERVAL, "none");
            single.setProperty(BacktestConfig.TRADE_WINDOWS, window);
            BacktestResult alone = backtester(single).run(Path.of("INPUTS", "EURUSD.m5.csv"));
            assertEquals(5, alone.trades().size(), window);
            buyWins += alone.stats(Side.BUY).wins();
        }
        assertEquals(buyWins, result.stats(Side.BUY).wins());
        assertEquals("09:00 -> 10:00", result.trades().getFirst().window().toString(), "trades come in time order each day");
        assertEquals("09:30 -> 10:30", result.trades().get(1).window().toString());
    }

    /// Regression: the same data with Windows or Unix line endings gives identical results.
    @Test
    void windowsAndUnixLineEndingsGiveTheSameResult() throws IOException {
        List<String> lines = Files.readAllLines(Path.of("INPUTS", "EURUSD.m5.csv"));
        Path windowsCopy = Files.writeString(folder.resolve("windows.csv"), String.join("\r\n", lines) + "\r\n");
        Path unixCopy = Files.writeString(folder.resolve("unix.csv"), String.join("\n", lines) + "\n");

        Backtester backtester = backtester(projectConfig());
        BacktestResult windows = backtester.run(windowsCopy);
        BacktestResult unix = backtester.run(unixCopy);

        assertEquals(75, windows.trades().size());
        assertEquals(windows.trades().size(), unix.trades().size());
        assertEquals(windows.stats(Side.BUY), unix.stats(Side.BUY));
        assertEquals(windows.stats(Side.SELL), unix.stats(Side.SELL));
    }

    /// Regression: deleting one bar used to shift every later trade onto the wrong day.
    @Test
    void aGapInTheDataSkipsOneWindowAndLeavesTheRestIntact() throws IOException {
        List<String> lines = new ArrayList<>(Files.readAllLines(Path.of("INPUTS", "EURUSD.m5.csv")));
        assertTrue(lines.removeIf(line -> line.startsWith("2017.09.26,10:00,")));
        Path gappy = folder.resolve("EURUSD.m5.csv");
        Files.write(gappy, lines);

        BacktestResult result = backtester(projectConfig()).run(gappy);

        assertEquals(73, result.trades().size()); // 09:00->10:00 and 10:00->11:00 on Tuesday need that bar
        assertEquals(2, result.plan().missed().size());
        result.trades().forEach(trade -> assertEquals(trade.entry().date(), trade.exit().date()));
    }

    /// Regression: asking for a weekend day crashed with IndexOutOfBoundsException.
    @Test
    void aDayWithoutDataSimplyHasNoTrades() {
        Properties properties = projectProperties();
        properties.setProperty(BacktestConfig.FILTER_DAYS, "saturday,sunday");

        BacktestResult result = backtester(properties).run(Path.of("INPUTS", "EURUSD.m5.csv"));

        assertEquals(0, result.barsAfterFilters());
        assertTrue(result.trades().isEmpty());
    }

    private static Backtester backtester(BacktestConfig config) {
        return new Backtester(config);
    }

    private static Backtester backtester(Properties properties) {
        return new Backtester(BacktestConfig.fromProperties(properties, new ArrayList<>()));
    }

    private static BacktestConfig projectConfig() {
        return BacktestConfig.load(PROJECT_CONFIG, new ArrayList<>());
    }

    private static Properties projectProperties() {
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(PROJECT_CONFIG)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return properties;
    }
}
