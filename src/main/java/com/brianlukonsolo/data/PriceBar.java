package com.brianlukonsolo.data;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;

/// One OHLCV candle ("bar") read from a price file.
///
/// Prices are [BigDecimal] so they keep exactly the precision written in the file,
/// and comparing two closing prices never suffers from floating-point rounding.
///
/// @param date   trading date of the bar
/// @param time   opening time of the bar
/// @param open   opening price
/// @param high   highest price
/// @param low    lowest price
/// @param close  closing price
/// @param volume tick volume
public record PriceBar(LocalDate date, LocalTime time,
                       BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
                       long volume) {

    public PriceBar {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(high, "high");
        Objects.requireNonNull(low, "low");
        Objects.requireNonNull(close, "close");
        if (volume < 0) {
            throw new IllegalArgumentException("volume must not be negative: " + volume);
        }
    }

    /// Day of the week this bar belongs to.
    public DayOfWeek dayOfWeek() {
        return date.getDayOfWeek();
    }
}
