package com.aminechraibi.freellmapicompanion.termux

import com.aminechraibi.freellmapicompanion.data.model.AppSettings
import com.aminechraibi.freellmapicompanion.data.model.NetworkMode

/**
 * Generates strictly validated, idempotent, scoped shell scripts for Termux execution.
 * Never kills unrelated Node.js or Termux processes and never overwrites user data.
 */
object TermuxScripts {

    /**
     * Checks environment readiness: allow-external-apps, node, npm, git, tmux,
     * install directory, node_modules, package.json scripts, version, and git commit.
     */
    fun buildEnvironmentProbeScript(settings: AppSettings): Result<String> {
        val dir = CommandValidator.validateInstallDir(settings.installDir).getOrElse { return Result.failure(it) }
        val home = CommandValidator.validateTermuxHomePath(settings.termuxHomePath).getOrElse { return Result.failure(it) }
        val absDir = CommandValidator.resolveToTermuxAbsolutePath(dir, home)
        val qDir = CommandValidator.shellQuote(absDir)
        val qProps = CommandValidator.shellQuote("$home/.termux/termux.properties")

        val script = """
            echo "EXT_APPS=$(grep -Eq '^[[:space:]]*allow-external-apps[[:space:]]*=[[:space:]]*true' $qProps 2>/dev/null && echo true || echo false)"
            echo "NODE_VER=$(command -v node >/dev/null 2>&1 && node -v 2>/dev/null || echo MISSING)"
            echo "NPM_VER=$(command -v npm >/dev/null 2>&1 && npm -v 2>/dev/null || echo MISSING)"
            echo "GIT_VER=$(command -v git >/dev/null 2>&1 && git --version 2>/dev/null | head -n1 || echo MISSING)"
            echo "TMUX_VER=$(command -v tmux >/dev/null 2>&1 && tmux -V 2>/dev/null | head -n1 || echo MISSING)"
            if [ -d $qDir ]; then
              echo "DIR_EXISTS=true"
              echo "DIR_IS_FILE=false"
              if [ -d $qDir/node_modules ]; then echo "DEPS_EXISTS=true"; else echo "DEPS_EXISTS=false"; fi
              if [ -f $qDir/package.json ]; then
                echo "PKG_JSON_EXISTS=true"
                echo "PKG_VERSION=$(node -e "try{console.log(require(process.argv[1]).version||'')}catch(e){}" $qDir/package.json 2>/dev/null)"
                echo "PKG_SCRIPTS=$(node -e "try{console.log(Object.keys(require(process.argv[1]).scripts||{}).join(','))}catch(e){}" $qDir/package.json 2>/dev/null)"
              else
                echo "PKG_JSON_EXISTS=false"
                echo "PKG_VERSION="
                echo "PKG_SCRIPTS="
              fi
              if [ -d $qDir/.git ] && command -v git >/dev/null 2>&1; then
                echo "GIT_COMMIT=$(git -C $qDir rev-parse --short HEAD 2>/dev/null || echo '')"
              else
                echo "GIT_COMMIT="
              fi
            else
              echo "DIR_EXISTS=false"
              if [ -e $qDir ]; then echo "DIR_IS_FILE=true"; else echo "DIR_IS_FILE=false"; fi
              echo "DEPS_EXISTS=false"
              echo "PKG_JSON_EXISTS=false"
              echo "PKG_VERSION="
              echo "PKG_SCRIPTS="
              echo "GIT_COMMIT="
            fi
        """.trimIndent()
        return Result.success(script)
    }

    /**
     * Checks tmux session existence, uptime, git version/commit, and install dir presence.
     */
    fun buildStatusProbeScript(settings: AppSettings): Result<String> {
        val session = CommandValidator.validateSessionName(settings.tmuxSessionName).getOrElse { return Result.failure(it) }
        val dir = CommandValidator.validateInstallDir(settings.installDir).getOrElse { return Result.failure(it) }
        val home = CommandValidator.validateTermuxHomePath(settings.termuxHomePath).getOrElse { return Result.failure(it) }
        val absDir = CommandValidator.resolveToTermuxAbsolutePath(dir, home)
        val qSession = CommandValidator.shellQuote(session)
        val qDir = CommandValidator.shellQuote(absDir)

        val script = """
            if [ -d $qDir ]; then echo "DIR_EXISTS=true"; else echo "DIR_EXISTS=false"; fi
            if command -v tmux >/dev/null 2>&1; then
              echo "TMUX_INSTALLED=true"
              if tmux has-session -t $qSession 2>/dev/null; then
                echo "SESSION_ALIVE=true"
                CREATED=$(tmux display-message -p -t $qSession '#{session_created}' 2>/dev/null || echo '')
                echo "SESSION_CREATED=${'$'}CREATED"
                echo "NOW_EPOCH=$(date +%s)"
              else
                echo "SESSION_ALIVE=false"
              fi
            else
              echo "TMUX_INSTALLED=false"
              echo "SESSION_ALIVE=false"
            fi
            if [ -d $qDir/.git ] && command -v git >/dev/null 2>&1; then
              echo "GIT_COMMIT=$(git -C $qDir rev-parse --short HEAD 2>/dev/null || echo '')"
            fi
            if [ -f $qDir/package.json ] && command -v node >/dev/null 2>&1; then
              echo "PKG_VERSION=$(node -e "try{console.log(require(process.argv[1]).version||'')}catch(e){}" $qDir/package.json 2>/dev/null)"
            fi
        """.trimIndent()
        return Result.success(script)
    }

