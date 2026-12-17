package com.brianlukonsolo.report;

import com.brianlukonsolo.config.BacktestConfig;
import com.brianlukonsolo.trade.MissedWindow;
import com.brianlukonsolo.trade.Side;
import com.brianlukonsolo.trade.Trade;
import com.brianlukonsolo.trade.TradeSchedule;
import com.brianlukonsolo.trade.TradeWindow;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/// Writes the human-readable report. Output is plain ASCII so it displays correctly
/// in any terminal, and numbers always use `.` as the decimal separator.
public final class ReportPrinter {

    private static final int WIDTH = 78;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu.MM.dd");
    private static final String TABLE_ROW = "  %-10s %7s %6s %7s %6s %7s %6s%n";

    private final PrintStream out;
    private final BacktestConfig config;
    private final boolean verbose;

    public ReportPrinter(PrintStream out, BacktestConfig config, boolean verbose) {
        this.out = out;
        this.config = config;
        this.verbose = verbose;
    }

    /// The title block: where the settings and data came from and what will be tested.
    public void printHeader(Path configFile, Path inputFolder, int csvFileCount) {
        printHeader(configFile.toAbsolutePath().normalize().toString(),
                inputFolder.toAbsolutePath().normalize().toString(), csvFileCount);
    }

    /// The title block, for settings and data that did not come from files on disk.
    ///
    /// @param configSource where the settings came from
    /// @param inputSource  where the price files came from
    public void printHeader(String configSource, String inputSource, int csvFileCount) {
        out.println("Sobek II - forex time-window backtest");
        out.println("=".repeat(WIDTH));
        out.printf("Config  : %s%n", configSource);
        out.printf("Input   : %s (%d CSV file%s)%n", inputSource, csvFileCount, csvFileCount == 1 ? "" : "s");
        out.printf("Filters : %s%n", describeFilters(config));
        out.printf("Trades  : %s%n", describeSchedule(config.schedule()));
        out.println();
    }

    /// The block for one price file: per-day table, totals and any skipped windows.
    public void printResult(BacktestResult result) {
        out.println(banner(result.fileName()));
        out.printf("Bars: %d read, %d after filters | Trades: %d | Skipped windows: %d%n",
                result.barsRead(), result.barsAfterFilters(), result.trades().size(), result.plan().missed().size());

        if (result.trades().isEmpty()) {
            out.println(result.barsAfterFilters() == 0
                    ? "No trades: no bars are left after the filters (check the dates, days and times)."
                    : "No trades: no window had bars at both its opening and closing time.");
        } else {
            if (verbose) {
                printTrades(result.trades());
            }
            printDayTable(result);
        }
        printMissedWindows(result.plan().missed());
        out.println();
    }

    /// A one-line-per-file comparison, printed when more than one file was tested.
    public void printSummary(List<BacktestResult> results) {
        if (results.size() < 2) {
            return;
        }
        out.println(banner("Summary"));
        out.printf("  %-24s %7s %10s %10s %8s%n", "File", "Trades", "BUY win%", "SELL win%", "Skipped");
        for (BacktestResult result : results) {
            out.printf("  %-24s %7d %10s %10s %8d%n", result.fileName(), result.trades().size(),
                    percent(result.stats(Side.BUY)), percent(result.stats(Side.SELL)), result.plan().missed().size());
        }
        out.println();
    }

    private void printTrades(List<Trade> trades) {
        out.println();
        out.printf("  %-10s %-3s %-14s %12s %12s %-5s %-4s %s%n",
                "Date", "Day", "Window", "Entry", "Exit", "Move", "BUY", "SELL");
        for (Trade trade : trades) {
            out.printf("  %-10s %-3s %-14s %12s %12s %-5s %-4s %s%n",
                    DATE.format(trade.date()), shortDay(trade.date().getDayOfWeek()), trade.window(),
                    price(trade.entry().close()), price(trade.exit().close()), move(trade),
                    trade.outcome(Side.BUY), trade.outcome(Side.SELL));
        }
    }

    private void printDayTable(BacktestResult result) {
        out.println();
        out.printf(TABLE_ROW, "Day", "Trades", "BUY", "win%", "SELL", "win%", "Flat");
        result.tradesByDay().forEach((day, trades) -> printRow(fullDay(day), SideStats.of(trades, Side.BUY),
                SideStats.of(trades, Side.SELL)));
        out.println("  " + "-".repeat(WIDTH - 22));
        printRow("All days", result.stats(Side.BUY), result.stats(Side.SELL));
    }

