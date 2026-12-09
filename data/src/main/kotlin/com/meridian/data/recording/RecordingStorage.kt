package com.meridian.data.recording

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.system.Os
import com.meridian.data.settings.AppPreferences
import com.meridian.domain.model.StorageInfo
import com.meridian.domain.model.StorageVolume
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Path rules for recording locations. Nothing here touches the file system. */
object StoragePaths {
    const val RECORDINGS_FOLDER = "Recordings"
    const val SHARED_FOLDER = "MeridianTV/Recordings"

    /** A location is either a directory path or a document-tree URI picked through the system. */
    fun isContentUri(location: String): Boolean = location.trim().startsWith("content://", ignoreCase = true)

    /**
     * The mount point of the volume an app-specific directory lives on:
     * `/storage/1A2B-3C4D/Android/data/app/files` gives `/storage/1A2B-3C4D`.
     */
    fun volumeRoot(appDirectory: String): String? {
        val index = appDirectory.indexOf("/Android/")
        return if (index > 0) appDirectory.substring(0, index) else null
    }

    /** Mount points under `/storage` that are real volumes rather than system aliases. */
    fun isVolumeName(name: String): Boolean = name.isNotEmpty() && name != "emulated" && name != "self" && !name.startsWith(".")

    /** Whether [displayName] is the document created for [fileName], allowing for a provider-added suffix. */
    fun matchesDocument(displayName: String, fileName: String): Boolean =
        displayName == fileName || displayName.startsWith(fileName.substringBeforeLast('.') + ".")
}

/** One recording's output, wherever it lives. */
interface RecordingTarget {
    /** What is stored with the recording: a file path or a content URI. */
    val location: String

    /** Opens the output for appending, so an interrupted capture continues into the same file. */
    fun open(): OutputStream

    fun length(): Long

    fun freeBytes(): Long
}

