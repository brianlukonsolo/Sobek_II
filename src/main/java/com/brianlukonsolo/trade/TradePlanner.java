package com.brianlukonsolo.trade;

import com.brianlukonsolo.data.PriceBar;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/// Turns filtered bars into trades.
///
/// Each trade is matched on **date and time**: on every date that has bars, the entry
/// bar is the one at the window's opening time and the exit bar the one at its closing
/// time, on that same date. A gap in the data therefore only affects the window it
/// falls in, which is recorded as a [MissedWindow], and can never pair bars from
/// different days.
public final class TradePlanner {

    private TradePlanner() {
    }

    /// The trades and missed windows for `bars` (in any order) under `windows`.
    public static TradePlan plan(List<PriceBar> bars, List<TradeWindow> windows) {
        SortedMap<LocalDate, Map<LocalTime, PriceBar>> barsByDate = new TreeMap<>();
        for (PriceBar bar : bars) {
            barsByDate.computeIfAbsent(bar.date(), _ -> new HashMap<>()).put(bar.time(), bar);
        }

        List<Trade> trades = new ArrayList<>();
        List<MissedWindow> missed = new ArrayList<>();
        barsByDate.forEach((date, barsAtTime) -> {
            for (TradeWindow window : windows) {
                PriceBar entry = barsAtTime.get(window.open());
                PriceBar exit = barsAtTime.get(window.close());
                if (entry != null && exit != null) {
                    trades.add(new Trade(entry, exit));
                } else {
                    List<LocalTime> missing = new ArrayList<>(2);
                    if (entry == null) {
                        missing.add(window.open());
                    }
                    if (exit == null) {
                        missing.add(window.close());
                    }
                    missed.add(new MissedWindow(date, window, missing));
                }
            }
        });
        return new TradePlan(trades, missed);
    }
}
