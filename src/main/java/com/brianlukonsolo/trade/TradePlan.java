package com.brianlukonsolo.trade;

import java.util.List;

/// Everything the planner produced for one price file.
///
/// @param trades trades that could be placed, in date then time order
/// @param missed windows skipped because of missing bars, in date then time order
public record TradePlan(List<Trade> trades, List<MissedWindow> missed) {

    public TradePlan {
        trades = List.copyOf(trades);
        missed = List.copyOf(missed);
    }
}
