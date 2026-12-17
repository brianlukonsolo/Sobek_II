package com.brianlukonsolo.web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import java.util.zip.GZIPOutputStream;

/// The Sobek II web app: serves the browser interface and its JSON API.
///
/// Built on the JDK's own `com.sun.net.httpserver`, so the application still has no
/// third-party dependencies. Each request runs on its own virtual thread.
///
/// | Endpoint                     | Answer                                             |
/// |------------------------------|----------------------------------------------------|
/// | `GET /api/health`            | `{"status":"ok"}`, for container health checks     |
/// | `GET /api/info`              | name, version, Java version, upload limit          |
/// | `GET /api/library`           | the CSV files in the server's price folder         |
/// | `GET /api/defaults`          | the settings to start with                          |
/// | `POST /api/settings/import`  | reads `.properties` text into settings             |
/// | `POST /api/validate`         | checks settings, previews the trade windows        |
/// | `POST /api/backtest`         | runs a backtest; includes the text report          |
public final class WebServer implements AutoCloseable {

    /// Largest request body accepted: uploads travel inside the backtest request.
    public static final long DEFAULT_MAX_REQUEST_BYTES = 64L * 1024 * 1024;

    private static final String CONTENT_SECURITY_POLICY = String.join("; ",
            "default-src 'self'", "script-src 'self'", "style-src 'self'", "img-src 'self' data:",
            "font-src 'self'", "connect-src 'self'", "object-src 'none'", "base-uri 'none'",
            "form-action 'none'", "frame-ancestors 'none'");
    private static final Map<String, String> CONTENT_TYPES = Map.of(
            "html", "text/html; charset=utf-8",
            "css", "text/css; charset=utf-8",
            "js", "text/javascript; charset=utf-8",
            "svg", "image/svg+xml",
            "webp", "image/webp",
            "png", "image/png",
            "ico", "image/x-icon",
            "txt", "text/plain; charset=utf-8");
    private static final String JSON = "application/json; charset=utf-8";
    /// Plain names only: no `..`, no hidden files, no encoded characters.
    private static final Pattern STATIC_PATH = Pattern.compile("(/[A-Za-z0-9_-][A-Za-z0-9_.-]*)+");
    private static final int GZIP_THRESHOLD = 1024;

    private final HttpServer server;
    private final ExecutorService executor;
    private final BacktestApi api;
    private final long maxRequestBytes;
    private final CountDownLatch stopped = new CountDownLatch(1);
    private final Map<String, Optional<StaticFile>> staticFiles = new ConcurrentHashMap<>();

    private WebServer(HttpServer server, ExecutorService executor, BacktestApi api, long maxRequestBytes) {
        this.server = server;
        this.executor = executor;
        this.api = api;
        this.maxRequestBytes = maxRequestBytes;
    }

    /// Starts the web app.
    ///
    /// @param address     where to listen; port 0 picks a free port
    /// @param inputFolder the price library offered to the browser
    /// @param configFile  the settings the browser starts with; may not exist
    /// @throws IOException if the address cannot be used, e.g. the port is taken
    public static WebServer start(InetSocketAddress address, Path inputFolder, Path configFile) throws IOException {
        return start(address, inputFolder, configFile, DEFAULT_MAX_REQUEST_BYTES);
    }

    static WebServer start(InetSocketAddress address, Path inputFolder, Path configFile, long maxRequestBytes)
            throws IOException {
        if (address.isUnresolved()) {
            throw new IOException("unknown network address " + address.getHostString());
        }
        BacktestApi api = new BacktestApi(new PriceLibrary(inputFolder), configFile, maxRequestBytes);
        HttpServer httpServer = HttpServer.create(address, 0);
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        WebServer webServer = new WebServer(httpServer, executor, api, maxRequestBytes);
        httpServer.createContext("/", webServer::handle);
        httpServer.setExecutor(executor);
        httpServer.start();
        return webServer;
    }

    /// The port actually in use.
    public int port() {
        return server.getAddress().getPort();
    }

