package com.brianlukonsolo.trade;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.brianlukonsolo.TestBars.bar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TradeTest {

    @ParameterizedTest(name = "{0} -> {1}: BUY {2}, SELL {3}")
    @CsvSource({
            "1.10000, 1.10010, WIN,  LOSS",
            "1.10010, 1.10000, LOSS, WIN",
            // Regression: an unchanged price used to count as a LOSS for both sides.
            "1.10000, 1.10000, FLAT, FLAT",
            // Same value written with different precision is still flat.
            "1.1,     1.10000, FLAT, FLAT"
    })
    void outcomeDependsOnTheDirectionOfTheClose(String entry, String exit, Outcome buy, Outcome sell) {
        Trade trade = new Trade(bar("2017.09.25", "09:00", entry), bar("2017.09.25", "10:00", exit));

        assertEquals(buy, trade.outcome(Side.BUY));
        assertEquals(sell, trade.outcome(Side.SELL));
    }

    @Test
    void refusesToPairBarsFromDifferentDays() {
        assertThrows(IllegalArgumentException.class,
                () -> new Trade(bar("2017.09.25", "09:00", "1"), bar("2017.09.26", "10:00", "1")));
    }

    @Test
    void refusesAnExitBeforeTheEntry() {
        assertThrows(IllegalArgumentException.class,
                () -> new Trade(bar("2017.09.25", "10:00", "1"), bar("2017.09.25", "09:00", "1")));
    }
}
