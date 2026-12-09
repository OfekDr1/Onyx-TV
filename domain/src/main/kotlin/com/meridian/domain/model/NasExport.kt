package com.meridian.domain.model

/**
 * An SMB share on a NAS that finished recordings are copied to. [baseFolder] is a folder inside the share, such as
 * `TV Shows`; empty puts exports at the share's root. [deleteLocalAfterUpload] frees the device's copy once it is safe.
 */
data class NasExportSettings(
    val enabled: Boolean = false,
    val host: String = "",
    val share: String = "",
    val baseFolder: String = "",
    val username: String = "",
    val password: String = "",
    val deleteLocalAfterUpload: Boolean = false,
) {
    /** Whether a server and a share are named, which is all a transfer needs. */
    val isConfigured: Boolean get() = host.isNotBlank() && share.isNotBlank()
}

/** Why talking to the NAS failed, as far as the app can tell. */
enum class NasFailure { NOT_CONFIGURED, UNREACHABLE, TIMED_OUT, AUTHENTICATION, SHARE_NOT_FOUND, ACCESS_DENIED, UNKNOWN }

/** The result of a connection test or a transfer. */
sealed interface NasOutcome {
    data object Done : NasOutcome

    data class Failed(val reason: NasFailure) : NasOutcome
}

/** What happened when a finished recording was offered for export. */
sealed interface ExportResult {
    data class Exported(val remotePath: String) : ExportResult

    /** Export is off, not set up, or there is nothing to send. Nothing to retry. */
    data object Skipped : ExportResult

    data class Failed(val reason: NasFailure) : ExportResult
}
