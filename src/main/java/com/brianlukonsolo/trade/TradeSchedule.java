package com.brianlukonsolo.trade;

import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/// Which [TradeWindow]s are traded on each day.
public sealed interface TradeSchedule {

    /// The windows to trade on every day, in time order.
    List<TradeWindow> windows();

    /// One trade per day between two fixed times.
    ///
    /// @param window the single daily window
    record Fixed(TradeWindow window) implements TradeSchedule {
        public Fixed {
            Objects.requireNonNull(window, "window");
        }

        @Override
        public List<TradeWindow> windows() {
            return List.of(window);
        }
    }

    /// Any number of chosen windows per day, which may overlap. Kept in time order.
    ///
    /// @param windows the daily windows; at least one, none repeated
    record Custom(List<TradeWindow> windows) implements TradeSchedule {
        public Custom {
            windows = windows.stream()
                    .sorted(Comparator.comparing(TradeWindow::open).thenComparing(TradeWindow::close))
                    .toList();
            if (windows.isEmpty()) {
                throw new IllegalArgumentException("at least one trade window is needed");
            }
            if (windows.stream().distinct().count() != windows.size()) {
                throw new IllegalArgumentException("a trade window is listed more than once: " + windows);
            }
        }
    }

    /// Back-to-back windows of equal length: `from -> from+length`, `from+length -> from+2*length`,
    /// and so on, for as long as a whole window ends at or before `until`.
    ///
    /// @param length length of each window, at least one minute
    /// @param from   opening time of the first window
    /// @param until  latest allowed closing time
    record Interval(Duration length, LocalTime from, LocalTime until) implements TradeSchedule {
        public Interval {
            Objects.requireNonNull(length, "length");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(until, "until");
            if (length.toMinutes() < 1) {
                throw new IllegalArgumentException("interval must be at least one minute: " + length);
            }
        }

        @Override
        public List<TradeWindow> windows() {
            // Work in minutes since midnight so a window can never wrap past 23:59.
            long step = length.toMinutes();
            int start = from.toSecondOfDay() / 60;
            int end = until.toSecondOfDay() / 60;
            List<TradeWindow> windows = new ArrayList<>();
            for (long minute = start; minute + step <= end; minute += step) {
                windows.add(new TradeWindow(LocalTime.ofSecondOfDay(minute * 60),
                        LocalTime.ofSecondOfDay((minute + step) * 60)));
            }
            return List.copyOf(windows);
        }
    }
}
