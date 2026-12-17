package com.brianlukonsolo.web;

import com.brianlukonsolo.config.BacktestConfig;
import com.brianlukonsolo.data.PriceBar;
import com.brianlukonsolo.filter.BarFilters;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/// The candles behind the web app's price chart.
///
/// The chart shows every bar of the tested period (the date filter), not only the bars the
/// other filters kept, so the trades can be seen in context; each candle says whether the
/// filters kept it. A long file is combined into larger candles until it fits in
/// [#MAX_CANDLES], so an answer never grows past a few megabytes.
final class PriceChart {

    /// Most candles sent for one file.
    static final int MAX_CANDLES = 50_000;

    /// Candle sizes in minutes that bars may be combined into, smallest first. Each divides a
    /// day exactly, so combined candles always start on the hour grid; the last is a week.
    private static final int[] TIMEFRAMES = {5, 15, 30, 60, 240, 1440, 10080};
    private static final int MINUTES_PER_DAY = 1440;
    private static final int MAX_DECIMALS = 10;

    private PriceChart() {
    }

    /// One candle: `time` is minutes since 1970-01-01 00:00 in the file's own clock.
    private record Candle(long time, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
                          long volume, boolean kept) {
    }

    /// The chart data for `bars` under `config`, combined into at most `maxCandles` candles.
    ///
    /// Answer: `{"timeframe", "sourceTimeframe", "decimals", "candles": [[time, open, high, low,
    /// close, volume, kept], ...]}`, where both timeframes are in minutes and `kept` is 1 when
    /// the filters kept the candle (or any bar inside it) and 0 otherwise.
    static Map<String, Object> of(List<PriceBar> bars, BacktestConfig config, int maxCandles) {
        Predicate<PriceBar> kept = BarFilters.from(config);
        List<PriceBar> period = bars.stream()
                .filter(BarFilters.dateBetween(config.dateFrom(), config.dateTo()))
                .sorted(Comparator.comparing(PriceBar::date).thenComparing(PriceBar::time))
                .toList();

        int sourceTimeframe = timeframe(period);
        int timeframe = sourceTimeframe;
        List<Candle> candles = new ArrayList<>(period.size());
        for (PriceBar bar : period) {
            candles.add(new Candle(minutes(bar), bar.open(), bar.high(), bar.low(), bar.close(), bar.volume(),
                    kept.test(bar)));
        }
        for (int size : TIMEFRAMES) {
            if (candles.size() <= maxCandles) {
                break;
            }
            if (size > timeframe) {
                candles = combine(candles, size);
                timeframe = size;
            }
        }

        List<List<Object>> rows = new ArrayList<>(candles.size());
        for (Candle candle : candles) {
            rows.add(List.of(candle.time(), candle.open(), candle.high(), candle.low(), candle.close(),
                    candle.volume(), candle.kept() ? 1 : 0));
        }
        Map<String, Object> chart = new LinkedHashMap<>();
        chart.put("timeframe", timeframe);
        chart.put("sourceTimeframe", sourceTimeframe);
        chart.put("decimals", decimals(period));
        chart.put("candles", rows);
        return chart;
    }

    /// The most common gap between neighbouring bars, in minutes: the file's candle size.
    /// Gaps over nights and weekends are rarer than the regular one, so they do not count.
    static int timeframe(List<PriceBar> sortedBars) {
        Map<Long, Integer> gaps = new HashMap<>();
        for (int i = 1; i < sortedBars.size(); i++) {
            long gap = minutes(sortedBars.get(i)) - minutes(sortedBars.get(i - 1));
            if (gap > 0) {
                gaps.merge(gap, 1, Integer::sum);
            }
        }
        return gaps.entrySet().stream()
                .max(Map.Entry.<Long, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                .map(entry -> (int) Math.min(Integer.MAX_VALUE, entry.getKey()))
                .orElse(1);
    }

    /// Combines neighbouring candles that fall in the same `size`-minute slot.
    private static List<Candle> combine(List<Candle> candles, int size) {
        List<Candle> combined = new ArrayList<>();
        Candle current = null;
        for (Candle candle : candles) {
            long slot = slot(candle.time(), size);
            if (current != null && current.time() == slot) {
                current = new Candle(slot, current.open(), current.high().max(candle.high()),
                        current.low().min(candle.low()), candle.close(), current.volume() + candle.volume(),
                        current.kept() || candle.kept());
            } else {
                if (current != null) {
                    combined.add(current);
                }
                current = new Candle(slot, candle.open(), candle.high(), candle.low(), candle.close(),
                        candle.volume(), candle.kept());
            }
        }
        if (current != null) {
            combined.add(current);
        }
        return combined;
    }

    /// Start of the slot holding `time`: on the `size` grid from midnight, or the Monday for weeks.
    private static long slot(long time, int size) {
        if (size <= MINUTES_PER_DAY) {
            return Math.floorDiv(time, size) * size;
        }
        long day = Math.floorDiv(time, MINUTES_PER_DAY);
        long monday = day - Math.floorMod(day + 3, 7); // 1970-01-01 was a Thursday
        return monday * MINUTES_PER_DAY;
    }

    private static long minutes(PriceBar bar) {
        return bar.date().toEpochDay() * MINUTES_PER_DAY + bar.time().toSecondOfDay() / 60;
    }

    /// The most decimal places any price in the file is written with, so the chart labels match it.
    private static int decimals(List<PriceBar> bars) {
        int decimals = 0;
        for (PriceBar bar : bars) {
            decimals = Math.max(decimals, Math.max(Math.max(bar.open().scale(), bar.high().scale()),
                    Math.max(bar.low().scale(), bar.close().scale())));
        }
        return Math.clamp(decimals, 0, MAX_DECIMALS);
    }
}
