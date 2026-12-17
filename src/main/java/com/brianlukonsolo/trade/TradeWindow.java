package com.brianlukonsolo.trade;

import java.time.LocalTime;
import java.util.Objects;

/// The time of day a trade is opened and closed. Both times are on the same date.
///
/// @param open  time of the bar whose close is the entry price
/// @param close time of the bar whose close is the exit price
public record TradeWindow(LocalTime open, LocalTime close) {

    public TradeWindow {
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(close, "close");
        if (!open.isBefore(close)) {
            throw new IllegalArgumentException("a trade window must open before it closes: " + open + " -> " + close);
        }
    }

    @Override
    public String toString() {
        return open + " -> " + close;
    }
}
