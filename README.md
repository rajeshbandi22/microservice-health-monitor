# Microservice Health Monitor

A small, dependency-free Java CLI for checking HTTP endpoint availability. Useful for local development, smoke testing and CI checks, including Spring Boot Actuator health endpoints.

## Requirements

JDK 17+ and a POSIX shell (macOS, Linux, or Git Bash/WSL on Windows).

## Build and run

```sh
sh build.sh
java -jar build/health-monitor.jar --timeout-ms 3000 http://localhost:8080/actuator/health http://localhost:8081/health
```

Targets are checked sequentially. The program prints the argument position, status, time to response headers in milliseconds and any error type. Only 2xx responses count as healthy. Redirects are not followed. Response bodies are not inspected, so this does not validate application-specific health JSON. URLs are not printed to avoid exposing query parameters. Do not pass credentials or secrets in command-line arguments. Only check endpoints you are authorized to access.

Exit codes: 0 all healthy; 1 any target failed; 2 usage error; 130 interrupted. The default timeout is 3000 ms per request.

## Tests

```sh
sh test.sh
```

Tests use an in-process loopback HTTP server and check success, failures, redirects, malformed URLs, timeouts, CLI exit codes and output redaction. No external services are required.

## Project status

Early prototype developed with AI assistance. No adoption or download metrics have been established. This is a point-in-time HTTP checker, not a production monitoring system, and does not yet integrate with OpenTelemetry or Datadog.

Possible future improvements: structured JSON output, parallel checks, configuration files and optional metrics export. Contributions and issue reports are welcome.

## License

MIT (see LICENSE).
