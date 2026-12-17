package com.brianlukonsolo.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Real HTTP requests against a running server on a free port.
class WebServerTest {

    private static final long LIMIT = 64 * 1024;
    private static final String GOOD_CSV = """
            2017.09.25,08:00,1,1,1,1.10000,10
            2017.09.25,09:00,1,1,1,1.10050,10
            2017.09.25,10:00,1,1,1,1.10020,10
            """;

    @TempDir
    Path folder;

    private WebServer server;
    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void start() throws IOException {
        Path library = Files.createDirectory(folder.resolve("library"));
        Files.writeString(library.resolve("TEST.csv"), GOOD_CSV);
        Files.writeString(folder.resolve("secret.csv"), "not for the browser");
        server = WebServer.start(new InetSocketAddress("127.0.0.1", 0), library,
                folder.resolve("missing.properties"), LIMIT);
    }

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void servesTheInterfaceWithSecurityHeaders() throws Exception {
        HttpResponse<String> page = get("/");

        assertEquals(200, page.statusCode());
        assertEquals("text/html; charset=utf-8", header(page, "Content-Type"));
        assertTrue(page.body().startsWith("<!DOCTYPE html>"), page.body());
        assertTrue(header(page, "Content-Security-Policy").contains("script-src 'self'"));
        assertEquals("nosniff", header(page, "X-Content-Type-Options"));
        assertEquals("DENY", header(page, "X-Frame-Options"));
        assertEquals("no-referrer", header(page, "Referrer-Policy"));

        HttpResponse<String> script = get("/js/app.js");
        assertEquals(200, script.statusCode());
        assertEquals("text/javascript; charset=utf-8", header(script, "Content-Type"));
    }

    @Test
    void unchangedFilesAreRevalidatedWithAnETag() throws Exception {
        HttpResponse<String> first = get("/css/sobek.css");
        String etag = header(first, "ETag");

        HttpResponse<String> second = client.send(request("/css/sobek.css").header("If-None-Match", etag).build(),
                HttpResponse.BodyHandlers.ofString());

        assertEquals(304, second.statusCode());
        assertEquals("", second.body());
    }

    @Test
    void onlyInterfaceFilesCanBeReached() throws Exception {
        for (String path : List.of("/../secret.csv", "/%2e%2e/secret.csv", "/web/index.html", "/.hidden",
                "/com/brianlukonsolo/web/WebServer.class", "/configuration.properties", "/TEST.csv", "/nope.html")) {
            assertEquals(404, rawStatus(path), path);
        }
    }

    @Test
    void healthAndInfoAnswer() throws Exception {
        assertEquals(Map.of("status", "ok"), Json.parse(get("/api/health").body()));
        assertTrue(HealthCheck.isHealthy(server.url() + "api/health"));
        assertFalse(HealthCheck.isHealthy(server.url() + "api/nothing-here"));

        Map<?, ?> info = (Map<?, ?>) Json.parse(get("/api/info").body());
        assertEquals("Sobek II", info.get("name"));
        assertEquals(0, new java.math.BigDecimal(LIMIT).compareTo((java.math.BigDecimal) info.get("maxRequestBytes")));
    }

    @Test
    void libraryShowsOnlyTheChosenFolder() throws Exception {
        Map<?, ?> library = (Map<?, ?>) Json.parse(get("/api/library").body());

        List<?> files = (List<?>) library.get("files");
        assertEquals(1, files.size());
        assertEquals("TEST.csv", ((Map<?, ?>) files.getFirst()).get("name"));
    }

