package healthmonitor;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.io.IOException;
import java.io.PrintStream;

/** A dependency-free HTTP endpoint health checker. */
public final class HealthMonitor {
    public record Result(int status, long elapsedMillis, String error) {
        public boolean healthy() { return error == null && status >= 200 && status < 300; }
    }

    private final HttpClient client;
    private final Duration timeout;

    public HealthMonitor(Duration timeout) {
        if (timeout.isNegative() || timeout.isZero()) throw new IllegalArgumentException("Timeout must be positive");
        this.timeout = timeout;
        this.client = HttpClient.newBuilder().connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public Result check(String endpoint) throws InterruptedException {
        long start = System.nanoTime();
        try {
            URI uri = URI.create(endpoint);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new IllegalArgumentException("Expected HTTP(S) URL without credentials");
            }
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(timeout).GET().build();
            // Stop at response headers; do not read or retain response bodies.
            HttpResponse<java.io.InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body()) {
                return new Result(response.statusCode(), elapsed(start), null);
            }
        } catch (IOException | IllegalArgumentException e) {
            // Do not print exception messages, which may include sensitive URLs.
            return new Result(0, elapsed(start), e.getClass().getSimpleName());
        }
    }

    private static long elapsed(long start) { return (System.nanoTime() - start) / 1_000_000; }

    static int run(String[] args, PrintStream out, PrintStream err) throws InterruptedException {
        if (args.length == 0) {
            err.println("Usage: HealthMonitor [--timeout-ms N] URL [URL ...]");
            return 2;
        }
        int first = 0;
        long timeout = 3000;
        if (args[0].equals("--timeout-ms")) {
            try {
                if (args.length < 3) throw new IllegalArgumentException();
                timeout = Long.parseLong(args[1]);
                if (timeout <= 0 || timeout > 300_000) throw new IllegalArgumentException();
                first = 2;
            } catch (IllegalArgumentException e) {
                err.println("Provide a timeout between 1 and 300000 milliseconds and at least one URL.");
                return 2;
            }
        }
        var monitor = new HealthMonitor(Duration.ofMillis(timeout));
        boolean allHealthy = true;
        for (int i = first; i < args.length; i++) {
            Result r = monitor.check(args[i]);
            // Identify targets by argument position instead of exposing query parameters.
            out.printf("endpoint=%d healthy=%s status=%s elapsed_ms=%d%s%n", i - first + 1,
                    r.healthy(), r.status() == 0 ? "n/a" : r.status(), r.elapsedMillis(),
                    r.error() == null ? "" : " error=" + r.error());
            allHealthy &= r.healthy();
        }
        return allHealthy ? 0 : 1;
    }

    public static void main(String[] args) {
        try { System.exit(run(args, System.out, System.err)); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); System.exit(130); }
    }
}
