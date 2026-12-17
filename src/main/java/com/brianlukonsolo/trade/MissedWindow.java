package com.brianlukonsolo.trade;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/// A window that could not be traded on a date because the price file has no bar
/// at its opening and/or closing time. Reported instead of silently dropped.
///
/// @param date         the date with missing data
/// @param window       the window that was skipped
/// @param missingTimes the times that had no bar
public record MissedWindow(LocalDate date, TradeWindow window, List<LocalTime> missingTimes) {

    public MissedWindow {
        missingTimes = List.copyOf(missingTimes);
    }
}