    private void printRow(String label, SideStats buy, SideStats sell) {
        out.printf(TABLE_ROW, label, buy.trades(), buy.wins(), percent(buy), sell.wins(), percent(sell), buy.flats());
    }

    private void printMissedWindows(List<MissedWindow> missed) {
        if (missed.isEmpty()) {
            return;
        }
        if (!verbose) {
            out.printf("! %d window%s skipped because bars are missing (run with --verbose to list them).%n",
                    missed.size(), missed.size() == 1 ? " was" : "s were");
            return;
        }
        out.println();
        for (MissedWindow window : missed) {
            out.printf("! %s %s %s skipped: no bar at %s%n", DATE.format(window.date()),
                    shortDay(window.date().getDayOfWeek()), window.window(),
                    window.missingTimes().stream().map(LocalTime::toString).collect(Collectors.joining(" or ")));
        }
    }

    // --- descriptions -----------------------------------------------------

    /// One line summarising the filters, e.g. `dates 2017.09.25 to 2017.09.29, times 08:00-23:59, ...`.
    public static String describeFilters(BacktestConfig config) {
        return String.join(", ",
                describeDates(config.dateFrom(), config.dateTo()),
                "times " + config.timeFrom() + "-" + config.timeTo(),
                describeDays(config.days()),
                describeVolume(config.volumeMin(), config.volumeMax()));
    }

    /// One line summarising the trades, e.g. `one trade per day, 09:00 -> 10:00`.
    public static String describeSchedule(TradeSchedule schedule) {
        return switch (schedule) {
            case TradeSchedule.Fixed fixed -> "one trade per day, " + fixed.window();
            case TradeSchedule.Custom custom -> describeWindows(custom.windows());
            case TradeSchedule.Interval interval -> "back-to-back %s windows from %s to %s (%d per day)".formatted(
                    hoursAndMinutes(interval.length()), interval.from(), interval.until(), interval.windows().size());
        };
    }

    private static String describeWindows(List<TradeWindow> windows) {
        if (windows.size() == 1) {
            return "one trade per day, " + windows.getFirst();
        }
        int shown = windows.size() <= 6 ? windows.size() : 4;
        String listed = windows.stream().limit(shown).map(TradeWindow::toString).collect(Collectors.joining(", "));
        return "%d trades per day: %s%s".formatted(windows.size(), listed,
                shown < windows.size() ? " and " + (windows.size() - shown) + " more" : "");
    }

    private static String describeDates(LocalDate from, LocalDate to) {
        if (from.equals(LocalDate.MIN) && to.equals(LocalDate.MAX)) {
            return "all dates";
        }
        String start = from.equals(LocalDate.MIN) ? "start" : DATE.format(from);
        String end = to.equals(LocalDate.MAX) ? "end" : DATE.format(to);
        return "dates " + start + " to " + end;
    }

    private static String describeDays(Set<DayOfWeek> days) {
        if (days.equals(EnumSet.allOf(DayOfWeek.class))) {
            return "every day";
        }
        return days.stream().map(ReportPrinter::shortDay).collect(Collectors.joining(" "));
    }

    private static String describeVolume(long min, long max) {
        if (max == 0) {
            return min == 0 ? "any volume" : "volume >= " + min;
        }
        return "volume " + min + "-" + max;
    }

    // --- formatting helpers -----------------------------------------------

    private String price(BigDecimal price) {
        return formatPrice(price, config.priceDecimals());
    }

    /// `price` rounded half-up to `decimals` places, without exponent notation.
    public static String formatPrice(BigDecimal price, int decimals) {
        return price.setScale(decimals, RoundingMode.HALF_UP).toPlainString();
    }

    private static String move(Trade trade) {
        return switch (trade.outcome(Side.BUY)) {
            case WIN -> "up";
            case LOSS -> "down";
            case FLAT -> "flat";
        };
    }

    /// The win rate with one decimal and a `%` sign, or `-` when there were no trades.
    public static String percent(SideStats stats) {
        double rate = stats.winRate();
        return Double.isNaN(rate) ? "-" : String.format(Locale.ROOT, "%.1f%%", rate);
    }

    /// A duration as `HH:mm`, e.g. `01:00`.
    public static String hoursAndMinutes(Duration duration) {
        return String.format(Locale.ROOT, "%02d:%02d", duration.toHours(), duration.toMinutesPart());
    }

    private static String fullDay(DayOfWeek day) {
        return day.getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }

    private static String shortDay(DayOfWeek day) {
        return day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
    }

    private static String banner(String title) {
        String prefix = "== " + title + " ";
        return prefix + "=".repeat(Math.max(3, WIDTH - prefix.length()));
    }
}
