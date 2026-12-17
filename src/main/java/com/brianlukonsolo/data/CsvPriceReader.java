package com.brianlukonsolo.data;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads MetaTrader-style CSV price files with one bar per line and no header row:
///
/// ```
/// 2017.09.25,08:00,1.19329,1.19347,1.19323,1.19327,512
/// date      ,time ,open   ,high   ,low    ,close  ,volume
/// ```
///
/// - Any line ending works (`\n`, `\r\n` or `\r`), and blank lines are ignored.
/// - Every other line must be a valid bar. A bad line or a repeated timestamp stops
///   the file with a [PriceDataException] naming the file and line, because a
///   silently skipped bar would distort the results.
public final class CsvPriceReader {

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("uuuu.MM.dd").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("H:mm").withResolverStyle(ResolverStyle.STRICT);
    private static final int FIELD_COUNT = 7;
    private static final char BYTE_ORDER_MARK = '﻿';

    /// Reads every bar in `file`, in file order.
    ///
    /// @throws PriceDataException if the file cannot be read or holds an invalid line
    public List<PriceBar> read(Path file) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (CharacterCodingException e) {
            throw new PriceDataException(file.getFileName() + ": not a plain-text (ASCII/UTF-8) CSV file", e);
        } catch (IOException e) {
            throw new PriceDataException(file.getFileName() + ": cannot read file (" + e.getMessage() + ")", e);
        }
        return parse(file.getFileName().toString(), lines);
    }

    /// Parses already-split lines. `sourceName` is only used in error messages.
    public List<PriceBar> parse(String sourceName, List<String> lines) {
        List<PriceBar> bars = new ArrayList<>(lines.size());
        Map<LocalDateTime, Integer> lineOfTimestamp = new HashMap<>();

        for (int i = 0; i < lines.size(); i++) {
            int lineNumber = i + 1;
            String line = lines.get(i).strip();
            if (lineNumber == 1 && !line.isEmpty() && line.charAt(0) == BYTE_ORDER_MARK) {
                line = line.substring(1);
            }
            if (line.isEmpty()) {
                continue;
            }

            PriceBar bar = parseLine(sourceName, lineNumber, line);
            Integer firstSeenOn = lineOfTimestamp.putIfAbsent(LocalDateTime.of(bar.date(), bar.time()), lineNumber);
            if (firstSeenOn != null) {
                throw error(sourceName, lineNumber, "duplicate bar for %s %s (already on line %d)"
                        .formatted(DATE.format(bar.date()), bar.time(), firstSeenOn));
            }
            bars.add(bar);
        }
        return bars;
    }

    private static PriceBar parseLine(String sourceName, int lineNumber, String line) {
        String[] fields = line.split(",", -1);
        if (fields.length != FIELD_COUNT) {
            throw error(sourceName, lineNumber,
                    "expected 7 comma-separated fields (date,time,open,high,low,close,volume) but found "
                            + fields.length + ": \"" + line + "\"");
        }
        LocalDate date = parse(sourceName, lineNumber, "date (yyyy.MM.dd)", fields[0], s -> LocalDate.parse(s, DATE));
        LocalTime time = parse(sourceName, lineNumber, "time (HH:mm)", fields[1], s -> LocalTime.parse(s, TIME));
        BigDecimal open = parse(sourceName, lineNumber, "open price", fields[2], BigDecimal::new);
        BigDecimal high = parse(sourceName, lineNumber, "high price", fields[3], BigDecimal::new);
        BigDecimal low = parse(sourceName, lineNumber, "low price", fields[4], BigDecimal::new);
        BigDecimal close = parse(sourceName, lineNumber, "close price", fields[5], BigDecimal::new);
        long volume = parse(sourceName, lineNumber, "volume", fields[6], Long::parseLong);
        if (volume < 0) {
            throw error(sourceName, lineNumber, "volume must not be negative: " + volume);
        }
        return new PriceBar(date, time, open, high, low, close, volume);
    }

    private interface FieldParser<T> {
        T parse(String text);
    }

    private static <T> T parse(String sourceName, int lineNumber, String what, String raw, FieldParser<T> parser) {
        String text = raw.strip();
        try {
            return parser.parse(text);
        } catch (DateTimeParseException | NumberFormatException _) {
            throw error(sourceName, lineNumber, "invalid " + what + ": \"" + text + "\"");
        }
    }

    private static PriceDataException error(String sourceName, int lineNumber, String detail) {
        return new PriceDataException(sourceName + " line " + lineNumber + ": " + detail);
    }
}
