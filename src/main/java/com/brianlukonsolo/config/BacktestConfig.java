package com.brianlukonsolo.config;

import com.brianlukonsolo.trade.TradeSchedule;
import com.brianlukonsolo.trade.TradeWindow;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Validated settings for one backtest run, read from a `.properties` file.
///
/// Every key is optional except the ones that define the trades. Blank values count as
/// "not set". See `README.md` for the full reference.
///
/// @param dateFrom      first date to include ([LocalDate#MIN] when not set)
/// @param dateTo        last date to include ([LocalDate#MAX] when not set)
/// @param timeFrom      first bar time to include
/// @param timeTo        last bar time to include
/// @param days          days of the week to include
/// @param volumeMin     minimum bar volume
/// @param volumeMax     maximum bar volume, or 0 for no upper limit
/// @param schedule      which windows to trade each day
/// @param priceDecimals decimal places used when printing prices
public record BacktestConfig(LocalDate dateFrom, LocalDate dateTo,
                             LocalTime timeFrom, LocalTime timeTo,
                             Set<DayOfWeek> days,
                             long volumeMin, long volumeMax,
                             TradeSchedule schedule,
                             int priceDecimals) {

    public static final String FILTER_DATE_START = "filterDate_start";
    public static final String FILTER_DATE_STOP = "filterDate_stop";
    public static final String FILTER_TIME_START = "filterTime_start";
    public static final String FILTER_TIME_STOP = "filterTime_stop";
    public static final String FILTER_VOLUME_MIN = "filterVolume_min";
    public static final String FILTER_VOLUME_MAX = "filterVolume_max";
    public static final String FILTER_DAYS = "filterDays_specific";
    public static final String TRADE_WINDOWS = "tradeWindows";
    public static final String TRADE_OPEN_TIME = "tradeOpenedAtTime";
    public static final String TRADE_CLOSE_TIME = "tradeClosedAtTime";
    public static final String TRADE_INTERVAL = "consecutiveTradesWithInterval";
    public static final String PRICE_DECIMALS = "closePriceDecimalPlaces";

    /// Every configuration key, in the order the README documents them.
    public static final List<String> KEYS = List.of(
            FILTER_DATE_START, FILTER_DATE_STOP, FILTER_TIME_START, FILTER_TIME_STOP,
            FILTER_DAYS, FILTER_VOLUME_MIN, FILTER_VOLUME_MAX,
            TRADE_WINDOWS, TRADE_OPEN_TIME, TRADE_CLOSE_TIME, TRADE_INTERVAL, PRICE_DECIMALS);

    private static final Set<String> KNOWN_KEYS = Set.copyOf(KEYS);
    private static final Set<String> INTERVAL_OFF = Set.of("none", "0", "false", "off", "no");

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("uuuu.MM.dd").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("H:mm").withResolverStyle(ResolverStyle.STRICT);
    /// One entry of [#TRADE_WINDOWS]: `09:00-10:00`, also written with `->`, an en dash or spaces.
    private static final Pattern WINDOW = Pattern.compile("(\\d{1,2}:\\d{2})\\s*(?:->|\u2192|\u2013|-)\\s*(\\d{1,2}:\\d{2})");
    private static final LocalTime END_OF_DAY = LocalTime.of(23, 59);
    private static final int DEFAULT_PRICE_DECIMALS = 5;
    private static final int MAX_PRICE_DECIMALS = 10;

    public BacktestConfig {
        Objects.requireNonNull(dateFrom, "dateFrom");
        Objects.requireNonNull(dateTo, "dateTo");
        Objects.requireNonNull(timeFrom, "timeFrom");
        Objects.requireNonNull(timeTo, "timeTo");
        Objects.requireNonNull(schedule, "schedule");
        days = Collections.unmodifiableSet(days.isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(days));
    }

    /// Reads and validates the configuration file at `file`.
    ///
    /// @param warnings receives a message for each key that is not recognised
    /// @throws ConfigException if the file cannot be read or any value is invalid
    public static BacktestConfig load(Path file, List<String> warnings) {
        if (!Files.isRegularFile(file)) {
            throw new ConfigException(List.of("configuration file not found: " + file.toAbsolutePath()));
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            throw new ConfigException(List.of("cannot read configuration file " + file.toAbsolutePath() + ": " + e.getMessage()));
        }
        return fromProperties(properties, warnings);
    }

    /// Builds a configuration from already-loaded properties.
    ///
    /// @param warnings receives a message for each key that is not recognised
    /// @throws ConfigException if any value is invalid
    public static BacktestConfig fromProperties(Properties properties, List<String> warnings) {
        Parser parser = new Parser(properties);

        for (String key : new TreeSet<>(properties.stringPropertyNames())) {
            if (!KNOWN_KEYS.contains(key)) {
                warnings.add("unknown configuration key '" + key + "' is ignored (check the spelling)");
            }
        }

        LocalDate dateFrom = parser.date(FILTER_DATE_START, LocalDate.MIN);
        LocalDate dateTo = parser.date(FILTER_DATE_STOP, LocalDate.MAX);
        LocalTime timeFrom = parser.time(FILTER_TIME_START, LocalTime.MIDNIGHT);
        LocalTime timeTo = parser.time(FILTER_TIME_STOP, END_OF_DAY);
        Set<DayOfWeek> days = parser.days(FILTER_DAYS);
        long volumeMin = parser.nonNegativeLong(FILTER_VOLUME_MIN, 0);
        long volumeMax = parser.nonNegativeLong(FILTER_VOLUME_MAX, 0);
        int priceDecimals = (int) parser.boundedLong(PRICE_DECIMALS, DEFAULT_PRICE_DECIMALS, 0, MAX_PRICE_DECIMALS);

        if (dateFrom.isAfter(dateTo)) {
            parser.problem("%s (%s) is after %s (%s)".formatted(
                    FILTER_DATE_START, DATE.format(dateFrom), FILTER_DATE_STOP, DATE.format(dateTo)));
        }
        if (timeFrom.isAfter(timeTo)) {
            parser.problem("%s (%s) is after %s (%s); overnight time ranges are not supported".formatted(
                    FILTER_TIME_START, timeFrom, FILTER_TIME_STOP, timeTo));
        }
        if (volumeMax != 0 && volumeMin > volumeMax) {
            parser.problem("%s (%d) is greater than %s (%d)".formatted(
                    FILTER_VOLUME_MIN, volumeMin, FILTER_VOLUME_MAX, volumeMax));
        }

        TradeSchedule schedule = parser.schedule(timeFrom, timeTo, warnings);

        parser.throwIfProblems();
        return new BacktestConfig(dateFrom, dateTo, timeFrom, timeTo, days, volumeMin, volumeMax, schedule, priceDecimals);
    }

    /// Parses an `H:mm` time of day. `24:00` means the end of the day and becomes 23:59.
    static LocalTime parseTimeOfDay(String text) {
        String value = text.strip();
        return value.equals("24:00") ? END_OF_DAY : LocalTime.parse(value, TIME);
    }

    /// Finds a day by its full English name or 3-letter abbreviation, ignoring case.
    static DayOfWeek parseDay(String text) {
        String name = text.strip().toUpperCase(Locale.ROOT);
        for (DayOfWeek day : DayOfWeek.values()) {
            if (day.name().equals(name) || (name.length() == 3 && day.name().startsWith(name))) {
                return day;
            }
        }
        throw new IllegalArgumentException("unknown day: " + text);
    }

    /// Reads individual values, remembering every problem instead of stopping at the first.
    private static final class Parser {
        private final Properties properties;
        private final List<String> problems = new ArrayList<>();

        Parser(Properties properties) {
            this.properties = properties;
        }

        void problem(String message) {
            problems.add(message);
        }

        void throwIfProblems() {
            if (!problems.isEmpty()) {
                throw new ConfigException(problems);
            }
        }

        /// The stripped value, or `null` when the key is absent or blank.
        String value(String key) {
            String raw = properties.getProperty(key);
            return raw == null || raw.isBlank() ? null : raw.strip();
        }

        LocalDate date(String key, LocalDate fallback) {
            String value = value(key);
            if (value == null) {
                return fallback;
            }
            try {
                return LocalDate.parse(value, DATE);
            } catch (DateTimeParseException _) {
                problem("%s = '%s' is not a valid date in yyyy.MM.dd format".formatted(key, value));
                return fallback;
            }
        }

        LocalTime time(String key, LocalTime fallback) {
            String value = value(key);
            if (value == null) {
                return fallback;
            }
            try {
                return parseTimeOfDay(value);
            } catch (DateTimeParseException _) {
                problem("%s = '%s' is not a valid time in HH:mm format".formatted(key, value));
                return fallback;
            }
        }

        Set<DayOfWeek> days(String key) {
            String value = value(key);
            Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
            if (value != null) {
                for (String part : value.split(",")) {
                    if (part.isBlank()) {
                        continue;
                    }
                    try {
                        days.add(parseDay(part));
                    } catch (IllegalArgumentException _) {
                        problem("%s contains '%s', which is not a day of the week (use e.g. monday or mon)"
                                .formatted(key, part.strip()));
                    }
                }
            }
            return days.isEmpty() ? EnumSet.allOf(DayOfWeek.class) : days;
        }

        long nonNegativeLong(String key, long fallback) {
            return boundedLong(key, fallback, 0, Long.MAX_VALUE);
        }

        long boundedLong(String key, long fallback, long min, long max) {
            String value = value(key);
            if (value == null) {
                return fallback;
            }
            try {
                long number = Long.parseLong(value);
                if (number < min || number > max) {
                    problem(max == Long.MAX_VALUE
                            ? "%s = %d must not be negative".formatted(key, number)
                            : "%s = %d must be between %d and %d".formatted(key, number, min, max));
                    return fallback;
                }
                return number;
            } catch (NumberFormatException _) {
                problem("%s = '%s' is not a whole number".formatted(key, value));
                return fallback;
            }
        }

        /// The interval wins when it is set; otherwise the listed windows, otherwise the single
        /// window from the opening and closing times.
        TradeSchedule schedule(LocalTime timeFrom, LocalTime timeTo, List<String> warnings) {
            String interval = value(TRADE_INTERVAL);
            boolean intervalMode = interval != null && !INTERVAL_OFF.contains(interval.toLowerCase(Locale.ROOT));
            return intervalMode
                    ? intervalSchedule(interval, timeFrom, timeTo, warnings)
                    : timesSchedule(timeFrom, timeTo, warnings);
        }

        private TradeSchedule timesSchedule(LocalTime timeFrom, LocalTime timeTo, List<String> warnings) {
            if (value(TRADE_WINDOWS) == null) {
                return fixedSchedule(timeFrom, timeTo);
            }
            if (value(TRADE_OPEN_TIME) != null || value(TRADE_CLOSE_TIME) != null) {
                warnings.add("%s and %s are ignored because %s is set".formatted(
                        TRADE_OPEN_TIME, TRADE_CLOSE_TIME, TRADE_WINDOWS));
            }
            return windowsSchedule(timeFrom, timeTo);
        }

        private TradeSchedule intervalSchedule(String interval, LocalTime timeFrom, LocalTime timeTo,
                                               List<String> warnings) {
            Duration length;
            try {
                LocalTime asTime = LocalTime.parse(interval, TIME);
                length = Duration.ofSeconds(asTime.toSecondOfDay());
            } catch (DateTimeParseException _) {
                problem("%s = '%s' is not a valid interval: use HH:mm (e.g. 01:00) or none".formatted(TRADE_INTERVAL, interval));
                return placeholderSchedule();
            }
            if (length.isZero()) {
                return timesSchedule(timeFrom, timeTo, warnings);
            }
            Duration available = Duration.between(timeFrom, timeTo);
            if (!timeFrom.isAfter(timeTo) && length.compareTo(available) > 0) {
                problem("%s = %s is longer than the time filter %s-%s, so no window fits".formatted(
                        TRADE_INTERVAL, interval, timeFrom, timeTo));
            }
            return new TradeSchedule.Interval(length, timeFrom, timeTo);
        }

        private TradeSchedule fixedSchedule(LocalTime timeFrom, LocalTime timeTo) {
            if (value(TRADE_OPEN_TIME) == null || value(TRADE_CLOSE_TIME) == null) {
                problem("no trades defined: set %s, or %s and %s, or %s".formatted(
                        TRADE_WINDOWS, TRADE_OPEN_TIME, TRADE_CLOSE_TIME, TRADE_INTERVAL));
                return placeholderSchedule();
            }
            LocalTime open = time(TRADE_OPEN_TIME, null);
            LocalTime close = time(TRADE_CLOSE_TIME, null);
            if (open == null || close == null) {
                return placeholderSchedule();
            }
            if (!open.isBefore(close)) {
                problem("%s (%s) must be before %s (%s)".formatted(TRADE_OPEN_TIME, open, TRADE_CLOSE_TIME, close));
                return placeholderSchedule();
            }
            requireInsideTimeFilter(TRADE_OPEN_TIME, open, timeFrom, timeTo);
            requireInsideTimeFilter(TRADE_CLOSE_TIME, close, timeFrom, timeTo);
            return new TradeSchedule.Fixed(new TradeWindow(open, close));
        }

        /// Reads [#TRADE_WINDOWS]: comma-separated `HH:mm-HH:mm` windows. Problems name the
        /// window by its position, counting only non-empty entries.
        private TradeSchedule windowsSchedule(LocalTime timeFrom, LocalTime timeTo) {
            List<TradeWindow> windows = new ArrayList<>();
            Set<TradeWindow> seen = new HashSet<>();
            int number = 0;
            for (String part : value(TRADE_WINDOWS).split(",")) {
                if (part.isBlank()) {
                    continue;
                }
                number++;
                String text = part.strip();
                Matcher matcher = WINDOW.matcher(text);
                if (!matcher.matches()) {
                    problem("%s: window %d '%s' is not written as HH:mm-HH:mm, for example 09:00-10:00"
                            .formatted(TRADE_WINDOWS, number, text));
                    continue;
                }
                LocalTime open;
                LocalTime close;
                try {
                    open = parseTimeOfDay(matcher.group(1));
                    close = parseTimeOfDay(matcher.group(2));
                } catch (DateTimeParseException _) {
                    problem("%s: window %d '%s' has a time that does not exist; use 00:00 to 23:59"
                            .formatted(TRADE_WINDOWS, number, text));
                    continue;
                }
                if (!open.isBefore(close)) {
                    problem("%s: window %d (%s-%s) must open before it closes; overnight windows are not supported"
                            .formatted(TRADE_WINDOWS, number, open, close));
                    continue;
                }
                TradeWindow window = new TradeWindow(open, close);
                if (!seen.add(window)) {
                    problem("%s: window %d (%s-%s) is listed more than once".formatted(TRADE_WINDOWS, number, open, close));
                    continue;
                }
                boolean opensOutside = open.isBefore(timeFrom) || open.isAfter(timeTo);
                boolean closesOutside = close.isBefore(timeFrom) || close.isAfter(timeTo);
                if (opensOutside || closesOutside) {
                    problem("%s: window %d (%s-%s) %s outside the time filter %s-%s, so no bar at that time is kept"
                            .formatted(TRADE_WINDOWS, number, open, close,
                                    opensOutside && closesOutside ? "lies" : opensOutside ? "opens" : "closes",
                                    timeFrom, timeTo));
                }
                windows.add(window);
            }
            if (number == 0) {
                problem("%s lists no windows: write them as HH:mm-HH:mm, separated by commas".formatted(TRADE_WINDOWS));
            }
            return windows.isEmpty() ? placeholderSchedule() : new TradeSchedule.Custom(windows);
        }

        private void requireInsideTimeFilter(String key, LocalTime time, LocalTime timeFrom, LocalTime timeTo) {
            if (time.isBefore(timeFrom) || time.isAfter(timeTo)) {
                problem("%s (%s) is outside the time filter %s-%s, so no bar at that time is kept"
                        .formatted(key, time, timeFrom, timeTo));
            }
        }

        /// Stand-in used only while collecting problems; never returned to callers.
        private static TradeSchedule placeholderSchedule() {
            return new TradeSchedule.Fixed(new TradeWindow(LocalTime.MIDNIGHT, END_OF_DAY));
        }
    }
}
