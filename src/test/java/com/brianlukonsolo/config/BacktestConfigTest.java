package com.brianlukonsolo.config;

import com.brianlukonsolo.trade.TradeSchedule;
import com.brianlukonsolo.trade.TradeWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Properties;

import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.TUESDAY;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BacktestConfigTest {

    private final List<String> warnings = new ArrayList<>();

    @TempDir
    Path folder;

    @Test
    void loadsTheProjectConfigurationFile() {
        BacktestConfig config = BacktestConfig.load(Path.of("configuration.properties"), warnings);

        assertAll(
                () -> assertEquals(LocalDate.of(2017, 9, 25), config.dateFrom()),
                () -> assertEquals(LocalDate.of(2017, 9, 29), config.dateTo()),
                () -> assertEquals(LocalTime.of(8, 0), config.timeFrom()),
                () -> assertEquals(LocalTime.of(23, 59), config.timeTo()),
                () -> assertEquals(EnumSet.range(MONDAY, FRIDAY), config.days()),
                () -> assertEquals(new TradeSchedule.Interval(Duration.ofHours(1), LocalTime.of(8, 0), LocalTime.of(23, 59)),
                        config.schedule()),
                () -> assertEquals(5, config.priceDecimals()),
                () -> assertTrue(warnings.isEmpty(), warnings::toString));
    }

    @Test
    void onlyTheTradeDefinitionIsRequired() {
        BacktestConfig config = parse("tradeOpenedAtTime=09:00", "tradeClosedAtTime=10:00");

        assertAll(
                () -> assertEquals(LocalDate.MIN, config.dateFrom()),
                () -> assertEquals(LocalDate.MAX, config.dateTo()),
                () -> assertEquals(LocalTime.MIDNIGHT, config.timeFrom()),
                () -> assertEquals(LocalTime.of(23, 59), config.timeTo()),
                () -> assertEquals(EnumSet.allOf(DayOfWeek.class), config.days()),
                () -> assertEquals(0, config.volumeMin()),
                () -> assertEquals(0, config.volumeMax()),
                () -> assertEquals(new TradeSchedule.Fixed(new TradeWindow(LocalTime.of(9, 0), LocalTime.of(10, 0))),
                        config.schedule()));
    }

    @Test
    void withoutATradeDefinitionItExplainsWhatToSet() {
        ConfigException error = assertThrows(ConfigException.class, () -> parse("filterTime_start=08:00"));

        assertEquals(List.of("no trades defined: set tradeWindows, or tradeOpenedAtTime and tradeClosedAtTime, "
                        + "or consecutiveTradesWithInterval"),
                error.problems());
    }

    @Test
    void acceptsTwentyFourHundredAndSingleDigitHours() {
        BacktestConfig config = parse("filterTime_start=8:00", "filterTime_stop=24:00",
                "tradeOpenedAtTime=9:00", "tradeClosedAtTime=24:00");

        assertEquals(LocalTime.of(8, 0), config.timeFrom());
        assertEquals(LocalTime.of(23, 59), config.timeTo());
        assertEquals(new TradeWindow(LocalTime.of(9, 0), LocalTime.of(23, 59)), config.schedule().windows().getFirst());
    }

    @Test
    void dayNamesIgnoreCaseSpacingAndAcceptAbbreviations() {
        BacktestConfig config = parse("filterDays_specific= Monday , tue,FRI,,saturday ",
                "tradeOpenedAtTime=09:00", "tradeClosedAtTime=10:00");

        assertEquals(EnumSet.of(MONDAY, TUESDAY, FRIDAY, SATURDAY), config.days());
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "NONE", "0", "false", "off", "00:00", ""})
    void theseIntervalValuesMeanFixedMode(String value) {
        BacktestConfig config = parse("consecutiveTradesWithInterval=" + value,
                "tradeOpenedAtTime=09:00", "tradeClosedAtTime=10:00");

        assertInstanceOf(TradeSchedule.Fixed.class, config.schedule());
    }

    @Test
    void intervalModeIgnoresTheFixedTimes() {
        BacktestConfig config = parse("consecutiveTradesWithInterval=00:30",
                "filterTime_start=10:00", "filterTime_stop=12:00", "tradeOpenedAtTime=nonsense");

        assertEquals(4, config.schedule().windows().size());
    }

    @Test
    void volumeMaxOfZeroMeansNoUpperLimit() {
        BacktestConfig config = parse("filterVolume_min=50", "filterVolume_max=0",
                "tradeOpenedAtTime=09:00", "tradeClosedAtTime=10:00");

        assertEquals(50, config.volumeMin());
        assertEquals(0, config.volumeMax());
    }

    /// Regression: a missing or bad value used to surface as a NullPointerException
    /// deep inside the pipeline. Now every problem is reported up front, together.
    @Test
    void reportsEveryProblemAtOnce() {
        ConfigException error = assertThrows(ConfigException.class, () -> parse(
                "filterDate_start=2017-09-25",
                "filterTime_start=25:00",
                "filterDays_specific=monday,funday",
                "filterVolume_min=-1",
                "closePriceDecimalPlaces=50",
                "tradeOpenedAtTime=09:00", "tradeClosedAtTime=10:00"));

        assertEquals(List.of(
                "filterDate_start = '2017-09-25' is not a valid date in yyyy.MM.dd format",
                "filterTime_start = '25:00' is not a valid time in HH:mm format",
                "filterDays_specific contains 'funday', which is not a day of the week (use e.g. monday or mon)",
                "filterVolume_min = -1 must not be negative",
                "closePriceDecimalPlaces = 50 must be between 0 and 10"), error.problems());
    }

    @Test
    void rejectsRangesThatRunBackwards() {
        ConfigException error = assertThrows(ConfigException.class, () -> parse(
                "filterDate_start=2017.09.29", "filterDate_stop=2017.09.25",
                "filterTime_start=22:00", "filterTime_stop=02:00",
                "filterVolume_min=500", "filterVolume_max=100",
                "consecutiveTradesWithInterval=01:00"));

        assertEquals(3, error.problems().size(), error.problems()::toString);
        assertTrue(error.problems().get(1).contains("overnight time ranges are not supported"));
    }

    @Test
    void rejectsAFixedWindowOutsideTheTimeFilter() {
        ConfigException error = assertThrows(ConfigException.class, () -> parse(
                "filterTime_start=08:00", "filterTime_stop=17:00",
                "tradeOpenedAtTime=07:00", "tradeClosedAtTime=18:00"));

        assertEquals(List.of(
                "tradeOpenedAtTime (07:00) is outside the time filter 08:00-17:00, so no bar at that time is kept",
                "tradeClosedAtTime (18:00) is outside the time filter 08:00-17:00, so no bar at that time is kept"),
                error.problems());
    }

    @Test
    void rejectsAFixedWindowThatClosesBeforeItOpens() {
        ConfigException error = assertThrows(ConfigException.class,
                () -> parse("tradeOpenedAtTime=10:00", "tradeClosedAtTime=09:00"));

        assertEquals(List.of("tradeOpenedAtTime (10:00) must be before tradeClosedAtTime (09:00)"), error.problems());
    }

    @Test
    void rejectsAnIntervalLongerThanTheTimeFilter() {
        ConfigException error = assertThrows(ConfigException.class, () -> parse(
                "filterTime_start=08:00", "filterTime_stop=09:00", "consecutiveTradesWithInterval=02:00"));

        assertTrue(error.problems().getFirst().contains("so no window fits"), error.problems()::toString);
    }

    @Test
    void warnsAboutUnknownKeys() {
        parse("filterDate_strat=2017.09.25", "tradeOpenedAtTime=09:00", "tradeClosedAtTime=10:00");

        assertEquals(List.of("unknown configuration key 'filterDate_strat' is ignored (check the spelling)"), warnings);
    }

    /// Regression: the config used to be read from a hard-coded Windows-relative path
    /// (src\main\resources\...), so the app only worked from the repository root on Windows.
    @Test
    void loadsAConfigFileFromAnyLocation() throws IOException {
        Path file = folder.resolve("nested").resolve("my settings.properties");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "tradeOpenedAtTime=09:00\ntradeClosedAtTime=10:00\n");

        BacktestConfig config = BacktestConfig.load(file, warnings);

        assertEquals(1, config.schedule().windows().size());
    }

    @Test
    void tradeWindowsListAnyNumberOfWindowsInTimeOrder() {
        BacktestConfig config = parse("tradeWindows=14:00-15:30, 9:00 -> 10:00,11:00\u201312:00,09:30-10:30");

        assertEquals(new TradeSchedule.Custom(List.of(
                window("09:00", "10:00"), window("09:30", "10:30"), window("11:00", "12:00"), window("14:00", "15:30"))),
                config.schedule());
        assertEquals(List.of(window("09:00", "10:00"), window("09:30", "10:30"), window("11:00", "12:00"),
                window("14:00", "15:30")), config.schedule().windows(), "overlapping windows are allowed, in time order");
        assertTrue(warnings.isEmpty(), warnings::toString);
    }

    @Test
    void tradeWindowsReplaceTheSingleWindowAndSaySo() {
        BacktestConfig config = parse("tradeWindows=13:00-14:00", "tradeOpenedAtTime=09:00", "tradeClosedAtTime=10:00");

        assertEquals(List.of(window("13:00", "14:00")), config.schedule().windows());
        assertEquals(List.of("tradeOpenedAtTime and tradeClosedAtTime are ignored because tradeWindows is set"), warnings);
    }

    @Test
    void anIntervalWinsOverTradeWindowsUnlessItIsOff() {
        BacktestConfig interval = parse("tradeWindows=13:00-14:00", "consecutiveTradesWithInterval=01:00",
                "filterTime_start=08:00", "filterTime_stop=10:00");
        BacktestConfig off = parse("tradeWindows=13:00-14:00", "consecutiveTradesWithInterval=00:00");

        assertEquals(List.of(window("08:00", "09:00"), window("09:00", "10:00")), interval.schedule().windows());
        assertEquals(List.of(window("13:00", "14:00")), off.schedule().windows());
    }

    @Test
    void everyBadTradeWindowIsReportedByItsPosition() {
        ConfigException error = assertThrows(ConfigException.class, () -> parse(
                "filterTime_start=08:00",
                "tradeWindows=9-10, 11:00-10:00, 09:00-10:00, 09:00-10:00, 25:00-26:00, 07:00-08:00, 06:00-07:00, ,"));

        assertEquals(List.of(
                "tradeWindows: window 1 '9-10' is not written as HH:mm-HH:mm, for example 09:00-10:00",
                "tradeWindows: window 2 (11:00-10:00) must open before it closes; overnight windows are not supported",
                "tradeWindows: window 4 (09:00-10:00) is listed more than once",
                "tradeWindows: window 5 '25:00-26:00' has a time that does not exist; use 00:00 to 23:59",
                "tradeWindows: window 6 (07:00-08:00) opens outside the time filter 08:00-23:59, so no bar at that time is kept",
                "tradeWindows: window 7 (06:00-07:00) lies outside the time filter 08:00-23:59, so no bar at that time is kept"),
                error.problems());
    }

    @Test
    void aTradeWindowsListWithNothingInItIsAProblem() {
        ConfigException error = assertThrows(ConfigException.class, () -> parse("tradeWindows= , ,"));

        assertEquals(List.of("tradeWindows lists no windows: write them as HH:mm-HH:mm, separated by commas"),
                error.problems());
    }

    @Test
    void aMissingConfigFileIsAClearError() {
        ConfigException error = assertThrows(ConfigException.class,
                () -> BacktestConfig.load(folder.resolve("nope.properties"), warnings));

        assertTrue(error.getMessage().startsWith("configuration file not found:"), error.getMessage());
    }

    private static TradeWindow window(String open, String close) {
        return new TradeWindow(LocalTime.parse(open), LocalTime.parse(close));
    }

    private BacktestConfig parse(String... lines) {
        Properties properties = new Properties();
        for (String line : lines) {
            int equals = line.indexOf('=');
            properties.setProperty(line.substring(0, equals), line.substring(equals + 1));
        }
        return BacktestConfig.fromProperties(properties, warnings);
    }
}
