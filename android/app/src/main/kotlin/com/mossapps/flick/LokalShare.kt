package com.mossapps.flick

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Native Android share handler registered on `dev.fluttercommunity.plus/share`.
 *
 * Fixes three failure modes on modern Android / Samsung OneUI (Android 14+):
 * 1. Stages `content://` (SAF / MediaStore) URIs through `ContentResolver`
 *    into the app's `FileProvider` cache instead of failing on `File(path)`.
 * 2. Attaches `ClipData` alongside `EXTRA_STREAM` + `FLAG_GRANT_READ_URI_PERMISSION`
 *    so OneUI Sharesheet / Quick Share and target apps receive URI grants without
 *    requiring package visibility queries.
 * 3. Avoids `PendingIntent.FLAG_MUTABLE` chooser callbacks and never passes a
 *    non-serializable `Throwable` in `MethodChannel.Result.error(...)`.
 */
object LokalShare {
    private const val CHANNEL = "dev.fluttercommunity.plus/share"
    private const val RESULT_UNAVAILABLE = "dev.fluttercommunity.plus/share/unavailable"
    private const val MAX_STAGING_BATCHES = 3

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile
    private var activityRef: WeakReference<Activity>? = null

    fun register(messenger: BinaryMessenger, activity: Activity) {
        activityRef = WeakReference(activity)
        val appContext = activity.applicationContext
        MethodChannel(messenger, CHANNEL).setMethodCallHandler { call, result ->
            handle(call, result, appContext)
        }
    }

    private fun handle(
        call: MethodCall,
        result: MethodChannel.Result,
        appContext: Context,
    ) {
        if (call.method != "share") {
            result.notImplemented()
            return
        }
        val args = call.arguments as? Map<*, *>
        if (args == null) {
            result.error("SHARE_INVALID_ARGS", "Share arguments must be a map.", null)
            return
        }

        val text = args["text"] as? String
        val uri = args["uri"] as? String
        val subject = args["subject"] as? String
        val title = args["title"] as? String
        val paths = (args["paths"] as? List<*>)?.filterIsInstance<String>()
        val mimeTypes = (args["mimeTypes"] as? List<*>)?.filterIsInstance<String>()

        if (paths == null && text.isNullOrEmpty() && uri.isNullOrEmpty()) {
            result.error("SHARE_EMPTY", "No share content provided.", null)
            return
        }

        worker.execute {
            try {
                val fileUris = paths?.let { stagePaths(appContext, it, mimeTypes) }
                val chooserIntent = buildChooserIntent(
                    context = appContext,
                    fileUris = fileUris,
                    mimeTypes = mimeTypes,
                    text = text,
                    uri = uri,
                    subject = subject,
                    title = title,
                )
                main.post {
                    try {
                        val activity = activityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
                        if (activity != null) {
                            activity.startActivity(chooserIntent)
                        } else {
                            chooserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            appContext.startActivity(chooserIntent)
                        }
                        result.success(RESULT_UNAVAILABLE)
                    } catch (e: Throwable) {
                        result.error(
                            "SHARE_FAILED",
                            e.message ?: "Could not open the Android share sheet.",
                            null,
                        )
                    }
                }
            } catch (e: Throwable) {
                main.post {
                    result.error(
                        "SHARE_FAILED",
                        e.message ?: "Could not prepare content for sharing.",
                        null,
                    )
                }
            }
        }
    }

