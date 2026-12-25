# Changelog

All notable changes to **FreeLLMAPI Companion** are documented in this file.

## [1.0.0] - 2026-12-25

### Added
- Native Android companion app built with Kotlin, Jetpack Compose, Material 3, and Jetpack Glance.
- Official Termux `RUN_COMMAND` integration using explicit `PendingIntent` replies to a non-exported `BroadcastReceiver`.
- Strict input validation (`CommandValidator`) for Termux paths, `tmux` session names, ports, and `npm run` commands.
- Explicit server state machine distinguishing Running, Partially Available, Auth Required (`401/403`), Provider Issue (`5xx`), Stale tmux sessions, Stopped, Permission Required, Termux Unavailable, and Not Installed.
- Dynamic Wi-Fi / LAN IPv4 detection with explicit LAN security consent dialog.
- Responsive Jetpack Glance widgets: Compact `2×1`, Standard `4×2`, Extended `4×3`, and five `1×1` quick-action tiles with full theme, accent, opacity, corner radius, density, and visibility customization.
- 11-step interactive Setup Wizard with copyable manual commands and opt-in FreeLLMAPI installation.
- Optional upstream FreeLLMAPI update manager with local modification guard and recovery hints.
- Redacted, deduplicated, 500 KB size-capped diagnostic ring buffer and on-demand `tmux` output viewer.
- Optional WorkManager periodic status checks (disabled by default; manual/event-driven).
- Unit tests and Robolectric tests covering validation, logging, state machine, concurrency, Termux intents, widget persistence, and HTTP host filtering.
- GitHub Actions CI and automated signed release workflows.