    /// The address to open in a browser on this machine.
    public String url() {
        InetAddress ip = server.getAddress().getAddress();
        String host = ip == null || ip.isAnyLocalAddress() || ip.isLoopbackAddress() ? "localhost" : ip.getHostAddress();
        return "http://" + (host.contains(":") ? "[" + host + "]" : host) + ":" + port() + "/";
    }

    /// Blocks until [#close()] is called.
    public void awaitStop() throws InterruptedException {
        stopped.await();
    }

    /// Stops accepting requests, lets running ones finish (up to a second) and releases the port.
    @Override
    public synchronized void close() {
        if (stopped.getCount() == 0) {
            return;
        }
        server.stop(1);
        executor.close();
        stopped.countDown();
    }

    // --- request handling ---------------------------------------------------

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getRawPath();
            try {
                if (path.startsWith("/api/")) {
                    sendJson(exchange, 200, route(exchange, path));
                } else {
                    serveStatic(exchange, path);
                }
            } catch (ApiException e) {
                sendError(exchange, e.status(), e.getMessage(), e.problems());
            } catch (Json.JsonException e) {
                sendError(exchange, 400, "the request is not valid JSON: " + e.getMessage(), List.of());
            } catch (RuntimeException e) {
                System.err.println(Instant.now() + " Unexpected error for " + exchange.getRequestMethod() + " " + path);
                e.printStackTrace(System.err);
                sendError(exchange, 500, "unexpected server error; the server log has the details", List.of());
            }
        }
    }

    private Object route(HttpExchange exchange, String path) throws IOException {
        return switch (path) {
            case "/api/health" -> {
                requireMethod(exchange, "GET");
                yield Map.of("status", "ok");
            }
            case "/api/info" -> {
                requireMethod(exchange, "GET");
                yield api.info();
            }
            case "/api/library" -> {
                requireMethod(exchange, "GET");
                yield api.library();
            }
            case "/api/defaults" -> {
                requireMethod(exchange, "GET");
                yield api.defaults();
            }
            case "/api/settings/import" -> {
                requireMethod(exchange, "POST");
                yield api.importSettings(new String(readBody(exchange), StandardCharsets.UTF_8));
            }
            case "/api/validate" -> {
                requireMethod(exchange, "POST");
                yield api.validate(jsonBody(exchange));
            }
            case "/api/backtest" -> {
                requireMethod(exchange, "POST");
                yield api.backtest(jsonBody(exchange));
            }
            default -> throw new ApiException(404, "there is no API endpoint " + path);
        };
    }

    private static void requireMethod(HttpExchange exchange, String method) {
        if (!exchange.getRequestMethod().equals(method)) {
            exchange.getResponseHeaders().set("Allow", method);
            throw new ApiException(405, exchange.getRequestMethod() + " is not supported here; use " + method);
        }
    }

    private Map<String, Object> jsonBody(HttpExchange exchange) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        String mediaType = contentType == null ? "" : contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        if (!mediaType.equals("application/json")) {
            throw new ApiException(415, "send the request as application/json");
        }
        Object body = Json.parse(new String(readBody(exchange), StandardCharsets.UTF_8));
        if (!(body instanceof Map<?, ?> map)) {
            throw new ApiException(400, "the request must be a JSON object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> request = (Map<String, Object>) map;
        return request;
    }

    private byte[] readBody(HttpExchange exchange) throws IOException {
        String declared = exchange.getRequestHeaders().getFirst("Content-Length");
        if (declared != null) {
            try {
                if (Long.parseLong(declared.strip()) > maxRequestBytes) {
                    throw tooLarge();
                }
            } catch (NumberFormatException _) {
                throw new ApiException(400, "invalid Content-Length");
            }
        }
        int limit = (int) Math.min(Integer.MAX_VALUE - 16, maxRequestBytes + 1);
        byte[] body = exchange.getRequestBody().readNBytes(limit);
        if (body.length > maxRequestBytes) {
            throw tooLarge();
        }
        return body;
    }

    private ApiException tooLarge() {
        return new ApiException(413, "the request is larger than the %d MB limit; upload fewer or smaller files"
                .formatted(Math.max(1, maxRequestBytes / (1024 * 1024))));
    }

    // --- static files -------------------------------------------------------

    /// A file of the browser interface, loaded once from the jar.
    private record StaticFile(byte[] bytes, String contentType, String etag) {
    }

    private void serveStatic(HttpExchange exchange, String path) throws IOException {
        String method = exchange.getRequestMethod();
        if (!method.equals("GET") && !method.equals("HEAD")) {
            exchange.getResponseHeaders().set("Allow", "GET, HEAD");
            sendText(exchange, 405, "Method not allowed");
            return;
        }
        String name = path.equals("/") ? "/index.html" : path;
        Optional<StaticFile> file = STATIC_PATH.matcher(name).matches() && !name.contains("..")
                ? staticFiles.computeIfAbsent(name, WebServer::loadStaticFile)
                : Optional.empty();
        if (file.isEmpty()) {
            sendText(exchange, 404, "Not found");
            return;
        }
        StaticFile asset = file.get();
        String ifNoneMatch = exchange.getRequestHeaders().getFirst("If-None-Match");
        int status = asset.etag().equals(ifNoneMatch) ? 304 : 200;
        // no-cache: the browser keeps a copy but checks the ETag, so new versions show up at once.
        send(exchange, status, asset.contentType(), asset.bytes(), "no-cache", asset.etag());
    }

    private static Optional<StaticFile> loadStaticFile(String name) {
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String contentType = CONTENT_TYPES.get(extension);
        if (contentType == null) {
            return Optional.empty();
        }
        try (InputStream in = WebServer.class.getResourceAsStream("/web" + name)) {
            if (in == null) {
                return Optional.empty();
            }
            byte[] bytes = in.readAllBytes();
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            String etag = "\"" + HexFormat.of().formatHex(Arrays.copyOf(digest, 12)) + "\"";
            return Optional.of(new StaticFile(bytes, contentType, etag));
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + name + " from the application jar", e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    // --- responses ----------------------------------------------------------

    private static void sendJson(HttpExchange exchange, int status, Object body) throws IOException {
        send(exchange, status, JSON, Json.write(body).getBytes(StandardCharsets.UTF_8), "no-store", null);
    }

    private static void sendError(HttpExchange exchange, int status, String message, List<Object> problems)
            throws IOException {
        Map<String, Object> body = problems.isEmpty()
                ? Map.of("error", message)
                : Map.of("error", message, "problems", problems);
        sendJson(exchange, status, body);
    }

    private static void sendText(HttpExchange exchange, int status, String text) throws IOException {
        send(exchange, status, CONTENT_TYPES.get("txt"), text.getBytes(StandardCharsets.UTF_8), "no-store", null);
    }

    private static void send(HttpExchange exchange, int status, String contentType, byte[] body,
                             String cacheControl, String etag) throws IOException {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", contentType);
        headers.set("Cache-Control", cacheControl);
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Referrer-Policy", "no-referrer");
        headers.set("X-Frame-Options", "DENY");
        headers.set("Content-Security-Policy", CONTENT_SECURITY_POLICY);
        headers.set("Cross-Origin-Opener-Policy", "same-origin");
        headers.set("Cross-Origin-Resource-Policy", "same-origin");
        headers.set("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        if (etag != null) {
            headers.set("ETag", etag);
        }

        byte[] payload = body;
        boolean compressible = contentType.startsWith("text/") || contentType.startsWith("application/json")
                || contentType.startsWith("image/svg");
        if (compressible) {
            headers.set("Vary", "Accept-Encoding");
            if (body.length >= GZIP_THRESHOLD && acceptsGzip(exchange)) {
                payload = gzip(body);
                headers.set("Content-Encoding", "gzip");
            }
        }

        if (status == 304 || exchange.getRequestMethod().equals("HEAD")) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, payload.length == 0 ? -1 : payload.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(payload);
        }
    }

    private static boolean acceptsGzip(HttpExchange exchange) {
        String accepted = exchange.getRequestHeaders().getFirst("Accept-Encoding");
        return accepted != null && accepted.toLowerCase(Locale.ROOT).contains("gzip");
    }

    private static byte[] gzip(byte[] bytes) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(bytes.length / 4 + 64);
        try (GZIPOutputStream out = new GZIPOutputStream(buffer)) {
            out.write(bytes);
        }
        return buffer.toByteArray();
    }
}
