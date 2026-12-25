#!/usr/bin/env bash
set -euo pipefail

APP_PKG="com.aminechraibi.freellmapicompanion"
LAUNCHER_ACTIVITY=".MainActivity"
TEST_RUNNER="androidx.test.runner.AndroidJUnitRunner"
TEST_CLASSES="${APP_PKG}.ReleaseStartupInstrumentedTest,${APP_PKG}.ExampleInstrumentedTest"
RELEASE_APK=""
DEBUG_APK=""
TEST_APK=""
DEBUG_DIR=""
TEST_DIR=""
LOG_DIR="emulator-logs"
COLD_START_WAIT_SECONDS=6
BOOT_TIMEOUT_SECONDS=120

usage() {
  cat <<'EOF'
Usage: emulator-smoke-test.sh --release-apk <path> (--debug-apk <path> | --debug-dir <dir>) (--test-apk <path> | --test-dir <dir>) [options]

Options:
  --release-apk <path>    Exact signed release APK for cold-start verification (required)
  --debug-apk <path>      Debug target APK for instrumentation tests
  --debug-dir <dir>       Directory containing exactly one debug APK
  --test-apk <path>       Instrumentation test APK (androidTest)
  --test-dir <dir>        Directory containing exactly one instrumentation test APK
  --package <name>        Application package ID (default: com.aminechraibi.freellmapicompanion)
  --activity <name>       Launcher activity class name (default: .MainActivity)
  --runner <name>         Instrumentation runner class (default: androidx.test.runner.AndroidJUnitRunner)
  --test-classes <csv>    Comma-separated instrumentation test classes
  --log-dir <dir>         Output directory for diagnostic logs (default: emulator-logs)
  --wait-seconds <n>      Seconds to wait after cold start before checking process (default: 6)
EOF
}

while [ "$#" -gt 0 ]; do
  case "$1" in
    --release-apk)
      RELEASE_APK="${2:-}"
      shift 2
      ;;
    --debug-apk)
      DEBUG_APK="${2:-}"
      shift 2
      ;;
    --debug-dir)
      DEBUG_DIR="${2:-}"
      shift 2
      ;;
    --test-apk)
      TEST_APK="${2:-}"
      shift 2
      ;;
    --test-dir)
      TEST_DIR="${2:-}"
      shift 2
      ;;
    --package)
      APP_PKG="${2:-}"
      shift 2
      ;;
    --activity)
      LAUNCHER_ACTIVITY="${2:-}"
      shift 2
      ;;
    --runner)
      TEST_RUNNER="${2:-}"
      shift 2
      ;;
    --test-classes)
      TEST_CLASSES="${2:-}"
      shift 2
      ;;
    --log-dir)
      LOG_DIR="${2:-}"
      shift 2
      ;;
    --wait-seconds)
      COLD_START_WAIT_SECONDS="${2:-}"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "::error::Unknown argument: $1" >&2
      usage >&2
      exit 2
      ;;
  esac
done

EMULATOR_READY=0

mkdir -p "$LOG_DIR"

collect_diagnostics_on_exit() {
  local exit_code=$?
  if [ "$EMULATOR_READY" -eq 1 ] && command -v adb >/dev/null 2>&1; then
    local adb_cmd=(adb)
    if command -v timeout >/dev/null 2>&1; then
      adb_cmd=(timeout 10 adb)
    fi
    "${adb_cmd[@]}" shell pm list packages freellmapi >"$LOG_DIR/installed-packages.txt" 2>&1 || true
    if [ "$exit_code" -ne 0 ]; then
      echo "=== Emulator smoke test failed (exit=${exit_code}); capturing fallback diagnostics in ${LOG_DIR} ==="
      "${adb_cmd[@]}" logcat -d -b crash -b main -b system >"$LOG_DIR/final-logcat.txt" 2>&1 || true
      "${adb_cmd[@]}" shell dumpsys activity processes "$APP_PKG" >"$LOG_DIR/process-dumpsys.txt" 2>&1 || true
    fi
  fi
  exit "$exit_code"
}
trap collect_diagnostics_on_exit EXIT

