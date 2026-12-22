package com.example.core.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.example.core.network.SelectedFileItem
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

object FileStorageHelper {

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace(Regex("[\\u0000-\\u001F\\u007F:*?\"<>|]"), "_")
            .trim()
            .trimStart('.')
            .take(160)
        return cleaned.ifBlank { "altersend_file_${System.currentTimeMillis()}" }
    }

    fun resolveFileMetadata(context: Context, uri: Uri, relativeFolder: String = ""): SelectedFileItem? {
        val cr = context.contentResolver
        val mime = cr.getType(uri) ?: guessMimeFromName(uri.lastPathSegment.orEmpty())
        var displayName = ""
        var size = -1L

        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx).orEmpty()
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
        }

        if (displayName.isBlank()) {
            displayName = DocumentFile.fromSingleUri(context, uri)?.name ?: uri.lastPathSegment.orEmpty()
        }
        val safeName = sanitizeFileName(displayName)
        if (size < 0) {
            size = runCatching {
                cr.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
            }.getOrDefault(0L).coerceAtLeast(0L)
        }

        return SelectedFileItem(
            uri = uri,
            displayName = safeName,
            mimeType = mime.ifBlank { "application/octet-stream" },
            sizeBytes = size,
            relativeFolder = relativeFolder,
        )
    }

    fun resolveFolderFiles(context: Context, treeUri: Uri, maxFiles: Int = 200): List<SelectedFileItem> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        val result = mutableListOf<SelectedFileItem>()
        collectDocuments(root, "", result, maxFiles)
        return result
    }

    private fun collectDocuments(
        dir: DocumentFile,
        prefix: String,
        out: MutableList<SelectedFileItem>,
        maxFiles: Int,
    ) {
        if (out.size >= maxFiles) return
        for (child in dir.listFiles()) {
            if (out.size >= maxFiles) return
            if (child.isDirectory) {
                val safeDir = sanitizeFileName(child.name ?: "folder")
                val nextPrefix = if (prefix.isBlank()) safeDir else "$prefix/$safeDir"
                collectDocuments(child, nextPrefix, out, maxFiles)
            } else if (child.isFile) {
                val safeName = sanitizeFileName(child.name ?: "file")
                out += SelectedFileItem(
                    uri = child.uri,
                    displayName = safeName,
                    mimeType = child.type ?: guessMimeFromName(safeName),
                    sizeBytes = child.length().coerceAtLeast(0L),
                    relativeFolder = prefix,
                )
            }
        }
    }

    fun hasSufficientSpace(context: Context, requiredBytes: Long): Boolean {
        return runCatching {
            val dir = context.filesDir
            val stat = StatFs(dir.absolutePath)
            // Require file size + 32 MB safety cushion
            stat.availableBytes >= requiredBytes + (32L * 1024L * 1024L)
        }.getOrDefault(true)
    }

    fun getReceivedTempDir(context: Context): File =
        File(context.filesDir, "received/.part").apply { mkdirs() }

    fun getReceivedDir(context: Context): File =
        File(context.filesDir, "received").apply { mkdirs() }

    fun cleanupStaleTempFiles(context: Context) {
        runCatching {
            getReceivedTempDir(context).listFiles()?.forEach { file ->
                if (file.name.endsWith(".part")) file.delete()
            }
        }
    }

    fun deduplicateFileName(dir: File, desiredName: String): File {
        val safe = sanitizeFileName(desiredName)
        val dot = safe.lastIndexOf('.')
        val base = if (dot > 0) safe.substring(0, dot) else safe
        val ext = if (dot > 0) safe.substring(dot) else ""
        var candidate = File(dir, safe)
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($counter)$ext")
            counter++
        }
        return candidate
    }

    /**
     * Commits a verified temporary file to either the user's chosen SAF tree folder,
     * public Downloads/AlterSend (API 29+), or app-private received/ storage with FileProvider URI.
     */
    fun commitVerifiedFile(
        context: Context,
        tempFile: File,
        desiredName: String,
        mimeType: String,
        downloadTreeUri: String?,
    ): Pair<Uri?, String> {
        val safeName = sanitizeFileName(desiredName)
        val resolvedMime = mimeType.ifBlank { guessMimeFromName(safeName) }

        // 1. Custom SAF folder chosen in Settings
        if (!downloadTreeUri.isNullOrBlank()) {
            val safResult = runCatching {
                val tree = DocumentFile.fromTreeUri(context, downloadTreeUri.toUri())
                if (tree != null && tree.canWrite()) {
                    val uniqueName = deduplicateDocumentName(tree, safeName)
                    val doc = tree.createFile(resolvedMime, uniqueName) ?: error("Unable to create SAF file")
                    context.contentResolver.openOutputStream(doc.uri)?.use { out ->
                        FileInputStream(tempFile).use { it.copyTo(out, 64 * 1024) }
                    }
                    tempFile.delete()
                    doc.uri to (tree.name ?: "Selected Folder")
                } else null
            }.getOrNull()
            if (safResult != null) return safResult
        }

        // 2. Public Downloads/AlterSend via MediaStore on Android 10+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val msResult = runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, resolvedMime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/VeloDrop")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("MediaStore insert failed")
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(tempFile).use { it.copyTo(out, 64 * 1024) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                tempFile.delete()
                uri to "Downloads / VeloDrop"
            }.getOrNull()
            if (msResult != null) return msResult
        }

        // 3. Fallback: app-private received/ directory shared safely via FileProvider
        val target = deduplicateFileName(getReceivedDir(context), safeName)
        if (!tempFile.renameTo(target)) {
            FileInputStream(tempFile).use { input ->
                target.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
            }
            tempFile.delete()
        }
        val providerUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            target,
        )
        return providerUri to "VeloDrop / Received"
    }

    private fun deduplicateDocumentName(tree: DocumentFile, desiredName: String): String {
        val dot = desiredName.lastIndexOf('.')
        val base = if (dot > 0) desiredName.substring(0, dot) else desiredName
        val ext = if (dot > 0) desiredName.substring(dot) else ""
        var candidate = desiredName
        var counter = 1
        while (tree.findFile(candidate) != null) {
            candidate = "$base ($counter)$ext"
            counter++
        }
        return candidate
    }

    fun openFileIntent(context: Context, uriString: String?, mimeType: String) {
        if (uriString.isNullOrBlank()) return
        runCatching {
            val uri = uriString.toUri()
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Open with"))
        }
    }

    fun guessMimeFromName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val exp = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(exp.toDouble())
        return if (exp == 0) "$bytes B" else String.format(Locale.US, "%.1f %s", value, units[exp])
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return if (minutes > 0) "${minutes}m ${seconds}s" else "${seconds}s"
    }

    fun formatEta(seconds: Long): String {
        if (seconds <= 0L) return "Less than 1s"
        val m = seconds / 60L
        val s = seconds % 60L
        return if (m > 0) "${m}m ${s}s left" else "${s}s left"
    }
}
