package com.brianlukonsolo.trade;

import com.brianlukonsolo.data.PriceBar;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.brianlukonsolo.TestBars.bar;
import static com.brianlukonsolo.trade.TradeScheduleTest.window;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TradePlannerTest {

    private static final List<TradeWindow> NINE_TO_TEN = List.of(window("09:00", "10:00"));

    /// Regression for the most serious old defect: one missing bar shifted every later
    /// pair, so trades silently ran from one day's 09:00 to the next day's 09:00.
    @Test
    void aMissingBarOnlySkipsItsOwnWindowAndNeverPairsAcrossDays() {
        List<PriceBar> bars = List.of(
                bar("2017.09.25", "09:00", "1.0"), bar("2017.09.25", "10:00", "1.1"),
                bar("2017.09.26", "09:00", "1.2"),                              // 10:00 is missing
                bar("2017.09.27", "09:00", "1.3"), bar("2017.09.27", "10:00", "1.2"),
                bar("2017.09.28", "09:00", "1.4"), bar("2017.09.28", "10:00", "1.5"));

        TradePlan plan = TradePlanner.plan(bars, NINE_TO_TEN);

        assertEquals(3, plan.trades().size());
        for (Trade trade : plan.trades()) {
            assertEquals(trade.entry().date(), trade.exit().date());
            assertEquals(window("09:00", "10:00"), trade.window());
        }
        assertEquals(List.of(LocalDate.of(2017, 9, 25), LocalDate.of(2017, 9, 27), LocalDate.of(2017, 9, 28)),
                plan.trades().stream().map(Trade::date).toList());

        assertEquals(1, plan.missed().size());
        MissedWindow missed = plan.missed().getFirst();
        assertEquals(LocalDate.of(2017, 9, 26), missed.date());
        assertEquals(List.of(LocalTime.of(10, 0)), missed.missingTimes());
    }

    /// Regression: interval mode evaluated every day once per configured day
    /// (5 x 5 = 25 times for Mon-Fri) because of a nested loop.
    @Test
    void eachWindowIsTradedExactlyOncePerDay() {
        List<PriceBar> bars = new ArrayList<>();
        for (String date : List.of("2017.09.25", "2017.09.26")) {
            for (String time : List.of("08:00", "09:00", "10:00", "11:00")) {
                bars.add(bar(date, time, "1.0"));
            }
        }
        List<TradeWindow> windows = List.of(window("08:00", "09:00"), window("09:00", "10:00"), window("10:00", "11:00"));

        TradePlan plan = TradePlanner.plan(bars, windows);

        assertEquals(6, plan.trades().size());
        assertTrue(plan.missed().isEmpty());
    }

    /// Regression: a day with no bars (e.g. Saturday) crashed with IndexOutOfBoundsException.
    @Test
    void noBarsMeansNoTradesAndNoError() {
        TradePlan plan = TradePlanner.plan(List.of(), NINE_TO_TEN);

        assertTrue(plan.trades().isEmpty());
        assertTrue(plan.missed().isEmpty());
    }

    @Test
    void barsMayArriveInAnyOrder() {
        List<PriceBar> bars = new ArrayList<>(List.of(
                bar("2017.09.25", "09:00", "1.0"), bar("2017.09.25", "10:00", "1.1"),
                bar("2017.09.26", "09:00", "1.2"), bar("2017.09.26", "10:00", "1.3")));
        Collections.reverse(bars);

        TradePlan plan = TradePlanner.plan(bars, NINE_TO_TEN);

        assertEquals(List.of(LocalDate.of(2017, 9, 25), LocalDate.of(2017, 9, 26)),
                plan.trades().stream().map(Trade::date).toList());
        assertEquals("1.0", plan.trades().getFirst().entry().close().toPlainString());
    }

    @Test
    void reportsBothTimesWhenAWindowHasNoBarsAtAll() {
        List<PriceBar> bars = List.of(bar("2017.09.25", "12:00", "1.0"));

        TradePlan plan = TradePlanner.plan(bars, NINE_TO_TEN);

        assertEquals(List.of(LocalTime.of(9, 0), LocalTime.of(10, 0)), plan.missed().getFirst().missingTimes());
    }
}
