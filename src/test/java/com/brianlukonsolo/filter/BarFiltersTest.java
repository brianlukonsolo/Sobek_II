package com.brianlukonsolo.filter;

import com.brianlukonsolo.data.PriceBar;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Predicate;

import static com.brianlukonsolo.TestBars.bar;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BarFiltersTest {

    @Test
    void dateRangeIncludesBothEnds() {
        List<PriceBar> bars = List.of(bar("2017.09.24", "09:00", "1"), bar("2017.09.25", "09:00", "1"),
                bar("2017.09.27", "09:00", "1"), bar("2017.09.29", "09:00", "1"), bar("2017.09.30", "09:00", "1"));

        assertEquals(3, keep(bars, BarFilters.dateBetween(LocalDate.of(2017, 9, 25), LocalDate.of(2017, 9, 29))));
    }

    @Test
    void timeRangeIncludesBothEnds() {
        List<PriceBar> bars = List.of(bar("2017.09.25", "07:55", "1"), bar("2017.09.25", "08:00", "1"),
                bar("2017.09.25", "12:00", "1"), bar("2017.09.25", "17:00", "1"), bar("2017.09.25", "17:05", "1"));

        assertEquals(3, keep(bars, BarFilters.timeBetween(LocalTime.of(8, 0), LocalTime.of(17, 0))));
    }

    @Test
    void keepsOnlyTheChosenDays() {
        List<PriceBar> bars = List.of(bar("2017.09.25", "09:00", "1"), // Monday
                bar("2017.09.26", "09:00", "1"),                       // Tuesday
                bar("2017.09.29", "09:00", "1"));                      // Friday

        assertEquals(2, keep(bars, BarFilters.onDays(EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))));
    }

    /// Regression: with filterVolume_max=0 the old code ignored the minimum as well.
    @Test
    void minimumVolumeStillAppliesWhenThereIsNoMaximum() {
        List<PriceBar> bars = List.of(bar("2017.09.25", "09:00", "1", 10), bar("2017.09.25", "09:05", "1", 50),
                bar("2017.09.25", "09:10", "1", 5000));

        assertEquals(2, keep(bars, BarFilters.volumeBetween(50, 0)));
        assertEquals(1, keep(bars, BarFilters.volumeBetween(50, 100)));
    }

    private static long keep(List<PriceBar> bars, Predicate<PriceBar> filter) {
        return bars.stream().filter(filter).count();
    }
}
