package com.kiyori.engine.ipc

/** Closed vocabulary shared by the two APKs. Never send process output or Binder exception text. */
enum class CodexIssue {
    PACKAGE_QUERY_FAILED, COMPANION_PACKAGE_NOT_FOUND, PACKAGE_DISABLED,
    SIGNATURE_UNAVAILABLE, SIGNING_CERTIFICATE_MISMATCH, BIND_PERMISSION_DENIED,
    SERVICE_NOT_FOUND, SERVICE_DISABLED, SERVICE_CONFIGURATION_INVALID,
    BIND_SERVICE_FAILED, BIND_REJECTED, NULL_RUNTIME_BINDER, RUNTIME_DISCONNECTED, BIND_TIMEOUT,
    HELLO_REJECTED, HELLO_FAILED, HELLO_TIMEOUT, HELLO_BUSY,
    INCOMPATIBLE_CONTRACT_MAJOR, RUNTIME_ID_MISMATCH, CLI_VERSION_MISMATCH, SCHEMA_MISMATCH,
    CODE_HOST_FAILED, BINARY_NOT_BUNDLED, BINARY_NOT_EXECUTABLE, BINARY_HOME_FAILED, BINARY_LAUNCH_FAILED,
    BINARY_TIMEOUT, BINARY_EXIT, BINARY_VERSION_MISMATCH, BINARY_START_FAILED, PROBE_FAILED;

    companion object {
        private val exit = Regex("BINARY_EXIT_-?[0-9]{1,3}")

        fun parse(code: String?): CodexIssue = when {
            code == null -> PROBE_FAILED
            exit.matches(code) -> BINARY_EXIT
            else -> entries.firstOrNull { it.name == code } ?: PROBE_FAILED
        }

        // hello has a fixed parcel layout. Only known process outcomes can cross back into UI.
        fun binaryFailure(code: String): String = when (parse(code)) {
            CODE_HOST_FAILED, BINARY_NOT_BUNDLED, BINARY_NOT_EXECUTABLE, BINARY_HOME_FAILED, BINARY_LAUNCH_FAILED,
            BINARY_TIMEOUT, BINARY_EXIT, BINARY_VERSION_MISMATCH, BINARY_START_FAILED -> code
            else -> BINARY_START_FAILED.name
        }
    }
}

/** Only localized remediation and a bounded reason code may be displayed or copied. */
val CodexIssue.explanation: Int
    get() = when (this) {
        CodexIssue.COMPANION_PACKAGE_NOT_FOUND -> R.string.codex_missing
        CodexIssue.PACKAGE_DISABLED, CodexIssue.SERVICE_DISABLED -> R.string.codex_disabled
        CodexIssue.SIGNATURE_UNAVAILABLE, CodexIssue.PACKAGE_QUERY_FAILED -> R.string.codex_query
        CodexIssue.SIGNING_CERTIFICATE_MISMATCH -> R.string.codex_signature
        CodexIssue.BIND_PERMISSION_DENIED -> R.string.codex_permission
        CodexIssue.SERVICE_NOT_FOUND, CodexIssue.SERVICE_CONFIGURATION_INVALID -> R.string.codex_service
        CodexIssue.BIND_SERVICE_FAILED -> R.string.codex_bind
        CodexIssue.BIND_REJECTED -> R.string.codex_bind_rejected
        CodexIssue.NULL_RUNTIME_BINDER, CodexIssue.RUNTIME_DISCONNECTED -> R.string.codex_disconnected
        CodexIssue.BIND_TIMEOUT -> R.string.codex_wait
        CodexIssue.HELLO_REJECTED -> R.string.codex_rejected
        CodexIssue.HELLO_TIMEOUT, CodexIssue.HELLO_BUSY -> R.string.codex_slow
        CodexIssue.HELLO_FAILED, CodexIssue.PROBE_FAILED -> R.string.codex_handshake
        CodexIssue.INCOMPATIBLE_CONTRACT_MAJOR, CodexIssue.RUNTIME_ID_MISMATCH, CodexIssue.CLI_VERSION_MISMATCH,
        CodexIssue.SCHEMA_MISMATCH, CodexIssue.BINARY_VERSION_MISMATCH -> R.string.codex_update
        CodexIssue.CODE_HOST_FAILED -> R.string.codex_host_failed
        CodexIssue.BINARY_NOT_BUNDLED -> R.string.codex_file
        CodexIssue.BINARY_NOT_EXECUTABLE -> R.string.codex_execution
        CodexIssue.BINARY_HOME_FAILED -> R.string.codex_home
        CodexIssue.BINARY_LAUNCH_FAILED -> R.string.codex_start
        CodexIssue.BINARY_TIMEOUT -> R.string.codex_timeout
        CodexIssue.BINARY_EXIT -> R.string.codex_exit
        CodexIssue.BINARY_START_FAILED -> R.string.codex_legacy
    }
