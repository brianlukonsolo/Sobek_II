package com.brianlukonsolo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Runs the command-line tool the way a user would and checks what it prints.
class ApplicationTest {

    private static final String VALID_CONFIG = """
            filterTime_start=08:00
            filterTime_stop=11:00
            consecutiveTradesWithInterval=01:00
            """;
    private static final String GOOD_CSV = """
            2017.09.25,08:00,1,1,1,1.10000,10
            2017.09.25,09:00,1,1,1,1.10050,10
            2017.09.25,10:00,1,1,1,1.10020,10
            2017.09.25,11:00,1,1,1,1.10020,10
            """;

    @TempDir
    Path folder;

    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    private final ByteArrayOutputStream stderr = new ByteArrayOutputStream();

    @Test
    void reportsTotalsForTheSampleData() {
        int exitCode = run("--config", "configuration.properties", "--input", "INPUTS");

        assertEquals(Application.EXIT_OK, exitCode, err());
        assertTrue(out().contains("== CHFJPY.m5.csv"), out());
        assertTrue(out().contains("== EURUSD.m5.csv"), out());
        assertTrue(out().contains("back-to-back 01:00 windows from 08:00 to 23:59 (15 per day)"), out());
        assertTrue(out().contains("EURUSD.m5.csv                 75      42.7%      56.0%        0"), out());
        assertTrue(out().contains("CHFJPY.m5.csv                 75      54.7%      45.3%        0"), out());
        assertEquals("", err());
    }

    /// Regression: the app only worked when started from the repository root on Windows.
    @Test
    void worksWithConfigAndDataAnywhere() throws IOException {
        Path config = write("settings/my config.properties", VALID_CONFIG);
        Path input = Files.createDirectories(folder.resolve("data/prices"));
        Files.writeString(input.resolve("TEST.csv"), GOOD_CSV);

        int exitCode = run("-c", config.toString(), "-i", input.toString());

        assertEquals(Application.EXIT_OK, exitCode, err());
        assertTrue(out().contains("Trades: 3 | Skipped windows: 0"), out());
        assertTrue(out().contains("  Monday           3      1   33.3%      1   33.3%      1\n"), out());
        assertTrue(out().contains("  All days         3      1   33.3%      1   33.3%      1\n"), out());
    }

    @Test
    void verboseListsEachTrade() throws IOException {
        Path config = write("c.properties", VALID_CONFIG);
        Path input = Files.createDirectories(folder.resolve("in"));
        Files.writeString(input.resolve("TEST.csv"), GOOD_CSV);

        run("--config=" + config, "--input=" + input, "--verbose");

        assertTrue(out().contains("  2017.09.25 Mon 08:00 -> 09:00      1.10000      1.10050 up    WIN  LOSS\n"), out());
        assertTrue(out().contains("  2017.09.25 Mon 09:00 -> 10:00      1.10050      1.10020 down  LOSS WIN\n"), out());
        assertTrue(out().contains("  2017.09.25 Mon 10:00 -> 11:00      1.10020      1.10020 flat  FLAT FLAT\n"), out());
    }

    @Test
    void aBadFileIsReportedWhileTheOthersStillRun() throws IOException {
        Path config = write("c.properties", VALID_CONFIG);
        Path input = Files.createDirectories(folder.resolve("in"));
        Files.writeString(input.resolve("A_GOOD.csv"), GOOD_CSV);
        Files.writeString(input.resolve("B_BAD.csv"), "2017.09.25,08:00,1,1,1\n");

        int exitCode = run("-c", config.toString(), "-i", input.toString());

        assertEquals(Application.EXIT_DATA_ERROR, exitCode);
        assertTrue(out().contains("== A_GOOD.csv"), out());
        assertTrue(err().contains("B_BAD.csv line 1: expected 7"), err());
    }

    @Test
    void missingBarsAreCountedAndExplained() throws IOException {
        Path config = write("c.properties", VALID_CONFIG);
        Path input = Files.createDirectories(folder.resolve("in"));
        Files.writeString(input.resolve("GAP.csv"), GOOD_CSV.replace("2017.09.25,10:00,1,1,1,1.10020,10\n", ""));

        run("-c", config.toString(), "-i", input.toString(), "-v");

        assertTrue(out().contains("Skipped windows: 2"), out());
        assertTrue(out().contains("! 2017.09.25 Mon 09:00 -> 10:00 skipped: no bar at 10:00"), out());
    }

    @Test
    void onlyCsvFilesAreRead() throws IOException {
        Path config = write("c.properties", VALID_CONFIG);
        Path input = Files.createDirectories(folder.resolve("in"));
        Files.writeString(input.resolve("prices.CSV"), GOOD_CSV);
        Files.writeString(input.resolve("notes.txt"), "not prices");
        Files.writeString(input.resolve("Thumbs.db"), "junk");

        assertEquals(Application.EXIT_OK, run("-c", config.toString(), "-i", input.toString()), err());
        assertTrue(out().contains("(1 CSV file)"), out());
    }

