package com.brianlukonsolo;

import com.brianlukonsolo.config.BacktestConfig;
import com.brianlukonsolo.config.ConfigException;
import com.brianlukonsolo.data.PriceDataException;
import com.brianlukonsolo.report.BacktestResult;
import com.brianlukonsolo.report.ReportPrinter;
import com.brianlukonsolo.web.WebServer;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/// Command-line entry point: backtests every CSV price file in a folder and prints a report,
/// or with `--serve` starts the web app.
public final class Application {

    /// Everything went fine.
    public static final int EXIT_OK = 0;
    /// At least one price file could not be processed; the others were still reported.
    public static final int EXIT_DATA_ERROR = 1;
    /// Bad command-line options, configuration or input folder; nothing was tested.
    public static final int EXIT_USAGE_ERROR = 2;

    static final Path DEFAULT_CONFIG = Path.of("configuration.properties");
    static final Path DEFAULT_INPUT = Path.of("INPUTS");
    static final int DEFAULT_PORT = 8080;
    static final String DEFAULT_BIND = "127.0.0.1";

    static final String USAGE = """
            Usage: java -jar sobek-ii.jar [options]
                   java -jar sobek-ii.jar --serve [--port <number>] [--bind <address>] [options]

            Backtests time-of-day trades on every *.csv price file in the input folder
            and prints a report. With --serve, starts the Sobek II web app instead.

            Options:
              -c, --config <file>    configuration file (default: ./configuration.properties)
                                     with --serve: the settings the web app starts with
              -i, --input <folder>   folder holding the CSV price files (default: ./INPUTS)
                                     with --serve: the price library the web app offers
              -v, --verbose          also list every trade and every skipped window
              -s, --serve            start the web app at http://localhost:8080
              -p, --port <number>    web app port (default: 8080)
              -b, --bind <address>   network address the web app listens on (default:
                                     127.0.0.1, this computer only; 0.0.0.0 allows others)
              -h, --help             show this help and exit

            Exit codes: 0 success, 1 a price file could not be processed,
                        2 bad options, configuration or input folder, or the
                        web app could not start.
            """;

    private Application() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    /// Runs the tool and returns its exit code instead of exiting, so it can be tested.
    /// With `--serve` it only returns once the web app has stopped.
    public static int run(String[] args, PrintStream out, PrintStream err) {
        Options options;
        try {
            options = Options.parse(args);
        } catch (IllegalArgumentException e) {
            err.println("Error: " + e.getMessage());
            err.println();
            err.print(USAGE);
            return EXIT_USAGE_ERROR;
        }
        if (options.help()) {
            out.print(USAGE);
            return EXIT_OK;
        }
        if (options.serve()) {
            return serve(options, out, err);
        }

        List<String> warnings = new ArrayList<>();
        BacktestConfig config;
        try {
            config = BacktestConfig.load(options.config(), warnings);
        } catch (ConfigException e) {
            err.println("Configuration error (" + options.config() + "):");
            e.problems().forEach(problem -> err.println("  - " + problem));
            return EXIT_USAGE_ERROR;
        }
        warnings.forEach(warning -> err.println("Warning: " + warning));

        List<Path> csvFiles;
        try {
            csvFiles = findCsvFiles(options.input());
        } catch (IOException e) {
            err.println("Error: cannot read input folder " + options.input().toAbsolutePath() + " (" + e.getMessage() + ")");
            return EXIT_USAGE_ERROR;
        }
        if (csvFiles.isEmpty()) {
            err.println("Error: no .csv files found in " + options.input().toAbsolutePath().normalize());
            return EXIT_USAGE_ERROR;
        }

        ReportPrinter report = new ReportPrinter(out, config, options.verbose());
        report.printHeader(options.config(), options.input(), csvFiles.size());

        Backtester backtester = new Backtester(config);
        List<BacktestResult> results = new ArrayList<>();
        int failedFiles = 0;
        for (Path csvFile : csvFiles) {
            try {
                BacktestResult result = backtester.run(csvFile);
                report.printResult(result);
                results.add(result);
            } catch (PriceDataException e) {
                failedFiles++;
                err.println("Error: " + e.getMessage() + " -> file skipped");
            }
        }
        report.printSummary(results);
        return failedFiles == 0 ? EXIT_OK : EXIT_DATA_ERROR;
    }