    @Test
    void backtestRoundTripWithGzip() throws Exception {
        String body = Json.write(Map.of(
                "config", Map.of("filterTime_start", "08:00", "filterTime_stop", "10:00",
                        "consecutiveTradesWithInterval", "01:00"),
                "library", List.of("TEST.csv"),
                "uploads", List.of(Map.of("name", "UP.csv", "content", GOOD_CSV))));

        HttpResponse<byte[]> response = client.send(request("/api/backtest")
                        .header("Content-Type", "application/json")
                        .header("Accept-Encoding", "gzip")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofByteArray());

        assertEquals(200, response.statusCode());
        assertEquals("gzip", header(response, "Content-Encoding"));
        assertEquals("no-store", header(response, "Cache-Control"));
        String json;
        try (InputStream in = new GZIPInputStream(new java.io.ByteArrayInputStream(response.body()))) {
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Map<?, ?> answer = (Map<?, ?>) Json.parse(json);
        assertEquals("ok", answer.get("status"));
        List<?> files = (List<?>) answer.get("files");
        assertEquals(List.of("TEST.csv", "UP.csv"), files.stream().map(f -> ((Map<?, ?>) f).get("name")).toList());
    }

    @Test
    void invalidSettingsAnswer422WithEveryProblem() throws Exception {
        HttpResponse<String> response = postJson("/api/backtest", Json.write(Map.of(
                "config", Map.of("filterTime_start", "25:00"), "library", List.of("TEST.csv"))));

        assertEquals(422, response.statusCode());
        Map<?, ?> answer = (Map<?, ?>) Json.parse(response.body());
        assertTrue(((String) answer.get("error")).contains("settings"), response.body());
        assertEquals(2, ((List<?>) answer.get("problems")).size(), response.body());
    }

    @Test
    void validateAndImportAnswer() throws Exception {
        HttpResponse<String> validated = postJson("/api/validate",
                "{\"config\":{\"tradeOpenedAtTime\":\"09:00\",\"tradeClosedAtTime\":\"10:00\"}}");
        assertEquals(200, validated.statusCode());
        assertEquals(true, ((Map<?, ?>) Json.parse(validated.body())).get("valid"));

        HttpResponse<String> imported = client.send(request("/api/settings/import")
                        .POST(HttpRequest.BodyPublishers.ofString("filterTime_start=07:30\n")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, imported.statusCode());
        Map<?, ?> values = (Map<?, ?>) ((Map<?, ?>) Json.parse(imported.body())).get("values");
        assertEquals("07:30", values.get("filterTime_start"));
    }

    @Test
    void badRequestsGetClearErrors() throws Exception {
        HttpResponse<String> wrongMethod = get("/api/backtest");
        assertEquals(405, wrongMethod.statusCode());
        assertEquals("POST", header(wrongMethod, "Allow"));

        HttpResponse<String> wrongType = client.send(request("/api/backtest")
                        .header("Content-Type", "text/plain").POST(HttpRequest.BodyPublishers.ofString("{}")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(415, wrongType.statusCode());

        HttpResponse<String> notJson = postJson("/api/backtest", "{\"config\":");
        assertEquals(400, notJson.statusCode());
        assertTrue(notJson.body().contains("not valid JSON"), notJson.body());

        HttpResponse<String> notAnObject = postJson("/api/validate", "[]");
        assertEquals(400, notAnObject.statusCode());

        HttpResponse<String> unknown = get("/api/nothing");
        assertEquals(404, unknown.statusCode());
        assertEquals("application/json; charset=utf-8", header(unknown, "Content-Type"));
    }

    @Test
    void oversizedRequestsAreRefused() throws Exception {
        String big = "{\"uploads\":[{\"name\":\"x.csv\",\"content\":\"" + "1".repeat((int) LIMIT) + "\"}]}";

        HttpResponse<String> response = postJson("/api/backtest", big);

        assertEquals(413, response.statusCode());
        assertTrue(response.body().contains("limit"), response.body());
    }

    @Test
    void closeReleasesThePort() throws Exception {
        int port = server.port();
        server.close();
        server.close(); // closing twice is harmless

        try (WebServer again = WebServer.start(new InetSocketAddress("127.0.0.1", port), folder, folder, LIMIT)) {
            assertEquals(port, again.port());
        }
    }

    // --- helpers ------------------------------------------------------------

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path));
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postJson(String path, String json) throws Exception {
        return client.send(request(path).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers().firstValue(name).orElse("");
    }

    /// Sends the path byte-for-byte, because HTTP clients tidy up `..` before sending.
    private int rawStatus(String path) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", server.port())) {
            OutputStream out = socket.getOutputStream();
            out.write(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String statusLine = new String(socket.getInputStream().readNBytes(12), StandardCharsets.US_ASCII);
            return Integer.parseInt(statusLine.substring(9, 12));
        }
    }
}