resolve_single_apk() {
  local dir="$1"
  local label="$2"
  if [ ! -d "$dir" ]; then
    echo "::error::${label} directory does not exist: ${dir}" >&2
    exit 1
  fi
  local matches=()
  while IFS= read -r line; do
    matches+=("$line")
  done < <(find "$dir" -maxdepth 2 -type f -name '*.apk' | sort)
  if [ "${#matches[@]}" -ne 1 ]; then
    echo "::error::Expected exactly 1 APK in ${dir} for ${label}, found ${#matches[@]}." >&2
    exit 1
  fi
  printf '%s\n' "${matches[0]}"
}

require_non_empty_file() {
  local path="$1"
  local label="$2"
  if [ -z "$path" ] || [ ! -s "$path" ]; then
    echo "::error::${label} is missing or empty: ${path}" >&2
    exit 1
  fi
}

if ! command -v adb >/dev/null 2>&1; then
  echo "::error::adb is not available on PATH." >&2
  exit 1
fi

if ! [[ "$APP_PKG" =~ ^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$ ]]; then
  echo "::error::Invalid application package ID: ${APP_PKG}" >&2
  exit 1
fi

if [ -z "$LAUNCHER_ACTIVITY" ] || ! [[ "$LAUNCHER_ACTIVITY" =~ ^\.?[a-zA-Z0-9_.$]+$ ]]; then
  echo "::error::Invalid launcher activity name: ${LAUNCHER_ACTIVITY}" >&2
  exit 1
fi

if [ -z "$TEST_RUNNER" ] || ! [[ "$TEST_RUNNER" =~ ^[a-zA-Z][a-zA-Z0-9_.]*$ ]]; then
  echo "::error::Invalid instrumentation runner: ${TEST_RUNNER}" >&2
  exit 1
fi

if [ -z "$TEST_CLASSES" ]; then
  echo "::error::--test-classes must not be empty." >&2
  exit 1
fi

if ! [[ "$COLD_START_WAIT_SECONDS" =~ ^[0-9]+$ ]] || [ "$COLD_START_WAIT_SECONDS" -lt 1 ]; then
  echo "::error::--wait-seconds must be a positive integer: ${COLD_START_WAIT_SECONDS}" >&2
  exit 1
fi

if [ -z "$DEBUG_APK" ] && [ -n "$DEBUG_DIR" ]; then
  DEBUG_APK="$(resolve_single_apk "$DEBUG_DIR" "debug APK")"
fi
if [ -z "$TEST_APK" ] && [ -n "$TEST_DIR" ]; then
  TEST_APK="$(resolve_single_apk "$TEST_DIR" "instrumentation test APK")"
fi

require_non_empty_file "$RELEASE_APK" "Release APK"
require_non_empty_file "$DEBUG_APK" "Debug APK"
require_non_empty_file "$TEST_APK" "Instrumentation test APK"

if [[ "$LAUNCHER_ACTIVITY" == .* ]]; then
  ACTIVITY_FQCN="${APP_PKG}${LAUNCHER_ACTIVITY}"
else
  ACTIVITY_FQCN="$LAUNCHER_ACTIVITY"
fi
TEST_PKG="${APP_PKG}.test"
COMPONENT="${APP_PKG}/${LAUNCHER_ACTIVITY}"
INSTRUMENTATION_COMPONENT="${TEST_PKG}/${TEST_RUNNER}"

echo "=== Validated inputs ==="
echo "Package:          ${APP_PKG}"
echo "Launcher:         ${COMPONENT} (${ACTIVITY_FQCN})"
echo "Runner:           ${INSTRUMENTATION_COMPONENT}"
echo "Test classes:     ${TEST_CLASSES}"
echo "Release APK:      ${RELEASE_APK}"
echo "Debug APK:        ${DEBUG_APK}"
echo "Test APK:         ${TEST_APK}"
echo "Log directory:    ${LOG_DIR}"