/** Where recordings live on the device. */
@Singleton
class RecordingStorage @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: AppPreferences,
) {
    /**
     * App-specific storage, which needs no permission. External storage is preferred because it
     * is usually the larger volume and files there can be copied off the device.
     */
    private fun defaultDirectory(): File? {
        val candidates = listOfNotNull(
            context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.resolve(StoragePaths.RECORDINGS_FOLDER),
            context.filesDir.resolve("recordings"),
        )
        return candidates.firstOrNull { it.isDirectory || it.mkdirs() }
    }

    /**
     * The output for a new capture: in the location the viewer chose, or in the default one when
     * that location is missing or read-only (a USB drive that was unplugged, typically).
     */
    suspend fun createTarget(fileName: String): RecordingTarget? {
        val chosen = preferences.current().recordingLocation
        if (chosen != null) {
            val target = if (StoragePaths.isContentUri(chosen)) {
                documentTarget(chosen, fileName)
            } else {
                writableDirectory(chosen)?.let { FileTarget(File(it, fileName)) }
            }
            if (target != null) return target
        }
        return defaultDirectory()?.let { FileTarget(File(it, fileName)) }
    }

    suspend fun info(usedByRecordings: Long): StorageInfo {
        val chosen = preferences.current().recordingLocation?.takeIf { !StoragePaths.isContentUri(it) }
        val directory = chosen?.let(::existingAncestor)?.takeIf { it.canWrite() } ?: defaultDirectory()
            ?: return StorageInfo(0, 0, usedByRecordings)
        val (free, total) = spaceOf(directory)
        return StorageInfo(free, total, usedByRecordings)
    }

    /** The default location, then each removable volume that is currently mounted. */
    fun volumes(): List<StorageVolume> {
        val result = ArrayList<StorageVolume>()
        val default = defaultDirectory()
        val (defaultFree, defaultTotal) = default?.let(::spaceOf) ?: (0L to 0L)
        result += StorageVolume(null, null, defaultFree, defaultTotal, writable = default != null, removable = false)

        val roots = HashSet<String>()
        val appDirectories = runCatching { context.getExternalFilesDirs(null) }.getOrNull().orEmpty()
        appDirectories.forEachIndexed { index, directory ->
            if (directory == null) return@forEachIndexed
            val root = StoragePaths.volumeRoot(directory.path) ?: directory.path
            // The first entry is the built-in shared storage, which the default location already uses.
            if (!roots.add(root) || index == 0) return@forEachIndexed
            if (runCatching { Environment.getExternalStorageState(directory) }.getOrNull() != Environment.MEDIA_MOUNTED) {
                return@forEachIndexed
            }
            result += volumeOf(File(directory, StoragePaths.RECORDINGS_FOLDER), root)
        }
        // Drives the system mounted without giving the app a directory of its own.
        val mounted = runCatching { File("/storage").listFiles() }.getOrNull().orEmpty()
        for (root in mounted.sortedBy { it.name }) {
            if (!root.isDirectory || !StoragePaths.isVolumeName(root.name) || !roots.add(root.path)) continue
            result += volumeOf(File(root, StoragePaths.SHARED_FOLDER), root.path)
        }
        return result
    }

    private fun volumeOf(target: File, root: String): StorageVolume {
        val (free, total) = spaceOf(existingAncestor(target.path) ?: File(root))
        return StorageVolume(target.path, root, free, total, writable = canWriteUnder(target.path), removable = true)
    }

    /** Whether recordings can be written to [location] right now. Creates a chosen folder if needed. */
    fun isWritable(location: String): Boolean = if (StoragePaths.isContentUri(location)) {
        val uri = Uri.parse(location.trim())
        runCatching {
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        }.getOrDefault(false)
    } else {
        writableDirectory(location.trim()) != null
    }

    /** Opens a finished recording for reading, from a file path or a document URI. Null when it cannot be opened. */
    fun openForRead(location: String): InputStream? = try {
        if (StoragePaths.isContentUri(location)) {
            context.contentResolver.openInputStream(Uri.parse(location))
        } else {
            FileInputStream(location)
        }
    } catch (_: Exception) {
        null
    }

    fun sizeOf(location: String): Long = try {
        if (StoragePaths.isContentUri(location)) {
            context.contentResolver.openFileDescriptor(Uri.parse(location), "r")?.use { it.statSize }?.coerceAtLeast(0) ?: 0L
        } else {
            File(location).length()
        }
    } catch (_: Exception) {
        0L
    }

    fun delete(location: String) {
        runCatching {
            if (StoragePaths.isContentUri(location)) {
                DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(location))
            } else {
                File(location).delete()
            }
        }
    }

    private fun spaceOf(directory: File): Pair<Long, Long> = try {
        val stat = StatFs(directory.path)
        stat.availableBytes to stat.totalBytes
    } catch (_: Exception) {
        directory.usableSpace to directory.totalSpace
    }

    private fun existingAncestor(path: String): File? {
        var current: File? = File(path)
        while (current != null && !current.isDirectory) current = current.parentFile
        return current
    }

    /** Checks writability without creating the folder itself, for listing volumes. */
    private fun canWriteUnder(path: String): Boolean = existingAncestor(path)?.let(::probe) ?: false

    private fun writableDirectory(path: String): File? {
        if (path.isBlank()) return null
        val directory = File(path)
        val ready = runCatching { directory.isDirectory || directory.mkdirs() }.getOrDefault(false)
        return directory.takeIf { ready && probe(it) }
    }

    /** `canWrite` is unreliable on removable volumes, so writability is proven by writing. */
    private fun probe(directory: File): Boolean = try {
        val file = File.createTempFile(".meridian", ".tmp", directory)
        file.delete()
        true
    } catch (_: Exception) {
        false
    }

    private fun documentTarget(tree: String, fileName: String): RecordingTarget? = try {
        val resolver = context.contentResolver
        val treeUri = Uri.parse(tree)
        val parentId = DocumentsContract.getTreeDocumentId(treeUri)
        val existing = findDocument(treeUri, parentId, fileName)
        val document = existing ?: DocumentsContract.createDocument(
            resolver,
            DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId),
            MIME_TRANSPORT_STREAM,
            fileName,
        )
        document?.let(::DocumentTarget)
    } catch (_: Exception) {
        // The drive is gone or the permission was revoked.
        null
    }

    private fun findDocument(treeUri: Uri, parentId: String, fileName: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        context.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                if (StoragePaths.matchesDocument(name, fileName)) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
                }
            }
        }
        return null
    }

    private class FileTarget(private val file: File) : RecordingTarget {
        override val location: String = file.absolutePath

        override fun open(): OutputStream = FileOutputStream(file, true)

        override fun length(): Long = file.length()

        override fun freeBytes(): Long = file.parentFile?.usableSpace ?: Long.MAX_VALUE
    }

    private inner class DocumentTarget(private val uri: Uri) : RecordingTarget {
        override val location: String = uri.toString()

        override fun open(): OutputStream =
            context.contentResolver.openOutputStream(uri, "wa") ?: throw IOException("Cannot open $uri")

        override fun length(): Long = sizeOf(location)

        override fun freeBytes(): Long = try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                val stat = Os.fstatvfs(descriptor.fileDescriptor)
                stat.f_bavail * stat.f_frsize
            } ?: Long.MAX_VALUE
        } catch (_: Exception) {
            Long.MAX_VALUE
        }
    }

    private companion object {
        const val MIME_TRANSPORT_STREAM = "video/mp2t"
    }
}