    internal fun buildChooserIntent(
        context: Context,
        fileUris: ArrayList<Uri>?,
        mimeTypes: List<String>?,
        text: String?,
        uri: String?,
        subject: String?,
        title: String?,
    ): Intent {
        val shareIntent = Intent()
        if (fileUris == null) {
            shareIntent.apply {
                action = Intent.ACTION_SEND
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, uri ?: text)
                if (!subject.isNullOrBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
                if (!title.isNullOrBlank()) putExtra(Intent.EXTRA_TITLE, title)
            }
        } else {
            if (fileUris.isEmpty()) {
                throw IOException("Error sharing files: No files found")
            }
            if (fileUris.size == 1) {
                val mime = mimeTypes?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "*/*"
                shareIntent.apply {
                    action = Intent.ACTION_SEND
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, fileUris.first())
                }
            } else {
                shareIntent.apply {
                    action = Intent.ACTION_SEND_MULTIPLE
                    type = reduceMimeTypes(mimeTypes)
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, fileUris)
                }
            }
            shareIntent.apply {
                if (!text.isNullOrBlank()) putExtra(Intent.EXTRA_TEXT, text)
                if (!subject.isNullOrBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
                if (!title.isNullOrBlank()) putExtra(Intent.EXTRA_TITLE, title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            // Attach ClipData so Android 14+ / Samsung OneUI Sharesheet propagates
            // FLAG_GRANT_READ_URI_PERMISSION to the chooser preview and receiving apps.
            val label = title?.takeIf { it.isNotBlank() }
                ?: subject?.takeIf { it.isNotBlank() }
                ?: "Share"
            val clipData = ClipData.newUri(context.contentResolver, label, fileUris.first())
            for (i in 1 until fileUris.size) {
                clipData.addItem(ClipData.Item(fileUris[i]))
            }
            shareIntent.clipData = clipData
        }

        val chooser = Intent.createChooser(shareIntent, title)
        if (fileUris != null) {
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return chooser
    }

    private fun stagePaths(
        context: Context,
        paths: List<String>,
        mimeTypes: List<String>?,
    ): ArrayList<Uri> {
        if (paths.isEmpty()) {
            throw IOException("Error sharing files: No files found")
        }
        val shareRoot = File(context.cacheDir, "share_plus")
        if (!shareRoot.exists()) {
            shareRoot.mkdirs()
        }
        pruneOldBatches(shareRoot)

        val authority = "${context.packageName}.flutter.share_provider"
        val batchDir = File(shareRoot, "b_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}")
        val uris = ArrayList<Uri>(paths.size)

        for ((index, rawPath) in paths.withIndex()) {
            if (rawPath.isBlank()) {
                throw IOException("Each path must not be empty")
            }
            val mimeHint = mimeTypes?.getOrNull(index)
            val stagedFile = when {
                rawPath.startsWith("content://", ignoreCase = true) -> {
                    if (!batchDir.exists()) batchDir.mkdirs()
                    copyContentUriToDir(context, Uri.parse(rawPath), batchDir, mimeHint, index)
                }
                else -> {
                    val filePath = if (rawPath.startsWith("file://", ignoreCase = true)) {
                        Uri.parse(rawPath).path ?: rawPath
                    } else {
                        rawPath
                    }
                    val source = File(filePath)
                    if (!source.exists() || !source.isFile) {
                        throw IOException("The file to share could not be found.")
                    }
                    if (isInsideDirectory(source, shareRoot)) {
                        source
                    } else {
                        if (!batchDir.exists()) batchDir.mkdirs()
                        val safeName = sanitizeFileName(source.name, mimeHint, index)
                        val dest = uniqueFile(batchDir, safeName)
                        source.inputStream().use { input ->
                            dest.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        dest
                    }
                }
            }
            uris.add(FileProvider.getUriForFile(context, authority, stagedFile))
        }
        return uris
    }

    private fun copyContentUriToDir(
        context: Context,
        uri: Uri,
        targetDir: File,
        mimeHint: String?,
        index: Int,
    ): File {
        val resolver = context.contentResolver
        val displayName = queryDisplayName(context, uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')
        val resolvedMime = mimeHint?.takeIf { it.isNotBlank() && it != "*/*" }
            ?: runCatching { resolver.getType(uri) }.getOrNull()
        val safeName = sanitizeFileName(displayName, resolvedMime, index)
        val dest = uniqueFile(targetDir, safeName)
        val input = resolver.openInputStream(uri)
            ?: throw IOException("Could not open shared file from content URI.")
        input.use { stream ->
            dest.outputStream().use { output ->
                stream.copyTo(output)
            }
        }
        return dest
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (col >= 0) cursor.getString(col) else null
                } else {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    internal fun sanitizeFileName(rawName: String?, mimeType: String?, index: Int): String {
        val cleaned = rawName
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.replace(Regex("[\\x00-\\x1F:*?\"<>|]"), "_")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != "." && it != ".." }
        if (cleaned != null) {
            if (cleaned.contains('.')) return cleaned
            val ext = extensionForMime(mimeType)
            return if (ext != null) "$cleaned.$ext" else cleaned
        }
        val ext = extensionForMime(mimeType) ?: "bin"
        return "shared_${index + 1}.$ext"
    }

    private fun extensionForMime(mimeType: String?): String? {
        if (mimeType.isNullOrBlank() || mimeType == "*/*" || mimeType == "application/octet-stream") {
            return null
        }
        return MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$counter$ext")
            counter++
        }
        return candidate
    }

    private fun isInsideDirectory(file: File, root: File): Boolean {
        return try {
            val rootPath = root.canonicalPath + File.separator
            file.canonicalPath.startsWith(rootPath)
        } catch (_: IOException) {
            false
        }
    }

    private fun pruneOldBatches(shareRoot: File) {
        val children = shareRoot.listFiles() ?: return
        if (children.size <= MAX_STAGING_BATCHES) return
        children
            .sortedByDescending { it.lastModified() }
            .drop(MAX_STAGING_BATCHES)
            .forEach { it.deleteRecursively() }
    }

    internal fun reduceMimeTypes(mimeTypes: List<String>?): String {
        if (mimeTypes.isNullOrEmpty()) return "*/*"
        if (mimeTypes.size == 1) return mimeTypes.first()
        var common = mimeTypes.first()
        for (i in 1 until mimeTypes.size) {
            if (common != mimeTypes[i]) {
                val baseA = common.substringBefore('/', "*")
                val baseB = mimeTypes[i].substringBefore('/', "*")
                if (baseA == baseB && baseA != "*") {
                    common = "$baseA/*"
                } else {
                    return "*/*"
                }
            }
        }
        return common
    }
}
