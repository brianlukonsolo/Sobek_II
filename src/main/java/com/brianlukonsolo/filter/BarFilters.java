package com.brianlukonsolo.filter;

import com.brianlukonsolo.config.BacktestConfig;
import com.brianlukonsolo.data.PriceBar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;
import java.util.function.Predicate;

/// Predicates that decide which bars take part in a backtest. All ranges include both ends.
public final class BarFilters {

    private BarFilters() {
    }

    /// All filters from `config` combined: date, time of day, day of week and volume.
    public static Predicate<PriceBar> from(BacktestConfig config) {
        return dateBetween(config.dateFrom(), config.dateTo())
                .and(timeBetween(config.timeFrom(), config.timeTo()))
                .and(onDays(config.days()))
                .and(volumeBetween(config.volumeMin(), config.volumeMax()));
    }

    /// Bars dated from `from` to `to`, inclusive.
    public static Predicate<PriceBar> dateBetween(LocalDate from, LocalDate to) {
        return bar -> !bar.date().isBefore(from) && !bar.date().isAfter(to);
    }

    /// Bars timed from `from` to `to`, inclusive.
    public static Predicate<PriceBar> timeBetween(LocalTime from, LocalTime to) {
        return bar -> !bar.time().isBefore(from) && !bar.time().isAfter(to);
    }

    /// Bars that fall on one of `days`.
    public static Predicate<PriceBar> onDays(Set<DayOfWeek> days) {
        return bar -> days.contains(bar.dayOfWeek());
    }

    /// Bars with at least `min` volume and, unless `max` is 0, at most `max`.
    public static Predicate<PriceBar> volumeBetween(long min, long max) {
        return bar -> bar.volume() >= min && (max == 0 || bar.volume() <= max);
    }
}
