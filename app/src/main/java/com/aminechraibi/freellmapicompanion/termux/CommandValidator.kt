package com.aminechraibi.freellmapicompanion.termux

/**
 * Validates user-configurable paths, tmux session names, ports, and npm scripts
 * before constructing Termux commands. Prevents command injection and accidental
 * destructive operations.
 */
object CommandValidator {
    private val SAFE_SESSION_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,47}$")
    private val SAFE_DIR_REGEX = Regex("^(~|/data/data/com\\.termux/files/home)(/[a-zA-Z0-9._-]+)*$")
    private val SAFE_NPM_SCRIPT_REGEX = Regex("^npm run [a-zA-Z0-9:._-]{1,40}$")
    private val ALLOWED_EXPLICIT_COMMANDS = setOf(
        "npm run dev",
        "npm run dev:lan",
        "npm start",
        "npm run start",
        "npm run start:lan",
        "npm run preview"
    )

    fun validateSessionName(name: String): Result<String> {
        val trimmed = name.trim()
        return if (SAFE_SESSION_REGEX.matches(trimmed)) {
            Result.success(trimmed)
        } else {
            Result.failure(
                IllegalArgumentException(
                    "Invalid tmux session name. Use 1–48 alphanumeric characters, dots, underscores, or hyphens."
                )
            )
        }
    }

    fun validateInstallDir(dir: String): Result<String> {
        val trimmed = dir.trim().trimEnd('/').ifEmpty { "~" }
        if (trimmed.contains("..") || trimmed.contains(';') || trimmed.contains('|') ||
            trimmed.contains('&') || trimmed.contains('`') || trimmed.contains('$') ||
            trimmed.contains('\'') || trimmed.contains('"') || trimmed.contains('\n')
        ) {
            return Result.failure(IllegalArgumentException("Directory path contains disallowed characters."))
        }
        return if (SAFE_DIR_REGEX.matches(trimmed)) {
            Result.success(trimmed)
        } else {
            Result.failure(
                IllegalArgumentException(
                    "Install directory must start with ~/ or /data/data/com.termux/files/home/."
                )
            )
        }
    }

    fun validatePort(port: Int): Result<Int> {
        return if (port in 1024..65535) {
            Result.success(port)
        } else {
            Result.failure(IllegalArgumentException("Port must be between 1024 and 65535."))
        }
    }

    fun validateStartCommand(command: String): Result<String> {
        val trimmed = command.trim()
        if (trimmed in ALLOWED_EXPLICIT_COMMANDS || SAFE_NPM_SCRIPT_REGEX.matches(trimmed)) {
            return Result.success(trimmed)
        }
        return Result.failure(
            IllegalArgumentException(
                "Only safe npm run commands (e.g. 'npm run dev', 'npm run dev:lan') are allowed."
            )
        )
    }

    fun validateTermuxHomePath(path: String): Result<String> {
        val trimmed = path.trim().trimEnd('/')
        return if (trimmed == "/data/data/com.termux/files/home" ||
            Regex("^/data/user/\\d+/com\\.termux/files/home$").matches(trimmed)
        ) {
            Result.success(trimmed)
        } else {
            Result.failure(
                IllegalArgumentException(
                    "Termux home must match /data/data/com.termux/files/home or /data/user/<id>/com.termux/files/home."
                )
            )
        }
    }

    /**
     * Resolves a ~/... path into an absolute Termux path for working-directory extras.
     */
    fun resolveToTermuxAbsolutePath(dir: String, termuxHome: String): String {
        val cleanHome = termuxHome.trim().trimEnd('/')
        val cleanDir = dir.trim().trimEnd('/')
        return when {
            cleanDir == "~" -> cleanHome
            cleanDir.startsWith("~/") -> "$cleanHome/${cleanDir.removePrefix("~/")}"
            else -> cleanDir
        }
    }

    /**
     * Strict single-quote escaping for POSIX sh arguments (defense in depth).
     */
    fun shellQuote(value: String): String {
        return "'" + value.replace("'", "'\"'\"'") + "'"
    }
}
