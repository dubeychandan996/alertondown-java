package com.alertondown;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public final class AlertOnDownTest {
    private static void assertEq(Object expected, Object actual, String msg) {
        if ((expected == null && actual != null) || (expected != null && !expected.equals(actual))) {
            throw new AssertionError(msg + " — expected: " + expected + ", actual: " + actual);
        }
    }

    public static void main(String[] args) throws Exception {
        // 1. URL resolution
        AlertOnDown.Heartbeat h1 = new AlertOnDown.Heartbeat("hb_spring_job");
        assertEq("https://alertondown.com/hb/hb_spring_job", h1.getUrl(), "Token URL resolution");

        AlertOnDown.Heartbeat h2 = new AlertOnDown.Heartbeat("https://alertondown.com/hb/hb_custom/");
        assertEq("https://alertondown.com/hb/hb_custom", h2.getUrl(), "Full URL resolution");

        // 2. API key validation
        boolean threw = false;
        try {
            new AlertOnDown.Client("").recordDeploy("v1", "1.0.0", "production");
        } catch (AlertOnDown.ApiException ex) {
            threw = ex.getStatusCode() == 401;
        }
        assertEq(true, threw, "Missing API key throws 401 ApiException");

        // 3. End-to-end Heartbeat.wrap() against local HttpServer
        List<String> paths = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hb/", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            bodies.add(new String(reqBytes, StandardCharsets.UTF_8));
            byte[] resp = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            AlertOnDown.Heartbeat hb = new AlertOnDown.Heartbeat(
                    "hb_test", "http://127.0.0.1:" + port, false, Duration.ofSeconds(5));

            int out = hb.wrap(() -> 99);
            assertEq(99, out, "wrap returns callable result");
            assertEq(2, paths.size(), "start + success pings");
            assertEq("/hb/hb_test/start", paths.get(0), "first ping /start");
            assertEq("/hb/hb_test", paths.get(1), "second ping success");
            assertEq(true, bodies.get(1).contains("\"durationMs\":"), "includes durationMs");

            boolean failCaught = false;
            try {
                hb.wrap((Runnable) () -> { throw new IllegalStateException("pool exhausted"); });
            } catch (IllegalStateException expected) {
                failCaught = true;
            }
            assertEq(true, failCaught, "rethrows original exception");
            assertEq("/hb/hb_test/fail", paths.get(paths.size() - 1), "sends /fail on error");
            assertEq(true, bodies.get(bodies.size() - 1).contains("pool exhausted"), "includes failure message");
        } finally {
            server.stop(0);
        }

        System.out.println("ALL JAVA SDK TESTS PASSED (3/3)");
    }
}
