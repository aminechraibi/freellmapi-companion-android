# Security Policy

## Reporting a Vulnerability

Please report security issues privately via GitHub Security Advisories before disclosing publicly.

## Security Design

- **No arbitrary exported execution:** `TermuxResultReceiver` is `android:exported="false"` and only receives replies via explicit `PendingIntent` instances created inside the companion app.
- **Strict command validation:** User-configurable paths, session names, ports, and startup commands are validated against strict allowlists (`CommandValidator`) and POSIX-quoted before dispatch.
- **Scoped shutdowns:** Stopping the server sends `Ctrl-C` to the managed `tmux` session and only cleans up direct child PIDs of that pane—never global `pkill node`.
- **Host-restricted cleartext HTTP:** Runtime checks in `LocalHttpGatewayClient` allow cleartext HTTP exclusively to loopback (`localhost`, `127.0.0.1`, `::1`) and RFC-1918 / link-local private LAN addresses.
- **Credential redaction:** `DiagnosticLogger` redacts `Authorization` headers, API keys (`sk-...`, `AIza...`, etc.), and `password=`/`secret=` fields before writing logs.
- **No telemetry:** Zero analytics, ads, trackers, or third-party data collection.
- **Release signing hygiene:** CI decodes keystores from GitHub Actions secrets into temporary storage and removes them unconditionally in a cleanup step.
