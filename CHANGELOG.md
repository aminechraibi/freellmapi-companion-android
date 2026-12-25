# Changelog

All notable changes to **FreeLLMAPI Companion** are documented in this file.

## [1.0.1] - 2026-12-25

### Fixed
- **Termux result normalization:** Properly treat Termux's `Activity.RESULT_OK` (`-1`) as no internal error and strictly require an explicit `exitCode == 0` (missing exit codes are no longer treated as success).
- **One-shot PendingIntents & cleanup:** Use `FLAG_ONE_SHOT` with unique explicit reply URIs and cancel both the `PendingIntent` and pending deferred result on timeout, cancellation, and dispatch failure.
- **Release & CI signing:** Read `KEY_ALIAS` from the environment with AI Studio's `"upload"` fallback; allow clean GitHub runners to build debug APKs without local AI Studio keystores.
- **Lifecycle-safe widget commands:** Route Start/Stop/Restart/Toggle/Refresh widget actions through WorkManager (`WidgetCommandWorker`) instead of long-running Glance `ActionCallback`s, and use native `actionStartActivity()` for opening the dashboard.
- **Fresh toggle state:** Refresh actual server status before executing Start/Stop toggles to prevent acting on stale widget state.
- **Graceful shutdown tree:** Recursively terminate all child and grandchild processes strictly inside the managed `tmux` session's pane PID tree without touching unrelated Termux processes.
- **Localhost & LAN verification:** Use `localhost` (instead of `127.0.0.1`) consistently in widgets and previews, and actively detect localhost-only vs LAN-exposed bindings.
- **Update safety:** Abort upstream updates immediately if graceful server shutdown fails; keep `restartServer` exiting early if the `tmux` session dies.
- **Repository cleanup:** Migrated Android `namespace` to `com.aminechraibi.freellmapicompanion`, removed unused KSP/Secrets/Google Services plugins and commented template dependencies, and switched hardcoded version strings to `BuildConfig.VERSION_NAME`.

### CI & Releases
- Added explicit Android SDK API 37 setup in GitHub Actions CI & release workflows.
- Added monotonic `versionCode` validation against previous tags, `apksigner` verification before publishing, and safe retries for incomplete/draft releases.

## [1.0.0] - 2026-12-25

### Added
- Initial release with native Compose UI, official Termux `RUN_COMMAND` integration, explicit lifecycle state machine, dynamic LAN mode, Glance widgets, 11-step setup wizard, upstream update manager, 500 KB redacted diagnostic logs, unit & Robolectric tests, and GitHub Actions workflows.
