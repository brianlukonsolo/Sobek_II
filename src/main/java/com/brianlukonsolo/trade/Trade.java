package com.brianlukonsolo.trade;

import com.brianlukonsolo.data.PriceBar;

import java.time.LocalDate;
import java.util.Objects;

/// A simulated trade: entered at the close of `entry` and exited at the close of `exit`,
/// both on the same date. No spread, commission or slippage is modelled.
///
/// @param entry bar at the window's opening time
/// @param exit  bar at the window's closing time
public record Trade(PriceBar entry, PriceBar exit) {

    public Trade {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(exit, "exit");
        if (!entry.date().equals(exit.date())) {
            throw new IllegalArgumentException(
                    "a trade must open and close on the same date: " + entry.date() + " vs " + exit.date());
        }
        if (!entry.time().isBefore(exit.time())) {
            throw new IllegalArgumentException(
                    "a trade must close after it opens: " + entry.time() + " -> " + exit.time());
        }
    }

    public LocalDate date() {
        return entry.date();
    }

    public TradeWindow window() {
        return new TradeWindow(entry.time(), exit.time());
    }

    /// Whether this trade won, lost or was flat for the given side.
    public Outcome outcome(Side side) {
        int move = exit.close().compareTo(entry.close());
        if (move == 0) {
            return Outcome.FLAT;
        }
        boolean priceRose = move > 0;
        return switch (side) {
            case BUY -> priceRose ? Outcome.WIN : Outcome.LOSS;
            case SELL -> priceRose ? Outcome.LOSS : Outcome.WIN;
        };
    }
}
