package com.meridian.data.recording

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.meridian.domain.model.NasExportSettings
import com.meridian.domain.model.NasFailure
import com.meridian.domain.model.NasOutcome
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Talks to an SMB share on a NAS. Every call opens its own connection, logs in, does its work and closes everything,
 * so a failed transfer never leaves a session behind. Paths here use `/` or `\`; smbj gets `\`.
 */
class SmbExporter @Inject constructor() {
    /** Logs in and proves that files can be written to the base folder, by writing and removing a probe file. */
    fun check(settings: NasExportSettings): NasOutcome = session(settings) { share ->
        val probe = SmbPaths.join(settings.baseFolder, PROBE_NAME)
        ensureFolders(share, probe)
        share.openFile(probe, WRITE, FILE_ATTRIBUTES, SHARE_READ, SMB2CreateDisposition.FILE_OVERWRITE_IF, NON_DIRECTORY)
            .use { }
        share.rm(probe)
    }

    /** Writes the stream from [open] to [remotePath], creating the folders on the way and replacing any older copy. */
    fun upload(open: () -> InputStream, remotePath: String, settings: NasExportSettings): NasOutcome =
        session(settings) { share ->
            ensureFolders(share, remotePath)
            share.openFile(remotePath, WRITE, FILE_ATTRIBUTES, SHARE_READ, SMB2CreateDisposition.FILE_OVERWRITE_IF, NON_DIRECTORY)
                .use { remote ->
                    open().use { input -> remote.outputStream.use { output -> input.copyTo(output, BUFFER_BYTES) } }
                }
        }

    private fun ensureFolders(share: DiskShare, path: String) {
        for (folder in SmbPaths.folders(path)) {
            if (!share.folderExists(folder)) share.mkdir(folder)
        }
    }

    private fun session(settings: NasExportSettings, work: (DiskShare) -> Unit): NasOutcome = try {
        SMBClient(CONFIG).use { client ->
            client.connect(settings.host.trim()).use { connection ->
                connection.authenticate(authentication(settings)).use { session ->
                    val share = session.connectShare(settings.share.trim()) as? DiskShare
                        ?: return NasOutcome.Failed(NasFailure.SHARE_NOT_FOUND)
                    work(share)
                }
            }
        }
        NasOutcome.Done
    } catch (error: SMBApiException) {
        NasOutcome.Failed(reasonOf(error))
    } catch (_: SocketTimeoutException) {
        NasOutcome.Failed(NasFailure.TIMED_OUT)
    } catch (_: FileNotFoundException) {
        // The local recording is gone, which no retry can fix.
        NasOutcome.Failed(NasFailure.UNKNOWN)
    } catch (_: IOException) {
        NasOutcome.Failed(NasFailure.UNREACHABLE)
    } catch (_: RuntimeException) {
        NasOutcome.Failed(NasFailure.UNKNOWN)
    } catch (_: LinkageError) {
        // A protocol path that needs a class Android lacks (such as Kerberos) fails the transfer, not the app.
        NasOutcome.Failed(NasFailure.UNKNOWN)
    }

    /** A `DOMAIN\user` name is split so the domain reaches the login; a blank name is a guest login. */
    private fun authentication(settings: NasExportSettings): AuthenticationContext {
        val typed = settings.username.trim()
        if (typed.isEmpty()) return AuthenticationContext.guest()
        val domain = if ('\\' in typed) typed.substringBefore('\\') else null
        return AuthenticationContext(typed.substringAfter('\\'), settings.password.toCharArray(), domain)
    }

    private fun reasonOf(error: SMBApiException): NasFailure = when (error.status) {
        NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_PASSWORD_EXPIRED, NtStatus.STATUS_ACCOUNT_DISABLED ->
            NasFailure.AUTHENTICATION
        NtStatus.STATUS_BAD_NETWORK_NAME -> NasFailure.SHARE_NOT_FOUND
        NtStatus.STATUS_ACCESS_DENIED -> NasFailure.ACCESS_DENIED
        else -> NasFailure.UNKNOWN
    }

    private companion object {
        const val PROBE_NAME = ".onyx-tv-check.tmp"
        const val BUFFER_BYTES = 1 shl 20
        val CONFIG: SmbConfig = SmbConfig.builder()
            .withTimeout(30, TimeUnit.SECONDS)
            .withSoTimeout(30_000)
            .build()
        val WRITE: Set<AccessMask> = EnumSet.of(AccessMask.GENERIC_WRITE)
        val FILE_ATTRIBUTES: Set<FileAttributes> = EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL)
        val SHARE_READ: Set<SMB2ShareAccess> = EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ)
        val NON_DIRECTORY: Set<SMB2CreateOptions> = EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
    }
}

/** SMB path arithmetic. Separators are normalised to `\` as SMB names them. */
internal object SmbPaths {
    /** The path with `\` separators and no empty elements. */
    fun normalize(path: String): String = path.split('/', '\\').filter { it.isNotEmpty() }.joinToString("\\")

    /** [name] placed inside [folder], which may be blank for the share's root. */
    fun join(folder: String, name: String): String = normalize("$folder\\$name")

    /** Every folder on the way to [path], shallowest first. The file itself is not included. */
    fun folders(path: String): List<String> {
        val parts = normalize(path).split('\\')
        return parts.dropLast(1).runningFold("") { acc, part -> if (acc.isEmpty()) part else "$acc\\$part" }.drop(1)
    }
}