    /// Runs the web app until the process is stopped (Ctrl+C or `docker stop`).
    private static int serve(Options options, PrintStream out, PrintStream err) {
        WebServer server;
        try {
            server = WebServer.start(new InetSocketAddress(options.bind(), options.port()),
                    options.input(), options.config());
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            err.println("Error: cannot start the web app on " + options.bind() + ":" + options.port()
                    + " (" + e.getMessage() + ")");
            return EXIT_USAGE_ERROR;
        }
        Runtime.getRuntime().addShutdownHook(Thread.ofPlatform().unstarted(server::close));

        Path input = options.input().toAbsolutePath().normalize();
        Path config = options.config().toAbsolutePath().normalize();
        out.println("Sobek II web app is running at " + server.url());
        out.println("  Price library : " + input + (Files.isDirectory(input) ? "" : " (missing: uploads only)"));
        out.println("  Settings      : " + (Files.isRegularFile(config) ? config : "built-in defaults (" + config + " not found)"));
        out.println("Press Ctrl+C to stop.");
        out.flush();
        try {
            server.awaitStop();
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            server.close();
        }
        return EXIT_OK;
    }

    /// The `*.csv` files directly inside `folder` (any letter case), sorted by name.
    public static List<Path> findCsvFiles(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            throw new IOException("not a folder");
        }
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        }
    }

    /// Parsed command-line options.
    record Options(Path config, Path input, boolean verbose, boolean help,
                   boolean serve, int port, String bind) {

        static Options parse(String[] args) {
            Path config = DEFAULT_CONFIG;
            Path input = DEFAULT_INPUT;
            boolean verbose = false;
            boolean help = false;
            boolean serve = false;
            Integer port = null;
            String bind = null;

            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                String name = arg.contains("=") ? arg.substring(0, arg.indexOf('=')) : arg;
                String inlineValue = arg.contains("=") ? arg.substring(arg.indexOf('=') + 1) : null;
                switch (name) {
                    case "-c", "--config" -> {
                        config = Path.of(inlineValue != null ? inlineValue : nextValue(args, ++i, name));
                    }
                    case "-i", "--input" -> {
                        input = Path.of(inlineValue != null ? inlineValue : nextValue(args, ++i, name));
                    }
                    case "-v", "--verbose" -> verbose = true;
                    case "-h", "--help" -> help = true;
                    case "-s", "--serve" -> serve = true;
                    case "-p", "--port" -> port = parsePort(inlineValue != null ? inlineValue : nextValue(args, ++i, name));
                    case "-b", "--bind" -> bind = inlineValue != null ? inlineValue : nextValue(args, ++i, name);
                    default -> throw new IllegalArgumentException(arg.startsWith("-")
                            ? "unknown option " + arg
                            : "unexpected argument " + arg + " (use --input to choose the folder)");
                }
            }
            if (!serve && (port != null || bind != null)) {
                throw new IllegalArgumentException("--port and --bind only apply to the web app; add --serve");
            }
            return new Options(config, input, verbose, help, serve,
                    port != null ? port : DEFAULT_PORT, bind != null ? bind : DEFAULT_BIND);
        }

        private static int parsePort(String text) {
            try {
                int port = Integer.parseInt(text.strip());
                if (port >= 0 && port <= 65535) {
                    return port;
                }
            } catch (NumberFormatException _) {
                // reported below
            }
            throw new IllegalArgumentException("--port needs a number from 1 to 65535, not " + text);
        }

        private static String nextValue(String[] args, int index, String option) {
            if (index >= args.length || args[index].startsWith("-")) {
                throw new IllegalArgumentException(option + " needs a value");
            }
            return args[index];
        }
    }
}