# Optional static APK metadata validation when aapt2/aapt is present on the runner.
SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
AAPT2=""
if [ -n "$SDK_ROOT" ] && [ -d "$SDK_ROOT/build-tools" ]; then
  AAPT2="$(find "$SDK_ROOT/build-tools" -type f -name aapt2 2>/dev/null | sort -V | tail -n1 || true)"
fi
if [ -n "$AAPT2" ]; then
  REL_BADGING="$("$AAPT2" dump badging "$RELEASE_APK" 2>/dev/null || true)"
  REL_PKG="$(printf '%s\n' "$REL_BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n1)"
  if [ -n "$REL_PKG" ] && [ "$REL_PKG" != "$APP_PKG" ]; then
    echo "::error::Release APK package '${REL_PKG}' does not match expected '${APP_PKG}'." >&2
    exit 1
  fi
  DBG_BADGING="$("$AAPT2" dump badging "$DEBUG_APK" 2>/dev/null || true)"
  DBG_PKG="$(printf '%s\n' "$DBG_BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n1)"
  if [ -n "$DBG_PKG" ] && [ "$DBG_PKG" != "$APP_PKG" ]; then
    echo "::error::Debug APK package '${DBG_PKG}' does not match expected '${APP_PKG}'." >&2
    exit 1
  fi
  TST_BADGING="$("$AAPT2" dump badging "$TEST_APK" 2>/dev/null || true)"
  TST_PKG="$(printf '%s\n' "$TST_BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n1)"
  if [ -n "$TST_PKG" ] && [ "$TST_PKG" != "$TEST_PKG" ]; then
    echo "::error::Test APK package '${TST_PKG}' does not match expected '${TEST_PKG}'." >&2
    exit 1
  fi
  echo "Verified APK package IDs with aapt2."
else
  echo "Note: aapt2 not found under ANDROID_SDK_ROOT/build-tools; continuing with runtime verification."
fi

# Wait until Android reports boot completed.
echo "=== Waiting for Android boot completion ==="
adb wait-for-device
BOOT_DEADLINE=$((SECONDS + BOOT_TIMEOUT_SECONDS))
while [ "$SECONDS" -lt "$BOOT_DEADLINE" ]; do
  BOOT_DONE="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  if [ "$BOOT_DONE" = "1" ]; then
    break
  fi
  sleep 2
done
if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" != "1" ]; then
  echo "::error::Emulator did not finish booting within ${BOOT_TIMEOUT_SECONDS}s." >&2
  exit 1
fi
EMULATOR_READY=1

adb shell input keyevent 82 >/dev/null 2>&1 || true
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true

{
  echo "model=$(adb shell getprop ro.product.model | tr -d '\r')"
  echo "sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
  echo "release=$(adb shell getprop ro.build.version.release | tr -d '\r')"
  echo "abi=$(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
  echo "fingerprint=$(adb shell getprop ro.build.fingerprint | tr -d '\r')"
} >"$LOG_DIR/device-info.txt" 2>&1 || true

echo "=== 1. Cold-start smoke test on exact signed release APK ==="
adb uninstall "$APP_PKG" >/dev/null 2>&1 || true
adb logcat -c
adb install -r "$RELEASE_APK" | tee "$LOG_DIR/release-install.txt"

RESOLVED_LAUNCHER="$(adb shell cmd package resolve-activity --brief "$APP_PKG" 2>/dev/null | tr -d '\r' | tail -n1 || true)"
echo "Resolved launcher activity: ${RESOLVED_LAUNCHER:-<none>}" | tee "$LOG_DIR/release-launcher.txt"
if [ -z "$RESOLVED_LAUNCHER" ] || [ "$RESOLVED_LAUNCHER" = "No activity found" ]; then
  echo "::error::Could not resolve launcher activity for ${APP_PKG} after installing release APK." >&2
  exit 1
