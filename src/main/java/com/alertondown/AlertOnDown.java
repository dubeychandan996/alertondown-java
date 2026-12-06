package com.alertondown;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.Callable;

/**
 * Zero-dependency Java 11+ SDK for AlertOnDown.com — global multi-ASN uptime monitoring,
 * dead-man's-switch cron heartbeats (/start, durationMs, /fail), deploy markers &amp; edge diagnostics.
 */
public final class AlertOnDown {
    public static final String VERSION = "1.0.0";
    public static final String DEFAULT_BASE_URL = "https://alertondown.com";

    private AlertOnDown() {}

    static String escapeJson(String input) {
        if (input == null) return "";
        StringBuilder sb = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    public static final class ApiException extends RuntimeException {
        private final int statusCode;

        public ApiException(String message, int statusCode) {
            super(message);
            this.statusCode = statusCode;
        }

        public int getStatusCode() {
            return statusCode;
        }
    }

    public static final class Heartbeat {
        private final String hbUrl;
        private final boolean swallowErrors;
        private final HttpClient http;
        private final Duration timeout;

        public Heartbeat(String tokenOrUrl) {
            this(tokenOrUrl, DEFAULT_BASE_URL, true, Duration.ofSeconds(10));
        }

        public Heartbeat(String tokenOrUrl, String baseUrl, boolean swallowErrors, Duration timeout) {
            String trimmed = tokenOrUrl == null ? "" : tokenOrUrl.trim().replaceAll("/+$", "");
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                this.hbUrl = trimmed;
            } else {
                String cleanBase = (baseUrl == null ? DEFAULT_BASE_URL : baseUrl).replaceAll("/+$", "");
                this.hbUrl = cleanBase + "/hb/" + trimmed;
            }
            this.swallowErrors = swallowErrors;
            this.timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
            this.http = HttpClient.newBuilder().connectTimeout(this.timeout).build();
        }

        public String getUrl() {
            return hbUrl;
        }

        public boolean start() {
            return send("/start", "{\"status\":\"start\"}");
        }

        public boolean ping(Long durationMs) {
            String json = durationMs == null
                    ? "{\"status\":\"ok\",\"exitCode\":0}"
                    : "{\"status\":\"ok\",\"exitCode\":0,\"durationMs\":" + Math.max(1L, durationMs) + "}";
            return send("", json);
        }

        public boolean fail(int exitCode, Long durationMs, String message) {
            int code = exitCode == 0 ? 1 : exitCode;
            StringBuilder sb = new StringBuilder();
            sb.append("{\"status\":\"fail\",\"exitCode\":").append(code);
            if (durationMs != null) {
                sb.append(",\"durationMs\":").append(Math.max(1L, durationMs));
            }
            if (message != null && !message.isEmpty()) {
                String trunc = message.length() > 500 ? message.substring(0, 500) : message;
                sb.append(",\"message\":\"").append(escapeJson(trunc)).append("\"");
            }
            sb.append("}");
            return send("/fail", sb.toString());
        }

        public <T> T wrap(Callable<T> task) throws Exception {
            start();
            long t0 = System.nanoTime();
            try {
                T result = task.call();
                long ms = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
                ping(ms);
                return result;
            } catch (Exception ex) {
                long ms = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
                fail(1, ms, ex.getClass().getSimpleName() + ": " + ex.getMessage());
                throw ex;
            }
        }

        public void wrap(Runnable task) {
            try {
                wrap(() -> {
                    task.run();
                    return null;
                });
            } catch (RuntimeException re) {
                throw re;
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }

        private boolean send(String suffix, String jsonBody) {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(hbUrl + suffix))
                        .timeout(timeout)
                        .header("Content-Type", "application/json")
                        .header("User-Agent", "alertondown-java/" + VERSION)
                        .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                        .build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() >= 200 && res.statusCode() < 300) {
                    return true;
                }
                if (!swallowErrors) {
                    throw new ApiException("Heartbeat HTTP " + res.statusCode(), res.statusCode());
                }
                return false;
            } catch (ApiException ex) {
                throw ex;
            } catch (IOException | InterruptedException ex) {
                if (ex instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                if (!swallowErrors) {
                    throw new ApiException(ex.getMessage(), 0);
                }
                return false;
            }
        }
    }

    public static final class Client {
        private final String apiKey;
        private final String baseUrl;
        private final Duration timeout;
        private final HttpClient http;

        public Client(String apiKey) {
            this(apiKey, DEFAULT_BASE_URL, Duration.ofSeconds(15));
        }

        public Client(String apiKey, String baseUrl, Duration timeout) {
            String resolved = (apiKey == null || apiKey.trim().isEmpty())
                    ? System.getenv("ALERTONDOWN_API_KEY")
                    : apiKey;
            this.apiKey = resolved == null ? "" : resolved.trim();
            this.baseUrl = (baseUrl == null ? DEFAULT_BASE_URL : baseUrl).replaceAll("/+$", "");
            this.timeout = timeout == null ? Duration.ofSeconds(15) : timeout;
            this.http = HttpClient.newBuilder().connectTimeout(this.timeout).build();
        }

        public String listMonitors() {
            return request("GET", "/api/v1/monitors", null, true);
        }

        public String recordDeploy(String title, String version, String environment) {
            StringBuilder sb = new StringBuilder();
            sb.append("{\"title\":\"").append(escapeJson(title)).append("\"");
            sb.append(",\"environment\":\"").append(escapeJson(environment == null ? "production" : environment)).append("\"");
            if (version != null && !version.isEmpty()) {
                sb.append(",\"version\":\"").append(escapeJson(version)).append("\"");
            }
            sb.append("}");
            return request("POST", "/api/v1/deploys", sb.toString(), true);
        }

        /** Run a zero-signup diagnostic ("http", "ssl", "dns", "blacklist", "headers", "redirects", "api", "port", "rdap"). */
        public String checkTool(String mode, String target) {
            String body = "{\"mode\":\"" + escapeJson(mode) + "\",\"target\":\"" + escapeJson(target) + "\"}";
            return request("POST", "/api/v1/tools/check", body, false);
        }

        private String request(String method, String path, String jsonBody, boolean auth) {
            if (auth && apiKey.isEmpty()) {
                throw new ApiException("Missing AlertOnDown API key (pass apiKey or set ALERTONDOWN_API_KEY)", 401);
            }
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + path))
                        .timeout(timeout)
                        .header("Accept", "application/json")
                        .header("User-Agent", "alertondown-java/" + VERSION);
                if (auth) {
                    builder.header("Authorization", "Bearer " + apiKey);
                }
                if ("POST".equals(method)) {
                    builder.header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(jsonBody == null ? "{}" : jsonBody));
                } else {
                    builder.GET();
                }
                HttpResponse<String> res = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() < 200 || res.statusCode() >= 300) {
                    throw new ApiException("AlertOnDown API HTTP " + res.statusCode() + ": " + res.body(), res.statusCode());
                }
                return res.body();
            } catch (ApiException ex) {
                throw ex;
            } catch (IOException | InterruptedException ex) {
                if (ex instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                throw new ApiException(ex.getMessage(), 0);
            }
        }
    }
}