    @Test
    void invalidConfigurationListsEveryProblemAndExitsWithTwo() throws IOException {
        Path config = write("bad.properties", "filterTime_start=8am\nfilterDays_specific=funday\n");

        int exitCode = run("-c", config.toString(), "-i", "INPUTS");

        assertEquals(Application.EXIT_USAGE_ERROR, exitCode);
        assertTrue(err().contains("filterTime_start = '8am' is not a valid time"), err());
        assertTrue(err().contains("'funday', which is not a day of the week"), err());
        assertTrue(err().contains("no trades defined"), err());
        assertEquals("", out());
    }

    @Test
    void missingConfigFileExitsWithTwo() {
        int exitCode = run("-c", folder.resolve("absent.properties").toString());

        assertEquals(Application.EXIT_USAGE_ERROR, exitCode);
        assertTrue(err().contains("configuration file not found"), err());
    }

    @Test
    void emptyOrMissingInputFolderExitsWithTwo() throws IOException {
        Path config = write("c.properties", VALID_CONFIG);
        Path empty = Files.createDirectories(folder.resolve("empty"));

        assertEquals(Application.EXIT_USAGE_ERROR, run("-c", config.toString(), "-i", empty.toString()));
        assertTrue(err().contains("no .csv files found"), err());

        assertEquals(Application.EXIT_USAGE_ERROR, run("-c", config.toString(), "-i", folder.resolve("nope").toString()));
        assertTrue(err().contains("cannot read input folder"), err());
    }

    @Test
    void unknownKeysProduceAWarningButStillRun() throws IOException {
        Path config = write("c.properties", VALID_CONFIG + "filterDate_strat=2017.09.25\n");
        Path input = Files.createDirectories(folder.resolve("in"));
        Files.writeString(input.resolve("TEST.csv"), GOOD_CSV);

        assertEquals(Application.EXIT_OK, run("-c", config.toString(), "-i", input.toString()));
        assertTrue(err().contains("Warning: unknown configuration key 'filterDate_strat'"), err());
    }

    @Test
    void helpPrintsUsage() {
        assertEquals(Application.EXIT_OK, run("--help"));
        assertTrue(out().startsWith("Usage: java -jar sobek-ii.jar"), out());
    }

    @Test
    void badOptionsPrintUsageAndExitWithTwo() {
        assertEquals(Application.EXIT_USAGE_ERROR, run("--frobnicate"));
        assertTrue(err().contains("unknown option --frobnicate"), err());

        assertEquals(Application.EXIT_USAGE_ERROR, run("--config"));
        assertTrue(err().contains("--config needs a value"), err());

        assertEquals(Application.EXIT_USAGE_ERROR, run("INPUTS"));
        assertTrue(err().contains("unexpected argument INPUTS"), err());
        assertFalse(err().isBlank());
    }

    @Test
    void webAppOptionsAreParsed() {
        Application.Options options = Application.Options.parse(
                new String[]{"--serve", "--port=9090", "-b", "0.0.0.0", "-i", "data"});

        assertTrue(options.serve());
        assertEquals(9090, options.port());
        assertEquals("0.0.0.0", options.bind());
        assertEquals(Path.of("data"), options.input());

        Application.Options defaults = Application.Options.parse(new String[]{"-s"});
        assertEquals(8080, defaults.port());
        assertEquals("127.0.0.1", defaults.bind(), "only this computer by default");
    }

    @Test
    void webAppOptionsNeedServeAndAValidPort() {
        assertEquals(Application.EXIT_USAGE_ERROR, run("--port", "9090"));
        assertTrue(err().contains("--port and --bind only apply to the web app; add --serve"), err());

        assertEquals(Application.EXIT_USAGE_ERROR, run("--serve", "--port", "99999"));
        assertTrue(err().contains("--port needs a number from 1 to 65535, not 99999"), err());

        assertEquals(Application.EXIT_USAGE_ERROR, run("--serve", "--port", "http"));
        assertTrue(err().contains("not http"), err());
    }

    @Test
    void serveExitsWithTwoWhenThePortIsTaken() throws IOException {
        try (java.net.ServerSocket taken = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            int exitCode = run("--serve", "--port", String.valueOf(taken.getLocalPort()));

            assertEquals(Application.EXIT_USAGE_ERROR, exitCode);
            assertTrue(err().contains("cannot start the web app on 127.0.0.1:" + taken.getLocalPort()), err());
        }
    }

    @Test
    void helpDescribesTheWebApp() {
        assertEquals(Application.EXIT_OK, run("--help"));
        assertTrue(out().contains("-s, --serve"), out());
        assertTrue(out().contains("-b, --bind <address>"), out());
    }

    private int run(String... args) {
        stdout.reset();
        stderr.reset();
        try (PrintStream out = new PrintStream(stdout, true, StandardCharsets.UTF_8);
             PrintStream err = new PrintStream(stderr, true, StandardCharsets.UTF_8)) {
            return Application.run(args, out, err);
        }
    }

    private Path write(String relativePath, String content) throws IOException {
        Path file = folder.resolve(relativePath);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }

    private String out() {
        return stdout.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private String err() {
        return stderr.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