    /**
     * Idempotently starts FreeLLMAPI inside a dedicated tmux session.
     * Prevents duplicate server instances if the session is already alive.
     */
    fun buildStartScript(settings: AppSettings, mode: NetworkMode): Result<String> {
        val session = CommandValidator.validateSessionName(settings.tmuxSessionName).getOrElse { return Result.failure(it) }
        val dir = CommandValidator.validateInstallDir(settings.installDir).getOrElse { return Result.failure(it) }
        val home = CommandValidator.validateTermuxHomePath(settings.termuxHomePath).getOrElse { return Result.failure(it) }
        val startCmd = CommandValidator.validateStartCommand(
            if (mode == NetworkMode.LAN) settings.lanStartCommand else settings.localStartCommand
        ).getOrElse { return Result.failure(it) }
        val absDir = CommandValidator.resolveToTermuxAbsolutePath(dir, home)

        val qSession = CommandValidator.shellQuote(session)
        val qDir = CommandValidator.shellQuote(absDir)
        val qCmd = CommandValidator.shellQuote(startCmd)

        val script = """
            if ! command -v tmux >/dev/null 2>&1; then echo "ERR_NO_TMUX"; exit 2; fi
            if [ ! -d $qDir ]; then echo "ERR_NO_DIR"; exit 3; fi
            if [ ! -f $qDir/package.json ]; then echo "ERR_NO_PKG"; exit 4; fi
            if tmux has-session -t $qSession 2>/dev/null; then
              echo "ALREADY_RUNNING"
              exit 0
            fi
            tmux new-session -d -s $qSession -c $qDir $qCmd
            sleep 0.5
            if tmux has-session -t $qSession 2>/dev/null; then
              echo "STARTED"
              exit 0
            else
              echo "ERR_START_FAILED"
              exit 5
            fi
        """.trimIndent()
        return Result.success(script)
    }

    /**
     * Graceful shutdown scoped STRICTLY to the managed tmux session and its full
     * descendant process tree (children, grandchildren, etc. spawned by npm/vite/node).
     * Never executes broad `pkill node` or touches unrelated Termux sessions.
     */
    fun buildStopScript(settings: AppSettings): Result<String> {
        val session = CommandValidator.validateSessionName(settings.tmuxSessionName).getOrElse { return Result.failure(it) }
        val qSession = CommandValidator.shellQuote(session)

        val script = """
            collect_descendants() {
              local root="${'$'}1"
              if [ -z "${'$'}root" ]; then return; fi
              for child in $(pgrep -P "${'$'}root" 2>/dev/null); do
                collect_descendants "${'$'}child"
                echo "${'$'}child"
              done
            }

            if ! command -v tmux >/dev/null 2>&1; then echo "ERR_NO_TMUX"; exit 2; fi
            if ! tmux has-session -t $qSession 2>/dev/null; then
              echo "ALREADY_STOPPED"
              exit 0
            fi
            PANE_PIDS=$(tmux list-panes -s -t $qSession -F '#{pane_pid}' 2>/dev/null)
            ALL_DESC=""
            for p in ${'$'}PANE_PIDS; do
              ALL_DESC="${'$'}ALL_DESC $(collect_descendants "${'$'}p") ${'$'}p"
            done
            tmux send-keys -t $qSession C-c
            i=0
            while [ "${'$'}i" -lt 10 ]; do
              if ! tmux has-session -t $qSession 2>/dev/null; then
                # Ensure no orphaned descendants from the managed pane remain
                for pid in ${'$'}ALL_DESC; do
                  kill -TERM "${'$'}pid" 2>/dev/null || true
                done
                echo "STOPPED_GRACEFUL"
                exit 0
              fi
              sleep 0.5
              i=$((i + 1))
            done
            # Bounded TERM pass strictly over collected descendants of the managed session
            for pid in ${'$'}ALL_DESC; do
              kill -TERM "${'$'}pid" 2>/dev/null || true
            done
            sleep 1
            # Bounded KILL fallback only for surviving PIDs in the exact managed pane subtree
            for pid in ${'$'}ALL_DESC; do
              if kill -0 "${'$'}pid" 2>/dev/null; then
                kill -KILL "${'$'}pid" 2>/dev/null || true
              fi
            done
            if tmux has-session -t $qSession 2>/dev/null; then
              tmux kill-session -t $qSession 2>/dev/null || true
            fi
            echo "STOPPED_CLEANUP"
            exit 0
        """.trimIndent()
        return Result.success(script)
    }

