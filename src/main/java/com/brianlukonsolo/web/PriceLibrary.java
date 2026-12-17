package com.brianlukonsolo.web;

import com.brianlukonsolo.Application;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/// The folder of CSV price files on the server that the web app lets people choose from.
///
/// Files are only ever looked up by the exact names [#list()] returns, so a request can
/// never reach a file outside the folder.
final class PriceLibrary {

    private static final Pattern DATE = Pattern.compile("\\d{4}\\.\\d{2}\\.\\d{2}");
    /// How much of the end of a file is read to find its last date.
    private static final int TAIL_BYTES = 4096;

    private final Path folder;

    PriceLibrary(Path folder) {
        this.folder = Objects.requireNonNull(folder, "folder").toAbsolutePath().normalize();
    }

    /// One price file in the library.
    ///
    /// @param name      file name, the identifier used by the API
    /// @param path      where it is
    /// @param size      size in bytes
    /// @param modified  last modification time
    /// @param firstDate date of the first bar (`yyyy.MM.dd`), or `null` if it cannot be read
    /// @param lastDate  date of the last bar (`yyyy.MM.dd`), or `null` if it cannot be read
    record Entry(String name, Path path, long size, Instant modified, String firstDate, String lastDate) {
    }

    Path folder() {
        return folder;
    }

    boolean available() {
        return Files.isDirectory(folder);
    }

    /// The `*.csv` files in the folder, sorted by name. Empty when the folder does not exist.
    List<Entry> list() {
        if (!available()) {
            return List.of();
        }
        try {
            return Application.findCsvFiles(folder).stream().map(PriceLibrary::describe).toList();
        } catch (IOException e) {
            throw new ApiException(500, "cannot read the price library " + folder + " (" + e.getMessage() + ")");
        }
    }

    /// The file called `name`.
    ///
    /// @throws ApiException if the library has no file with exactly that name
    Path resolve(String name) {
        return list().stream()
                .filter(entry -> entry.name().equals(name))
                .map(Entry::path)
                .findFirst()
                .orElseThrow(() -> new ApiException(400, "the price library has no file called '" + name + "'"));
    }

    private static Entry describe(Path file) {
        long size;
        Instant modified;
        try {
            size = Files.size(file);
            modified = Files.getLastModifiedTime(file).toInstant();
        } catch (IOException _) {
            size = -1;
            modified = null;
        }
        return new Entry(file.getFileName().toString(), file, size, modified, firstDate(file), lastDate(file));
    }

    /// The date at the start of the first non-blank line, or `null`.
    private static String firstDate(Path file) {
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) {
                    return dateAtStart(line);
                }
            }
        } catch (IOException _) {
            // unreadable or not UTF-8: the date range is simply unknown
        }
        return null;
    }

    /// The date at the start of the last non-blank line, or `null`. Reads only the file's tail.
    private static String lastDate(Path file) {
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long length = raf.length();
            int count = (int) Math.min(length, TAIL_BYTES);
            byte[] tail = new byte[count];
            raf.seek(length - count);
            raf.readFully(tail);
            String[] lines = new String(tail, StandardCharsets.UTF_8).split("\\R");
            for (int i = lines.length - 1; i >= 0; i--) {
                if (!lines[i].isBlank()) {
                    // The first line of the tail may be cut off; only trust it if it is the whole file.
                    return i == 0 && count < length ? null : dateAtStart(lines[i]);
                }
            }
        } catch (IOException _) {
            // the date range is simply unknown
        }
        return null;
    }

    private static String dateAtStart(String line) {
        String text = line.strip();
        if (!text.isEmpty() && text.charAt(0) == '﻿') {
            text = text.substring(1);
        }
        int comma = text.indexOf(',');
        String date = (comma < 0 ? text : text.substring(0, comma)).strip();
        return DATE.matcher(date).matches() ? date : null;
    }
}
