# FreeLLMAPI Companion for Android

An open-source, minimalist native Android app that manages an existing [FreeLLMAPI](https://github.com/tashfeenahmed/freellmapi) server running inside [Termux](https://termux.dev/) — with real status checks, local and LAN gateway controls, diagnostics, and customizable Jetpack Glance home-screen widgets.

> **Unofficial companion app:** This project is not affiliated with, endorsed by, or maintained by the FreeLLMAPI or Termux maintainers.

**Keywords:** FreeLLMAPI Android, Termux server manager, Android LLM gateway, Android AI API proxy, Termux custom widgets, OpenAI-compatible API on Android.

## Features

- **Termux Server Manager (no root, no embedded Node.js):** Uses the official Termux `RUN_COMMAND` Intent API to manage a dedicated `tmux` session.
- **Explicit Lifecycle State Machine:** Tracks `Unknown`, `Checking`, `Starting`, `Running`, `Partially Available`, `Stopping`, `Stopped`, `Error`, `Permission Required`, `Termux Unavailable`, and `Not Installed`.
- **Real Endpoint Verification:** Probes both the Dashboard (`http://localhost:5173`) and OpenAI-compatible API (`http://localhost:3001/v1/models`) and distinguishes connectivity, `401/403` auth requirements, and `5xx` provider issues.
- **Local & LAN Modes:** Dynamically detects the active Wi-Fi IPv4 address (no hardcoded IPs) and requires explicit consent before enabling LAN access.
- **Customizable Jetpack Glance Widgets:**
  - Compact `2×1` (status indicator, Start/Stop toggle, tap status to refresh)
  - Standard `4×2` (IP/API port, Start, Stop, Restart, Dashboard, last check)
  - Extended `4×3` (separate Dashboard & API status, LAN badge, Copy API URL, Refresh)
  - Individual `1×1` shortcuts (Start, Stop, Restart, Dashboard, Status)
  - System/Light/Dark themes, Material You dynamic colors, 5 accent presets, opacity, corner radius, density, and visibility toggles.
- **11-Step Guided Setup Wizard:** Detects Termux, `RUN_COMMAND` permission, `allow-external-apps=true`, Node.js, npm, Git, tmux, FreeLLMAPI directory, `package.json`, `node_modules`, scripts, and live connectivity. Offers confirmation-gated guided installs for missing Termux packages, `node_modules`, or upstream FreeLLMAPI with progress, error/retry, manual restriction fallback, and post-install connectivity verification — never overwriting existing installations, databases, credentials, or configs.
- **Optional Upstream Update Manager:** Checks Git status & upstream GitHub commits only when requested, blocks updates when local modifications exist, stops the server first, runs `git pull --ff-only`, and installs dependencies only when lock/package files change.
- **Redacted 500 KB Diagnostics:** Automatically strips API keys/tokens/passwords, deduplicates repeated errors, rotates oldest entries at 500 KB, and fetches bounded `tmux` output on demand.
- **Battery-Friendly by Design:** No permanent foreground service, no aggressive polling, manual/event-driven refresh by default, optional WorkManager periodic refresh (15 min minimum).

## Architecture

- **UI:** Kotlin, Jetpack Compose, Material 3, adaptive `NavigationBar` / `NavigationRail`
- **Widgets:** Jetpack Glance (`AppWidgetProvider` + `ActionCallback`s + instant `WidgetStateStore`)
- **State & Persistence:** MVVM (`MainViewModel` + `StateFlow`), `ServerRepository` with `Mutex` serialization, Jetpack DataStore
- **Integration & Networking:** `RealTermuxGateway` (`com.termux.RUN_COMMAND` + explicit non-exported `TermuxResultReceiver`), lightweight OkHttp client restricted to loopback/private LAN hosts for cleartext HTTP, dynamic `ConnectivityManager` IP observer

## Required Termux Setup

1. Install **Termux** from F-Droid or GitHub Releases (not Play Store).
2. Inside Termux, allow external command execution:
   ```sh
   mkdir -p ~/.termux
   echo "allow-external-apps=true" >> ~/.termux/termux.properties
   termux-reload-settings
   ```
3. Ensure dependencies exist:
   ```sh
   pkg update && pkg install -y nodejs-lts git tmux
   ```
4. If you don't already have FreeLLMAPI installed:
   ```sh
   git clone https://github.com/tashfeenahmed/freellmapi ~/freellmapi
   cd ~/freellmapi && npm install
   ```
5. Open **FreeLLMAPI Companion**, grant the **RUN_COMMAND** permission when prompted, and run the Setup Wizard.

## Permissions

| Permission | Purpose |
| --- | --- |
| `INTERNET` | Local/LAN HTTP health checks and user-requested upstream update checks |
| `ACCESS_NETWORK_STATE` | Detecting active Wi-Fi/Ethernet IPv4 address changes |
| `com.termux.permission.RUN_COMMAND` | Controlling FreeLLMAPI through Termux's official service |
| `POST_NOTIFICATIONS` *(optional, Android 13+)* | Alerting you with a one-tap retry notification when Android blocks a background widget action |

Zero storage, location, overlay, notification listener, or `QUERY_ALL_PACKAGES` permissions are requested.

## LAN Security

Enabling LAN mode runs your configured LAN startup command (default `npm run dev:lan`). Because local FreeLLMAPI instances may not enforce authentication by default, **only enable LAN mode on trusted private Wi-Fi networks**. The app never configures router port forwarding, public tunnels, or remote exposure.

## Troubleshooting

- **Permission Required / Timeout:** Confirm `allow-external-apps=true` in `~/.termux/termux.properties`, run `termux-reload-settings`, and grant the `RUN_COMMAND` permission in Android App Info.
- **Background widget restrictions (Android 12–17 / Samsung One UI):** Widget actions are queued and serialized via `WidgetCommandQueue` and executed in WorkManager (`WidgetCommandWorker`) outside the BroadcastReceiver window. If Android blocks starting Termux from the background, widgets display a **Tap to retry** prompt and (if notifications are enabled) an actionable alert opens the app to run the command in the foreground. Set both **Termux** and **FreeLLMAPI Companion** to **Unrestricted** battery usage to prevent blocks.
- **Local mode warning about LAN exposure:** The app actively checks whether the API is reachable on your Wi-Fi IPv4 address even when **Local only** is selected. Verify your backend startup script binds to `localhost` when you do not want LAN access.
- **Widgets not pinning automatically:** Long-press your home screen → **Widgets** → **FreeLLMAPI Companion**.

## Limitations

- Requires Termux installed from a compatible source (F-Droid / GitHub).
- Android WorkManager enforces a 15-minute minimum for periodic background checks; second-by-second live polling is intentionally not used to protect battery life.
- Automatic idle shutdown is disabled by default because upstream FreeLLMAPI does not expose a guaranteed active-stream telemetry endpoint across all versions.
- Local cleartext HTTP is limited at runtime to loopback (`localhost`, `127.0.0.1`, `::1`) and RFC-1918 private LAN addresses.

## Automated Releases & CI

See `.github/workflows/ci.yml` and `.github/workflows/release.yml`. Every push caches and SHA-512-verifies the Robolectric SDK jar with bounded retries, runs unit/Robolectric tests offline from that cache, runs Android Lint, builds R8-shrunk release APKs, runs a `dexdump` bytecode check verifying `WorkDatabase_Impl.<init>()` and other reflective constructors survived R8, performs a headless Android emulator cold-start smoke test on the **exact signed release APK**, and executes `ReleaseStartupInstrumentedTest` & `ExampleInstrumentedTest` via `adb shell am instrument`. Releases additionally verify `apksigner` signatures, attach SHA-256 checksums, enforce monotonic `versionCode` and tag-to-commit consistency, safely retry incomplete/draft releases missing either the `.apk` or `.apk.sha256` asset, and block publication if any smoke or instrumentation test fails. Add these repository secrets:
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

## Support

Found this useful? A coffee goes a long way.  
https://ko-fi.com/P5P21ZQGK2

If this companion helps your mobile AI workflow, please consider starring the repository!

## License

Licensed under the [MIT License](LICENSE). Credits to [FreeLLMAPI](https://github.com/tashfeenahmed/freellmapi) and [Termux](https://github.com/termux/termux-app).
