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
adb logcat -d -v threadtime -b crash -b main -b system >"$LOG_DIR/release-logcat.txt" 2>&1 || true

detect_app_crashes() {
  local log_file="$1"
  local pkg="$2"
  local live_pids="$3"
  local summary_file="$4"
  : >"$summary_file"

  if [ ! -s "$log_file" ]; then
    echo "0"
    return 0
  fi

  awk -v pkg="$pkg" -v live_pids="$live_pids" -v summary_file="$summary_file" '
    function trim(s) {
      sub(/^[[:space:]]+/, "", s)
      sub(/[[:space:]]+$/, "", s)
      return s
    }
    function is_id_char(ch) {
      return ch != "" && ch ~ /^[A-Za-z0-9_.]$/
    }
    function is_pkg_char(ch) {
      return ch != "" && ch ~ /^[A-Za-z0-9_]$/
    }
    function is_app_pkg(proc) {
      if (proc == pkg) return 1
      if (substr(proc, 1, length(pkg) + 1) == pkg ":") return 1
      return 0
    }
    function contains_exact_pkg(s,    rest, pos, plen, prev, nxt) {
      rest = s
      plen = length(pkg)
      while ((pos = index(rest, pkg)) > 0) {
        prev = (pos > 1) ? substr(rest, pos - 1, 1) : ""
        nxt = (pos + plen <= length(rest)) ? substr(rest, pos + plen, 1) : ""
        if (!is_id_char(prev) && !is_id_char(nxt)) {
          return 1
        }
        rest = substr(rest, pos + 1)
      }
      return 0
    }
    function contains_pkg_prefix(s,    rest, pos, plen, prev, nxt, tail, nxt2) {
      rest = s
      plen = length(pkg)
      while ((pos = index(rest, pkg)) > 0) {
        prev = (pos > 1) ? substr(rest, pos - 1, 1) : ""
        nxt = (pos + plen <= length(rest)) ? substr(rest, pos + plen, 1) : ""
        tail = substr(rest, pos + plen)
        if (!is_pkg_char(prev) && !is_pkg_char(nxt)) {
          if (substr(tail, 1, 5) == ".test") {
            nxt2 = (length(tail) > 5) ? substr(tail, 6, 1) : ""
            if (!is_id_char(nxt2)) {
              rest = substr(rest, pos + 1)
              continue
            }
          }
          return 1
        }
        rest = substr(rest, pos + 1)
      }
      return 0
    }
    function parse_line(raw,    line, rest, colon, paren_open, paren_close, f) {
      line = raw
      sub(/\r$/, "", line)
      emit_pid = ""
      tag = ""
      msg = ""

      # Standard Android threadtime format: MM-DD HH:MM:SS.mmm PID TID LEVEL TAG: MSG
      if (line ~ /^[0-9][0-9]-[0-9][0-9][[:space:]]+[0-9][0-9]:[0-9][0-9]:[0-9][0-9]\.[0-9]+[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+[A-Z][[:space:]]+/) {
        split(line, f, /[[:space:]]+/)
        emit_pid = f[3]
        rest = line
        sub(/^[0-9][0-9]-[0-9][0-9][[:space:]]+[0-9][0-9]:[0-9][0-9]:[0-9][0-9]\.[0-9]+[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+[A-Z][[:space:]]+/, "", rest)
        colon = index(rest, ":")
        if (colon > 0) {
          tag = trim(substr(rest, 1, colon - 1))
          msg = substr(rest, colon + 1)
          sub(/^ /, "", msg)
          return 1
        }
      }

      # Fallback brief format: E/AndroidRuntime( 5432): MSG
      if (line ~ /^[A-Z]\/[^(:]+\([[:space:]]*[0-9]+\):/) {
        rest = substr(line, 3)
        paren_open = index(rest, "(")
        paren_close = index(rest, ")")
        if (paren_open > 0 && paren_close > paren_open) {
          tag = trim(substr(rest, 1, paren_open - 1))
          emit_pid = trim(substr(rest, paren_open + 1, paren_close - paren_open - 1))
          colon = index(substr(rest, paren_close), ":")
          if (colon > 0) {
            msg = substr(rest, paren_close + colon)
            sub(/^ /, "", msg)
            return 1
          }
        }
      }

      return 0
    }
    function record_proc_start_pids(line,    s, sp, digits, after, proc, parts) {
      if ((sp = index(line, "Start proc ")) > 0) {
        s = substr(line, sp + 11)
        if (s ~ /^[0-9]+:/) {
          split(s, parts, ":")
          digits = parts[1]
          after = substr(s, length(digits) + 2)
          sub(/[\/[:space:]].*$/, "", after)
          if (is_app_pkg(after)) {
            app_pids[digits] = 1
          }
        }
      }
      if ((sp = index(line, "am_proc_start:")) > 0) {
        s = substr(line, sp + 14)
        sub(/^[^[]*\[/, "", s)
        split(s, parts, ",")
        if (length(parts[2]) > 0 && parts[2] ~ /^[0-9]+$/ && is_app_pkg(trim(parts[4]))) {
          app_pids[parts[2]] = 1
        }
      }
      if (tag == "AndroidRuntime" && msg ~ /^Process: [^,[:space:]]+/) {
        s = substr(msg, 10)
        proc = s
        sub(/[,[:space:]].*$/, "", proc)
        if (is_app_pkg(proc)) {
          if (emit_pid != "") app_pids[emit_pid] = 1
          if ((sp = index(s, "PID: ")) > 0) {
            digits = substr(s, sp + 5)
            sub(/[^0-9].*$/, "", digits)
            if (digits != "") app_pids[digits] = 1
          }
        }
      }
    }
    function flush_ar_block(pid,    proc, cpid, is_match) {
      if (!ar_active[pid]) return
      proc = ar_proc[pid]
      cpid = ar_crash_pid[pid]
      is_match = 0
      if (proc != "") {
        if (is_app_pkg(proc)) {
          is_match = 1
        }
      } else if (ar_mentions_pkg[pid] || (pid in app_pids) || (cpid != "" && (cpid in app_pids))) {
        is_match = 1
      }
      if (is_match) {
        print ar_lines[pid] >> summary_file
        print "---" >> summary_file
      } else {
        unrelated_fatal_count++
      }
      ar_active[pid] = 0
      ar_proc[pid] = ""
      ar_crash_pid[pid] = ""
      ar_mentions_pkg[pid] = 0
      ar_count[pid] = 0
      ar_lines[pid] = ""
    }
    BEGIN {
      unrelated_fatal_count = 0
      n = split(live_pids, lp, /[[:space:]]+/)
      for (i = 1; i <= n; i++) {
        if (lp[i] ~ /^[0-9]+$/) {
          app_pids[lp[i]] = 1
        }
      }
    }
    NR == FNR {
      if (parse_line($0)) {
        record_proc_start_pids($0)
      }
      next
    }
    {
      raw_line = $0
      sub(/\r$/, "", raw_line)
      if (!parse_line(raw_line)) next

      if (tag == "AndroidRuntime") {
        if (msg ~ /^FATAL EXCEPTION/) {
          flush_ar_block(emit_pid)
          ar_active[emit_pid] = 1
          ar_proc[emit_pid] = ""
          ar_crash_pid[emit_pid] = ""
          ar_mentions_pkg[emit_pid] = contains_pkg_prefix(msg)
          ar_count[emit_pid] = 1
          ar_lines[emit_pid] = raw_line
          next
        }
        if (ar_active[emit_pid]) {
          if (ar_count[emit_pid] < 120) {
            ar_lines[emit_pid] = ar_lines[emit_pid] "\n" raw_line
            ar_count[emit_pid]++
          }
          if (msg ~ /^Process: [^,[:space:]]+/) {
            s = substr(msg, 10)
            proc = s
            sub(/[,[:space:]].*$/, "", proc)
            ar_proc[emit_pid] = proc
            if ((sp = index(s, "PID: ")) > 0) {
              digits = substr(s, sp + 5)
              sub(/[^0-9].*$/, "", digits)
              ar_crash_pid[emit_pid] = digits
            }
          }
          if (contains_pkg_prefix(msg)) {
            ar_mentions_pkg[emit_pid] = 1
          }
          next
        }
      }

      if ((tag == "ActivityManager" || tag == "ActivityTaskManager") && contains_exact_pkg(msg)) {
        if (index(msg, "CRASH: ") > 0 || index(msg, "Force finishing activity ") > 0 || index(msg, "has crashed") > 0) {
          print raw_line >> summary_file
          print "---" >> summary_file
          next
        }
      }

      if (tag == "am_crash" && contains_exact_pkg(msg)) {
        print raw_line >> summary_file
        print "---" >> summary_file
        next
      }

      if (index(msg, "ANR in ") > 0 && contains_exact_pkg(msg)) {
        print raw_line >> summary_file
        print "---" >> summary_file
        next
      }

      if ((tag == "DEBUG" || tag == "libc") && index(msg, ">>> ") > 0 && index(msg, " <<<") > 0 && contains_exact_pkg(msg)) {
        print raw_line >> summary_file
        print "---" >> summary_file
        next
      }

      if (index(msg, "Unable to get provider ") > 0) {
        if (contains_exact_pkg(msg) || (emit_pid in app_pids)) {
          print raw_line >> summary_file
          print "---" >> summary_file
          next
        }
      }
    }
    END {
      for (p in ar_active) {
        if (ar_active[p]) {
          flush_ar_block(p)
        }
      }
      print unrelated_fatal_count
    }
  ' "$log_file" "$log_file"
}

UNRELATED_FATAL_COUNT="$(detect_app_crashes "$LOG_DIR/release-logcat.txt" "$APP_PKG" "$RELEASE_PID" "$LOG_DIR/release-crash-summary.txt")"
if [ -s "$LOG_DIR/release-crash-summary.txt" ]; then
  echo "::error::Fatal startup crash detected for ${APP_PKG} in release APK logcat!" >&2
  cat "$LOG_DIR/release-crash-summary.txt" >&2
  exit 1
fi

if [ "$UNRELATED_FATAL_COUNT" -gt 0 ] 2>/dev/null; then
  echo "Note: Ignored ${UNRELATED_FATAL_COUNT} unrelated non-app FATAL EXCEPTION block(s); full log preserved in ${LOG_DIR}/release-logcat.txt."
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
