# Microservice Health Monitor

A dependency-free Java HTTP endpoint monitor for local development, smoke tests, and lightweight diagnostics. It combines the original one-shot CLI with a continuous monitoring server, browser dashboard, JSON API and Prometheus-compatible metrics.

## Quick start

Requirements: JDK 17 or later and a POSIX shell (macOS, Linux, WSL or Git Bash).

```sh
sh build.sh
java -jar build/health-monitor.jar --timeout-ms 3000 http://localhost:8080/actuator/health
java --add-modules jdk.httpserver -cp build/health-monitor.jar healthmonitor.MonitorServer examples/targets.conf 8088 15
```

Open http://127.0.0.1:8088 to view the dashboard. Configure targets that you own or are authorized to monitor. Example endpoints require a service running locally.

## Configuration and behavior

Each non-comment line contains NAME LIMIT_MS URL separated by whitespace. Names must be unique and use letters, numbers, underscores or hyphens. Up to 100 targets are supported. Checks run in a pool of eight workers, with a three-second request timeout and a configurable delay after each cycle (1–3600 seconds). HTTP 2xx responses are healthy; redirects are not followed; response bodies are not inspected. Latency measures response-header time. Two consecutive failed or slow checks open an incident; the next timely healthy check clears the alert. All counters are in memory and reset on restart.

The original CLI exits 0 if all checks are healthy, 1 for any failure, 2 for invalid usage, or 130 on interruption.

| Route | Purpose |
|---|---|
| / | Live dashboard (five-second refresh) |
| /api/status | JSON status and counters |
| /metrics | Prometheus text exposition |

Prometheus can scrape the monitor at 127.0.0.1:8088/metrics if it runs on the same host/network namespace. The monitor does not install Prometheus or Grafana.

## Tests

```sh
sh test.sh
```

Tests cover HTTP success, failure, redirect, timeout, redaction, CLI exit codes, configuration, incident transitions, metrics and dashboard/API HTTP routes. GitHub Actions runs the suite on pushes and pull requests.

## Security and limitations

The server binds to loopback only, has no authentication and is intended for local use. Do not expose it to the public internet. Only use trusted local configuration files; do not include secrets in endpoint URLs or labels. Endpoint URLs are omitted from dashboard and metrics output. There is no persistent history, notification delivery, distributed tracing or application-specific response validation. This is an early prototype, not a replacement for production monitoring.

## Development

The initial implementation and expansion were developed with AI assistance. There are no established adoption or download metrics. See CONTRIBUTING.md for development guidance and SECURITY.md for vulnerability reporting.

Potential future work: persistent history, configurable retry policies, OpenTelemetry integration, and deployment examples.

MIT license; see LICENSE.
