package com.brianlukonsolo.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvPriceReaderTest {

    private static final String LINE_1 = "2017.09.25,08:00,1.19329,1.19347,1.19323,1.19327,512";
    private static final String LINE_2 = "2017.09.25,08:05,1.19326,1.19330,1.19290,1.19300,433";

    private final CsvPriceReader reader = new CsvPriceReader();

    @TempDir
    Path folder;

    /// Regression: the old parser split only on "\r\n", so any file with Unix line
    /// endings (how git stores these CSVs) became one giant line and failed to parse.
    @ParameterizedTest(name = "line ending {index}")
    @ValueSource(strings = {"\r\n", "\n", "\r"})
    void readsFilesWithAnyLineEnding(String newline) throws IOException {
        Path file = write(LINE_1 + newline + LINE_2 + newline);

        List<PriceBar> bars = reader.read(file);

        assertEquals(2, bars.size());
        assertEquals(LocalTime.of(8, 5), bars.get(1).time());
    }

    @Test
    void parsesEveryFieldExactly() throws IOException {
        PriceBar bar = reader.read(write(LINE_1)).getFirst();

        assertAll(
                () -> assertEquals(LocalDate.of(2017, 9, 25), bar.date()),
                () -> assertEquals(LocalTime.of(8, 0), bar.time()),
                () -> assertEquals(new BigDecimal("1.19329"), bar.open()),
                () -> assertEquals(new BigDecimal("1.19347"), bar.high()),
                () -> assertEquals(new BigDecimal("1.19323"), bar.low()),
                // BigDecimal keeps the trailing digits a float would have lost.
                () -> assertEquals("1.19327", bar.close().toPlainString()),
                () -> assertEquals(512, bar.volume()));
    }

    @Test
    void ignoresBlankLinesSurroundingWhitespaceAndAByteOrderMark() throws IOException {
        Path file = write("﻿" + LINE_1 + "\n\n   \n " + LINE_2 + " \n\n");

        assertEquals(2, reader.read(file).size());
    }

    @Test
    void acceptsSingleDigitHours() throws IOException {
        PriceBar bar = reader.read(write("2017.09.25,9:00,1,1,1,1,1")).getFirst();

        assertEquals(LocalTime.of(9, 0), bar.time());
    }

    @Test
    void rejectsAWrongNumberOfFieldsAndNamesTheLine() throws IOException {
        Path file = write(LINE_1 + "\n2017.09.25,08:05,1.1,1.2,1.0\n");

        PriceDataException error = assertThrows(PriceDataException.class, () -> reader.read(file));

        assertTrue(error.getMessage().startsWith("prices.csv line 2: expected 7"), error.getMessage());
    }

    @Test
    void rejectsAnInvalidNumber() throws IOException {
        Path file = write("2017.09.25,08:00,1.1,abc,1.0,1.05,10");

        PriceDataException error = assertThrows(PriceDataException.class, () -> reader.read(file));

        assertTrue(error.getMessage().contains("line 1: invalid high price: \"abc\""), error.getMessage());
    }

    @Test
    void rejectsAnInvalidDate() throws IOException {
        Path file = write("2017-09-25,08:00,1,1,1,1,1");

        PriceDataException error = assertThrows(PriceDataException.class, () -> reader.read(file));

        assertTrue(error.getMessage().contains("invalid date"), error.getMessage());
    }

    @Test
    void rejectsAnImpossibleDate() throws IOException {
        Path file = write("2017.02.30,08:00,1,1,1,1,1");

        assertThrows(PriceDataException.class, () -> reader.read(file));
    }

    @Test
    void rejectsNegativeVolume() throws IOException {
        Path file = write("2017.09.25,08:00,1,1,1,1,-5");

        PriceDataException error = assertThrows(PriceDataException.class, () -> reader.read(file));

        assertTrue(error.getMessage().contains("volume must not be negative"), error.getMessage());
    }

    @Test
    void rejectsADuplicateTimestampAndNamesBothLines() throws IOException {
        Path file = write(LINE_1 + "\n" + LINE_2 + "\n" + LINE_1 + "\n");

        PriceDataException error = assertThrows(PriceDataException.class, () -> reader.read(file));

        assertTrue(error.getMessage().contains("line 3: duplicate bar for 2017.09.25 08:00 (already on line 1)"),
                error.getMessage());
    }

    @Test
    void reportsAMissingFileClearly() {
        PriceDataException error = assertThrows(PriceDataException.class,
                () -> reader.read(folder.resolve("missing.csv")));

        assertTrue(error.getMessage().startsWith("missing.csv: cannot read file"), error.getMessage());
    }

    @Test
    void reportsABinaryFileClearly() throws IOException {
        Path file = folder.resolve("binary.csv");
        Files.write(file, new byte[]{(byte) 0xFF, (byte) 0xFE, 0x00, (byte) 0xC3});

        PriceDataException error = assertThrows(PriceDataException.class, () -> reader.read(file));

        assertTrue(error.getMessage().contains("not a plain-text"), error.getMessage());
    }

    private Path write(String content) throws IOException {
        Path file = folder.resolve("prices.csv");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }
}