fi
if [ "$RESOLVED_LAUNCHER" != "$COMPONENT" ] && [ "$RESOLVED_LAUNCHER" != "${APP_PKG}/${ACTIVITY_FQCN}" ]; then
  echo "::error::Resolved launcher '${RESOLVED_LAUNCHER}' does not match expected '${COMPONENT}'." >&2
  exit 1
fi

AM_START_OUT="$(adb shell am start -W -n "$COMPONENT" 2>&1)"
printf '%s\n' "$AM_START_OUT" | tee "$LOG_DIR/release-am-start.txt"
if printf '%s\n' "$AM_START_OUT" | grep -Eq "^Error:|Exception|does not exist"; then
  echo "::error::Failed to launch ${COMPONENT} on release APK." >&2
  exit 1
fi

sleep "$COLD_START_WAIT_SECONDS"

RELEASE_PID="$(adb shell pidof "$APP_PKG" 2>/dev/null | tr -d '\r' || true)"
adb logcat -d -b crash -b main -b system >"$LOG_DIR/release-logcat.txt" 2>&1 || true

FATAL_REGEX="FATAL EXCEPTION|AndroidRuntime.*FATAL|NoSuchMethodException|WorkDatabase_Impl|InitializationProvider|Unable to get provider"
if grep -Eq "$FATAL_REGEX" "$LOG_DIR/release-logcat.txt"; then
  echo "::error::Fatal startup crash detected in release APK logcat!" >&2
  grep -C 10 -E "$FATAL_REGEX" "$LOG_DIR/release-logcat.txt" | tee "$LOG_DIR/release-crash-summary.txt" || true
  exit 1
fi

if [ -z "$RELEASE_PID" ]; then
  echo "::error::Release APK process ${APP_PKG} is not running ${COLD_START_WAIT_SECONDS}s after cold start!" >&2
  tail -n 120 "$LOG_DIR/release-logcat.txt" || true
  exit 1
fi

echo "Release APK cold-start smoke test passed (PID=${RELEASE_PID})."

echo "=== 2. Execute instrumentation tests against debug APK + androidTest APK ==="
adb uninstall "$TEST_PKG" >/dev/null 2>&1 || true
adb uninstall "$APP_PKG" >/dev/null 2>&1 || true
adb install -r "$DEBUG_APK" | tee "$LOG_DIR/debug-install.txt"
adb install -r "$TEST_APK" | tee "$LOG_DIR/test-install.txt"

REGISTERED_INST="$(adb shell pm list instrumentation 2>/dev/null | tr -d '\r' || true)"
printf '%s\n' "$REGISTERED_INST" >"$LOG_DIR/instrumentation-list.txt"
if ! printf '%s\n' "$REGISTERED_INST" | grep -Fq "instrumentation:${INSTRUMENTATION_COMPONENT}"; then
  echo "::error::Expected instrumentation runner '${INSTRUMENTATION_COMPONENT}' is not registered." >&2
  printf '%s\n' "$REGISTERED_INST" >&2
  exit 1
fi

adb logcat -c
set +e
INST_OUT="$(adb shell am instrument -w -e class "$TEST_CLASSES" "$INSTRUMENTATION_COMPONENT" 2>&1)"
INST_EXIT=$?
set -e
printf '%s\n' "$INST_OUT" | tee "$LOG_DIR/instrumentation-output.txt"
adb logcat -d -b crash -b main >"$LOG_DIR/instrumentation-logcat.txt" 2>&1 || true

if [ "$INST_EXIT" -ne 0 ]; then
  echo "::error::adb shell am instrument exited with status ${INST_EXIT}." >&2
  exit 1
fi

if printf '%s\n' "$INST_OUT" | grep -Eq "FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed|^Error:|Unable to find instrumentation info"; then
  echo "::error::Instrumentation tests failed!" >&2
  tail -n 120 "$LOG_DIR/instrumentation-logcat.txt" || true
  exit 1
fi

if ! printf '%s\n' "$INST_OUT" | grep -q "OK ("; then
  echo "::error::Instrumentation runner did not report 'OK ('." >&2
  exit 1
fi

echo "Instrumentation tests passed."