    /**
     * Retrieves recent bounded output lines from the managed tmux pane on demand.
     */
    fun buildLogsScript(settings: AppSettings, lineCount: Int = 120): Result<String> {
        val session = CommandValidator.validateSessionName(settings.tmuxSessionName).getOrElse { return Result.failure(it) }
        val qSession = CommandValidator.shellQuote(session)
        val safeLines = lineCount.coerceIn(20, 300)

        val script = """
            if ! command -v tmux >/dev/null 2>&1; then echo "tmux is not installed."; exit 2; fi
            if ! tmux has-session -t $qSession 2>/dev/null; then
              echo "Session '$session' is not currently active."
              exit 0
            fi
            tmux capture-pane -p -J -t $qSession -S -$safeLines 2>/dev/null
        """.trimIndent()
        return Result.success(script)
    }

    /**
     * Checks whether the FreeLLMAPI git working tree has local modifications
     * before allowing an upstream update.
     */
    fun buildGitStatusScript(settings: AppSettings): Result<String> {
        val dir = CommandValidator.validateInstallDir(settings.installDir).getOrElse { return Result.failure(it) }
        val home = CommandValidator.validateTermuxHomePath(settings.termuxHomePath).getOrElse { return Result.failure(it) }
        val absDir = CommandValidator.resolveToTermuxAbsolutePath(dir, home)
        val qDir = CommandValidator.shellQuote(absDir)

        val script = """
            if [ ! -d $qDir/.git ]; then echo "NO_GIT"; exit 2; fi
            echo "COMMIT=$(git -C $qDir rev-parse --short HEAD 2>/dev/null)"
            echo "DIRTY=$(git -C $qDir status --porcelain 2>/dev/null | wc -l | tr -d ' ')"
            git -C $qDir fetch --quiet --tags 2>/dev/null || echo "FETCH_FAILED"
            echo "REMOTE_COMMIT=$(git -C $qDir rev-parse --short @{u} 2>/dev/null || echo '')"
            echo "BEHIND=$(git -C $qDir rev-list --count HEAD..@{u} 2>/dev/null || echo '0')"
            if [ -f $qDir/package.json ] && command -v node >/dev/null 2>&1; then
              echo "PKG_VERSION=$(node -e "try{console.log(require(process.argv[1]).version||'')}catch(e){}" $qDir/package.json 2>/dev/null)"
            fi
        """.trimIndent()
        return Result.success(script)
    }

    /**
     * Safe fast-forward-only upstream update. Aborts if local modifications exist
     * and only runs `npm install` when package.json or package-lock.json changed.
     */
    fun buildSafeUpdateScript(settings: AppSettings): Result<String> {
        val dir = CommandValidator.validateInstallDir(settings.installDir).getOrElse { return Result.failure(it) }
        val home = CommandValidator.validateTermuxHomePath(settings.termuxHomePath).getOrElse { return Result.failure(it) }
        val absDir = CommandValidator.resolveToTermuxAbsolutePath(dir, home)
        val qDir = CommandValidator.shellQuote(absDir)

        val script = """
            set -e
            if [ ! -d $qDir/.git ]; then echo "ERR_NO_GIT"; exit 2; fi
            if [ -n "$(git -C $qDir status --porcelain 2>/dev/null)" ]; then
              echo "ERR_LOCAL_MODS"
              exit 3
            fi
            OLD_LOCK=$(sha256sum $qDir/package-lock.json 2>/dev/null | awk '{print $1}' || echo '')
            OLD_PKG=$(sha256sum $qDir/package.json 2>/dev/null | awk '{print $1}' || echo '')
            git -C $qDir pull --ff-only
            NEW_LOCK=$(sha256sum $qDir/package-lock.json 2>/dev/null | awk '{print $1}' || echo '')
            NEW_PKG=$(sha256sum $qDir/package.json 2>/dev/null | awk '{print $1}' || echo '')
            if [ "${'$'}OLD_LOCK" != "${'$'}NEW_LOCK" ] || [ "${'$'}OLD_PKG" != "${'$'}NEW_PKG" ]; then
              echo "INSTALLING_DEPS"
              cd $qDir && npm install --no-audit --no-fund
            else
              echo "DEPS_UNCHANGED"
            fi
            echo "UPDATE_DONE"
            echo "COMMIT=$(git -C $qDir rev-parse --short HEAD 2>/dev/null)"
        """.trimIndent()
        return Result.success(script)
    }

