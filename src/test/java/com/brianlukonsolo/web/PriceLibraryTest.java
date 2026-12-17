package com.brianlukonsolo.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceLibraryTest {

    @TempDir
    Path folder;

    @Test
    void listsOnlyCsvFilesWithTheirDateRange() throws IOException {
        Files.writeString(folder.resolve("B.csv"), "﻿2017.09.20,08:00,1,1,1,1,1\r\n2017.09.29,23:55,1,1,1,1,1\r\n\r\n");
        Files.writeString(folder.resolve("A.CSV"), "2020.01.02,00:00,1,1,1,1,1\n");
        Files.writeString(folder.resolve("notes.txt"), "not prices");
        Files.createDirectory(folder.resolve("sub.csv"));

        List<PriceLibrary.Entry> files = new PriceLibrary(folder).list();

        assertEquals(List.of("A.CSV", "B.csv"), files.stream().map(PriceLibrary.Entry::name).toList());
        assertEquals("2020.01.02", files.get(0).firstDate());
        assertEquals("2020.01.02", files.get(0).lastDate());
        assertEquals("2017.09.20", files.get(1).firstDate());
        assertEquals("2017.09.29", files.get(1).lastDate());
        assertTrue(files.get(1).size() > 0);
    }

    @Test
    void findsTheLastDateOfALargeFileFromItsTail() throws IOException {
        StringBuilder csv = new StringBuilder();
        for (int day = 1; day <= 28; day++) {
            for (int hour = 0; hour < 24; hour++) {
                csv.append("2021.02.%02d,%02d:00,1.1,1.1,1.1,1.1,100\n".formatted(day, hour));
            }
        }
        Files.writeString(folder.resolve("big.csv"), csv);

        PriceLibrary.Entry entry = new PriceLibrary(folder).list().getFirst();

        assertEquals("2021.02.01", entry.firstDate());
        assertEquals("2021.02.28", entry.lastDate());
    }

    @Test
    void unreadableDatesAreUnknownRatherThanAnError() throws IOException {
        Files.writeString(folder.resolve("odd.csv"), "date,time,open\nhello\n");

        PriceLibrary.Entry entry = new PriceLibrary(folder).list().getFirst();

        assertNull(entry.firstDate());
        assertNull(entry.lastDate());
    }

    @Test
    void resolvesOnlyExactNamesFromTheListing() throws IOException {
        Path libraryFolder = Files.createDirectory(folder.resolve("library"));
        Files.writeString(libraryFolder.resolve("EURUSD.csv"), "2017.09.25,08:00,1,1,1,1,1\n");
        Files.writeString(folder.resolve("outside.csv"), "secret");
        PriceLibrary library = new PriceLibrary(libraryFolder);

        assertEquals(libraryFolder.resolve("EURUSD.csv").toAbsolutePath().normalize(), library.resolve("EURUSD.csv"));
        for (String name : List.of("eurusd.csv", "../outside.csv", "..\\outside.csv",
                libraryFolder.resolve("EURUSD.csv").toString(), "", "EURUSD.csv/")) {
            ApiException e = assertThrows(ApiException.class, () -> library.resolve(name), name);
            assertEquals(400, e.status());
        }
    }

    @Test
    void aMissingFolderIsAnEmptyLibrary() {
        PriceLibrary library = new PriceLibrary(folder.resolve("missing"));

        assertFalse(library.available());
        assertTrue(library.list().isEmpty());
    }
}
