package healthmonitor;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

public final class HealthMonitorTest {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", exchange -> { exchange.sendResponseHeaders(200, -1); exchange.close(); });
        server.createContext("/error", exchange -> { exchange.sendResponseHeaders(503, -1); exchange.close(); });
        server.createContext("/redirect", exchange -> { exchange.getResponseHeaders().add("Location", "/ok"); exchange.sendResponseHeaders(302, -1); exchange.close(); });
        server.createContext("/slow", exchange -> { try { Thread.sleep(600); exchange.sendResponseHeaders(200, -1); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } finally { exchange.close(); } });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            var monitor = new HealthMonitor(Duration.ofSeconds(2));
            require(monitor.check(base + "/ok").healthy(), "200 should be healthy");
            require(monitor.check(base + "/error").status() == 503, "503 should be recorded");
            require(!monitor.check(base + "/error").healthy(), "503 should be unhealthy");
            require(monitor.check(base + "/redirect").status() == 302, "Redirect should not be followed");
            require(!monitor.check("file:///tmp/test").healthy(), "Non-HTTP URL should fail");
            require(!monitor.check("http://user:password@localhost/").healthy(), "Credentials should be rejected");
            var output = new ByteArrayOutputStream();
            try (var stream = new PrintStream(output)) {
                require(HealthMonitor.run(new String[]{base + "/ok?secret=hidden"}, stream, stream) == 0, "Healthy exit code");
                require(!output.toString().contains("hidden"), "Query parameters must not be printed");
                require(HealthMonitor.run(new String[]{base + "/error"}, stream, stream) == 1, "Unhealthy exit code");
                require(HealthMonitor.run(new String[]{"--timeout-ms", "0", base}, stream, stream) == 2, "Invalid timeout exit code");
            }
            var slow = new HealthMonitor(Duration.ofMillis(150)).check(base + "/slow");
            require(!slow.healthy() && slow.error() != null, "Slow endpoint should time out");
            System.out.println("All 11 checks passed.");
        } finally { server.stop(0); }
    }
}
