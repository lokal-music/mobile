package com.mossapps.flick

import android.content.ContentResolver
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.util.Locale

/**
 * Writes audio files into shared Music storage through Android's MediaStore API
 * (API 29+). Works under strict Scoped Storage (Android 10–16, including Samsung
 * OneUI) without requiring MANAGE_EXTERNAL_STORAGE.
 */
object MediaStoreMusicWriter {
    private val allowedRootDirectories = setOf(
        "Music",
        "Alarms",
        "Audiobooks",
        "Notifications",
        "Podcasts",
        "Recordings",
        "Ringtones",
    )

    internal fun isSafeSegment(segment: String): Boolean =
        segment.isNotBlank() &&
            segment != "." &&
            segment != ".." &&
            segment.none { it == '/' || it == '\\' || it.code < 32 }

    internal fun audioMimeTypeForName(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "mp3" -> "audio/mpeg"
            "m4a", "mp4", "m4b" -> "audio/mp4"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "ogg", "oga" -> "audio/ogg"
            "opus" -> "audio/opus"
            "wav" -> "audio/wav"
            "aif", "aiff" -> "audio/aiff"
            "wma" -> "audio/x-ms-wma"
            "wv" -> "audio/x-wavpack"
            "dsf" -> "audio/dsf"
            "dff" -> "audio/dff"
            "alac" -> "audio/alac"
            else -> "audio/mpeg"
        }
    }

    internal fun buildRelativePath(
        directories: List<String>,
        rootDirectory: String = "Music",
    ): String {
        val cleanRoot = rootDirectory.trim().trim('/')
        require(cleanRoot in allowedRootDirectories) {
            "Unsupported MediaStore audio root directory: $rootDirectory"
        }
        require(directories.size <= 8 && directories.all { isSafeSegment(it) }) {
            "Invalid MediaStore directory segments"
        }
        if (directories.isEmpty()) return cleanRoot
        return "$cleanRoot/${directories.joinToString("/")}"
    }

    fun save(
        contentResolver: ContentResolver,
        sourcePath: String,
        directories: List<String>,
        fileName: String,
        rootDirectory: String = Environment.DIRECTORY_MUSIC,
    ): Map<String, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw UnsupportedOperationException("MediaStore RELATIVE_PATH requires Android 10+")
        }
        require(isSafeSegment(fileName)) { "Invalid file name" }
        val input = File(sourcePath)
        require(input.isFile && input.length() > 0L) { "Source audio file is missing or empty" }

        val relativePath = buildRelativePath(directories, rootDirectory)
        val mimeType = audioMimeTypeForName(fileName)
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }

        val itemUri = contentResolver.insert(collection, values)
            ?: error("MediaStore refused to create destination entry")

        try {
            val bytes = contentResolver.openOutputStream(itemUri, "w")?.use { output ->
                input.inputStream().use { stream ->
                    stream.copyTo(output, 1024 * 1024).also { output.flush() }
                }
            } ?: error("Cannot open MediaStore output stream")
            require(bytes == input.length()) {
                "Incomplete MediaStore write ($bytes != ${input.length()})"
            }

            val publish = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            val publishedRows = contentResolver.update(itemUri, publish, null, null)
            require(publishedRows > 0) {
                "MediaStore failed to publish destination entry"
            }

            var resolvedPath: String? = null
            var actualName = fileName
            try {
                contentResolver.query(
                    itemUri,
                    arrayOf(
                        MediaStore.Audio.Media.DATA,
                        MediaStore.Audio.Media.DISPLAY_NAME,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val dataIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                        if (dataIdx >= 0) {
                            resolvedPath = cursor.getString(dataIdx)?.takeIf { it.isNotBlank() }
                        }
                        val nameIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                        if (nameIdx >= 0) {
                            actualName = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: actualName
                        }
                    }
                }
            } catch (_: Exception) {
                // The file is already published; fall back to the content URI and requested name.
            }

            val result = mutableMapOf(
                "uri" to itemUri.toString(),
                "name" to actualName,
            )
            if (resolvedPath != null) {
                result["path"] = resolvedPath!!
            }
            return result
        } catch (e: Exception) {
            try {
                contentResolver.delete(itemUri, null, null)
            } catch (_: Exception) {
                // Best-effort cleanup of the pending entry.
            }
            throw e
        }
    }
}
