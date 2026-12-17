package com.brianlukonsolo.report;

import com.brianlukonsolo.trade.Side;
import com.brianlukonsolo.trade.Trade;

import java.util.Collection;

/// Win/loss/flat counts for one [Side] over a group of trades.
///
/// @param wins   trades that moved in the side's favour
/// @param losses trades that moved against it
/// @param flats  trades whose price did not move
public record SideStats(int wins, int losses, int flats) {

    /// Counts the outcomes of `trades` for `side`.
    public static SideStats of(Collection<Trade> trades, Side side) {
        int wins = 0;
        int losses = 0;
        int flats = 0;
        for (Trade trade : trades) {
            switch (trade.outcome(side)) {
                case WIN -> wins++;
                case LOSS -> losses++;
                case FLAT -> flats++;
            }
        }
        return new SideStats(wins, losses, flats);
    }

    public int trades() {
        return wins + losses + flats;
    }

    /// Wins as a percentage of all trades (flat trades count as not winning),
    /// or `NaN` when there were no trades.
    public double winRate() {
        return trades() == 0 ? Double.NaN : 100.0 * wins / trades();
    }
}
