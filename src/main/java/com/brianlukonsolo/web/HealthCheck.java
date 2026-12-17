package com.brianlukonsolo.web;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;

/// Exits with 0 when the web app answers its health check, 1 otherwise.
///
/// Used as the Docker `HEALTHCHECK`, so the image needs no `curl` or shell:
///
/// ```
/// java -cp sobek-ii.jar com.brianlukonsolo.web.HealthCheck [url]
/// ```
public final class HealthCheck {

    private static final String DEFAULT_URL = "http://127.0.0.1:8080/api/health";
    private static final int TIMEOUT_MILLIS = 3000;

    private HealthCheck() {
    }

    public static void main(String[] args) {
        System.exit(isHealthy(args.length > 0 ? args[0] : DEFAULT_URL) ? 0 : 1);
    }

    static boolean isHealthy(String url) {
        try {
            HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
            connection.setConnectTimeout(TIMEOUT_MILLIS);
            connection.setReadTimeout(TIMEOUT_MILLIS);
            try {
                return connection.getResponseCode() == 200;
            } finally {
                connection.disconnect();
            }
        } catch (IOException | IllegalArgumentException _) {
            return false;
        }
    }
}
