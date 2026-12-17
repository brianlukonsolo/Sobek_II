package com.brianlukonsolo.report;

import com.brianlukonsolo.trade.Side;
import com.brianlukonsolo.trade.Trade;
import com.brianlukonsolo.trade.TradePlan;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/// The outcome of backtesting one price file.
///
/// @param fileName         name of the price file
/// @param barsRead         bars in the file
/// @param barsAfterFilters bars left after the configured filters
/// @param plan             trades placed and windows skipped
public record BacktestResult(String fileName, int barsRead, int barsAfterFilters, TradePlan plan) {

    public BacktestResult {
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(plan, "plan");
    }

    public List<Trade> trades() {
        return plan.trades();
    }

    /// Statistics over every trade in the file.
    public SideStats stats(Side side) {
        return SideStats.of(plan.trades(), side);
    }

    /// Trades grouped by day of the week, Monday first. Days without trades are absent.
    public SortedMap<DayOfWeek, List<Trade>> tradesByDay() {
        Map<DayOfWeek, List<Trade>> byDay = new EnumMap<>(DayOfWeek.class);
        for (Trade trade : plan.trades()) {
            byDay.computeIfAbsent(trade.date().getDayOfWeek(), _ -> new ArrayList<>()).add(trade);
        }
        return new TreeMap<>(byDay);
    }
}