    val ALLOWED_TERMUX_PACKAGES = setOf("nodejs-lts", "git", "tmux")

    /**
     * Installs only allowlisted, missing Termux runtime packages without touching user files.
     */
    fun buildInstallPackagesScript(packages: List<String>): Result<String> {
        val safePackages = packages.map { it.trim() }.distinct().filter { it.isNotBlank() }
        if (safePackages.isEmpty()) {
            return Result.failure(IllegalArgumentException("No packages specified for installation."))
        }
        val disallowed = safePackages.firstOrNull { it !in ALLOWED_TERMUX_PACKAGES }
        if (disallowed != null) {
            return Result.failure(IllegalArgumentException("Package '$disallowed' is not in the allowlist."))
        }
        val pkgArgs = safePackages.joinToString(" ")
        val script = """
            set -e
            pkg update -y
            pkg install -y $pkgArgs
            echo "PKGS_OK"
        """.trimIndent()
        return Result.success(script)
    }

    /**
     * Safely installs missing npm dependencies inside an existing FreeLLMAPI installation
     * without deleting or overwriting databases, .env files, credentials, or configs.
     */
    fun buildInstallDependenciesScript(settings: AppSettings): Result<String> {
        val dir = CommandValidator.validateInstallDir(settings.installDir).getOrElse { return Result.failure(it) }
        val home = CommandValidator.validateTermuxHomePath(settings.termuxHomePath).getOrElse { return Result.failure(it) }
        val absDir = CommandValidator.resolveToTermuxAbsolutePath(dir, home)
        val qDir = CommandValidator.shellQuote(absDir)

        val script = """
            set -e
            if [ ! -d $qDir ]; then echo "ERR_NO_DIR"; exit 2; fi
            if [ ! -f $qDir/package.json ]; then echo "ERR_NO_PKG"; exit 3; fi
            if ! command -v npm >/dev/null 2>&1; then echo "ERR_NO_NPM"; exit 4; fi
            cd $qDir && npm install --no-audit --no-fund
            echo "DEPS_OK"
        """.trimIndent()
        return Result.success(script)
    }

    /**
     * Explicit user-approved installation of the official upstream FreeLLMAPI repo.
     * Never overwrites any existing directory, file, symlink, database, or config.
     */
    fun buildInstallScript(settings: AppSettings): Result<String> {
        val dir = CommandValidator.validateInstallDir(settings.installDir).getOrElse { return Result.failure(it) }
        val home = CommandValidator.validateTermuxHomePath(settings.termuxHomePath).getOrElse { return Result.failure(it) }
        val absDir = CommandValidator.resolveToTermuxAbsolutePath(dir, home)
        val qDir = CommandValidator.shellQuote(absDir)

        val script = """
            set -e
            if [ -e $qDir ]; then
              echo "ALREADY_EXISTS"
              exit 2
            fi
            if ! command -v git >/dev/null 2>&1; then echo "ERR_NO_GIT"; exit 3; fi
            if ! command -v npm >/dev/null 2>&1; then echo "ERR_NO_NPM"; exit 4; fi
            git clone https://github.com/tashfeenahmed/freellmapi $qDir
            cd $qDir && npm install --no-audit --no-fund
            echo "INSTALL_OK"
        """.trimIndent()
        return Result.success(script)
    }

    fun parseKeyValueOutput(stdout: String): Map<String, String> {
        return stdout.lineSequence()
            .map { it.trim() }
            .filter { it.contains('=') }
            .associate { line ->
                val idx = line.indexOf('=')
                line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            }
    }

    fun formatUptime(createdEpochSec: Long?, nowEpochSec: Long?): String? {
        if (createdEpochSec == null || nowEpochSec == null || nowEpochSec < createdEpochSec) return null
        val totalSeconds = nowEpochSec - createdEpochSec
        val days = totalSeconds / 86400
        val hours = (totalSeconds % 86400) / 3600
        val minutes = (totalSeconds % 3600) / 60
        return when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${minutes}m"
            minutes > 0 -> "${minutes}m"
            else -> "${totalSeconds}s"
        }
    }
}
