package com.brianlukonsolo;

import com.brianlukonsolo.data.PriceBar;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/// Shorthand for building bars in tests.
public final class TestBars {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu.MM.dd");

    private TestBars() {
    }

    /// A bar whose open/high/low/close all equal `close`, with volume 100.
    public static PriceBar bar(String date, String time, String close) {
        return bar(date, time, close, 100);
    }

    public static PriceBar bar(String date, String time, String close, long volume) {
        BigDecimal price = new BigDecimal(close);
        return new PriceBar(LocalDate.parse(date, DATE), LocalTime.parse(time), price, price, price, price, volume);
    }
}
