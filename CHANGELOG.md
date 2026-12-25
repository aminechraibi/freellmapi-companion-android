# Changelog

All notable changes to **FreeLLMAPI Companion** are documented in this file.

## [1.0.3] - 2026-12-25

### Fixed
- **Release startup crash (`NoSuchMethodException: androidx.work.impl.WorkDatabase_Impl.<init> []`):** `room-runtime:2.6.1`'s consumer ProGuard rules keep classes extending `RoomDatabase` without explicitly keeping their no-arg constructor, allowing R8 full mode (AGP 9.1.1) to strip `WorkDatabase_Impl.<init>()` while keeping the class shell. Added targeted keep rules in `app/proguard-rules.pro` for `RoomDatabase`, `WorkDatabase_Impl`, `WorkDatabase_AutoMigration_*_Impl`, `androidx.startup.Initializer`, `WorkManagerInitializer`, and `InputMerger` constructors while keeping R8 minification and resource shrinking enabled.
- **Widget queue reliability:** Retains all v1.0.2 serialized FIFO queue, deduplication, Stop-during-Start cancellation, and background-restriction fallback improvements.

### Testing & CI
- Added `ReleaseStartupInstrumentedTest` verifying reflective `WorkDatabase_Impl` and `WorkManagerInitializer` instantiation, real WorkManager database round-trip enqueue/query/cancel, `MainActivity` cold start, and widget queue stop-during-start behavior on device.
- Added automated `dexdump` bytecode verification in both `.github/workflows/ci.yml` and `.github/workflows/release.yml` confirming required `<init>` constructors survive R8 shrinking.
- Added headless Android emulator cold-start smoke tests to `.github/workflows/ci.yml` (ephemeral-signed release APK) and as a mandatory pre-publish gate in `.github/workflows/release.yml` (testing the exact signed release APK before uploading/publishing).

## [1.0.2] - 2026-12-25

### Fixed
- **Strict Termux service dispatch:** Removed the always-true `|| true` check in `RealTermuxGateway` so a `null` return from `startService()` properly reports `ERR_DISPATCH_FAILED` and cleans up pending intents/callbacks.
- **Serialized, deduplicating widget commands:** Replaced `ExistingWorkPolicy.KEEP` with a persistent FIFO `WidgetCommandQueue` and execution `Mutex`. Identical consecutive requests are deduplicated while meaningful subsequent commands (especially `Stop` during `Start`) are preserved and cooperatively interrupt startup polling instead of being dropped or cancelled by WorkManager chain failures.
- **Accurate WorkManager outcomes:** `WidgetCommandWorker` now returns `Result.success(data)` or `Result.failure(data)` reflecting the real server operation outcome and error state.
- **Background service restriction fallback:** Added `WidgetFallbackNotifier` to persist pending retry commands directly onto Glance widgets and post an actionable local notification (with optional `POST_NOTIFICATIONS` on Android 13+) when Android blocks starting Termux in the background.
- **Hardened release recovery:** `.github/workflows/release.yml` now checks all releases including drafts, verifies both expected `.apk` and `.apk.sha256` assets before skipping, and enforces strict tag-to-commit consistency via `git rev-list` and `target_commitish`.
- **Android 17 CI SDK setup:** Updated both `.github/workflows/ci.yml` and `.github/workflows/release.yml` to reuse the runner's pre-installed Android SDK and install the exact stable `platforms;android-37.0` and `build-tools;37.0.0` identifiers (fixing `Failed to find package 'platforms;android-37'`).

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
