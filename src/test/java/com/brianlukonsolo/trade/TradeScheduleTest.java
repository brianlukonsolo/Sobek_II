package com.brianlukonsolo.trade;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TradeScheduleTest {

    /// Regression: the old "consecutive" mode actually traded every *other* hour
    /// (08->09, 10->11, ...) because trades were paired by list position.
    @Test
    void intervalWindowsAreBackToBack() {
        var schedule = new TradeSchedule.Interval(Duration.ofHours(1), LocalTime.of(8, 0), LocalTime.of(23, 59));

        List<TradeWindow> windows = schedule.windows();

        assertEquals(15, windows.size());
        assertEquals(window("08:00", "09:00"), windows.getFirst());
        assertEquals(window("09:00", "10:00"), windows.get(1));
        assertEquals(window("22:00", "23:00"), windows.getLast());
    }

    @Test
    void intervalWindowsNeverWrapPastMidnight() {
        var schedule = new TradeSchedule.Interval(Duration.ofMinutes(45), LocalTime.of(22, 0), LocalTime.of(23, 59));

        assertEquals(List.of(window("22:00", "22:45"), window("22:45", "23:30")), schedule.windows());
    }

    @Test
    void intervalLongerThanTheRangeHasNoWindows() {
        var schedule = new TradeSchedule.Interval(Duration.ofHours(3), LocalTime.of(8, 0), LocalTime.of(10, 0));

        assertTrue(schedule.windows().isEmpty());
    }

    @Test
    void fixedScheduleHasOneWindow() {
        var schedule = new TradeSchedule.Fixed(window("09:00", "10:00"));

        assertEquals(List.of(window("09:00", "10:00")), schedule.windows());
    }

    @Test
    void aWindowMustOpenBeforeItCloses() {
        assertThrows(IllegalArgumentException.class, () -> window("10:00", "10:00"));
    }

    @Test
    void anIntervalMustBeAtLeastOneMinute() {
        assertThrows(IllegalArgumentException.class,
                () -> new TradeSchedule.Interval(Duration.ofSeconds(30), LocalTime.MIDNIGHT, LocalTime.NOON));
    }

    static TradeWindow window(String open, String close) {
        return new TradeWindow(LocalTime.parse(open), LocalTime.parse(close));
    }

    @Test
    void customWindowsAreKeptInTimeOrder() {
        var schedule = new TradeSchedule.Custom(List.of(window("14:00", "15:00"), window("09:00", "11:00"), window("09:00", "10:00")));

        assertEquals(List.of(window("09:00", "10:00"), window("09:00", "11:00"), window("14:00", "15:00")), schedule.windows());
    }

    @Test
    void customWindowsMustBeThereAndUnique() {
        assertThrows(IllegalArgumentException.class, () -> new TradeSchedule.Custom(List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new TradeSchedule.Custom(List.of(window("09:00", "10:00"), window("09:00", "10:00"))));
    }
}
