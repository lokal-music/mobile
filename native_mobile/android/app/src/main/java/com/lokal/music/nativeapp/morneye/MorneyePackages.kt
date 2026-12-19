package com.lokal.music.nativeapp.morneye

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

class MorneyePackageError(message: String) : Exception(message)

data class MorneyeAddon(val key: String, val manifest: JSONObject, val enabled: Boolean) {
    val displayName: String get() = manifest.optString("displayName", key)
    val version: String get() = manifest.optString("version")
    val description: String get() = manifest.optString("description")
    val permissions: MorneyePermissions get() = MorneyePermissions.fromJson(manifest.optJSONObject("permissions"))
    val types: List<String>
        get() = manifest.optJSONArray("type")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
    val domains: List<String> get() = permissions.network
}

/** A search hit from an add-on. */
data class MorneyeResult(
    val addonKey: String,
    val addonName: String,
    val id: String,
    val title: String,
    val artist: String,
    val album: String?,
    val artworkUrl: String?,
    val durationMs: Long?
)

/** Installs, lists and runs Morneye add-on packages (.sflx / .morneye-ext / .spotiflac-ext zips). */
class MorneyePackages(private val context: Context) {
    private val root = File(context.filesDir, "morneye")
    private val packages = File(root, "packages")
    private val index = File(root, "index.json")
    private val storage = MorneyeStorage(context)
    private val runtimes = HashMap<String, MorneyeRuntime>()
    private val hosts = HashMap<String, MorneyeHost>()
    private val runtimeLock = Mutex()
    private val _addons = MutableStateFlow<List<MorneyeAddon>>(emptyList())
    val addons: StateFlow<List<MorneyeAddon>> = _addons.asStateFlow()
    private val appVersion: String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "2"
    } catch (_: Exception) { "2" }

    init {
        load()
    }

    private fun load() {
        val enabled = try { JSONObject(index.readText()).optJSONObject("enabled") ?: JSONObject() } catch (_: Exception) { JSONObject() }
        val found = packages.listFiles { f -> f.isDirectory }.orEmpty().mapNotNull { dir ->
            try {
                val manifest = validateManifest(JSONObject(File(dir, "manifest.json").readText()))
                MorneyeAddon(dir.name, manifest, enabled.optBoolean(dir.name, true))
            } catch (_: Exception) {
                null
            }
        }.sortedBy { it.displayName.lowercase() }
        _addons.value = found
    }

    private fun saveIndex() {
        root.mkdirs()
        val enabled = JSONObject()
        _addons.value.forEach { enabled.put(it.key, it.enabled) }
        index.writeText(JSONObject().put("enabled", enabled).toString())
    }

    // ---- install -------------------------------------------------------------------------

    suspend fun install(uri: Uri): MorneyeAddon = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { readLimited(it, 32 * 1024 * 1024) }
            ?: throw MorneyePackageError("Could not open that file")
        val files = unzip(bytes)
        val manifestBytes = files["manifest.json"]
        val codeBytes = files["index.js"]
        if (manifestBytes == null || codeBytes == null) {
            throw MorneyePackageError("A Morneye package needs manifest.json and index.js at its root")
        }
        if (codeBytes.size > 8 * 1024 * 1024) throw MorneyePackageError("Addon script exceeds 8 MB")
        val manifest = validateManifest(
            try { JSONObject(String(manifestBytes, Charsets.UTF_8)) } catch (_: Exception) { throw MorneyePackageError("Invalid Morneye package manifest") }
        )
        val key = manifest.getString("name")
        val dir = File(packages, key)
        val staging = File(packages, ".staging-$key").also { it.deleteRecursively(); it.mkdirs() }
        files.forEach { (name, data) ->
            val target = File(staging, name)
            if (!target.canonicalPath.startsWith(staging.canonicalPath + File.separator)) {
                throw MorneyePackageError("Addon package contains an unsafe archive path")
            }
            target.parentFile?.mkdirs()
            target.writeBytes(data)
        }
        runtimeLock.withLock { runtimes.remove(key)?.close() }
        dir.deleteRecursively()
        if (!staging.renameTo(dir)) throw MorneyePackageError("Could not store the add-on")
        val previous = _addons.value.firstOrNull { it.key == key }
        val addon = MorneyeAddon(key, manifest, previous?.enabled ?: true)
        _addons.value = (_addons.value.filter { it.key != key } + addon).sortedBy { it.displayName.lowercase() }
        saveIndex()
        addon
    }

    fun setEnabled(key: String, enabled: Boolean) {
        _addons.value = _addons.value.map { if (it.key == key) it.copy(enabled = enabled) else it }
        saveIndex()
        if (!enabled) runtimes.remove(key)?.close()
    }

    suspend fun uninstall(key: String) = withContext(Dispatchers.IO) {
        runtimeLock.withLock { runtimes.remove(key)?.close() }
        File(packages, key).deleteRecursively()
        storage.delete(key)
        _addons.value = _addons.value.filter { it.key != key }
        saveIndex()
    }

    // ---- running -------------------------------------------------------------------------

    private fun settings(addon: MorneyeAddon): JSONObject {
        val values = JSONObject()
        val schema = addon.manifest.optJSONArray("settings")
        if (schema != null) for (i in 0 until schema.length()) {
            val field = schema.optJSONObject(i) ?: continue
            if (field.has("default") && field.has("key")) values.put(field.getString("key"), field.get("default"))
        }
        val saved = storage.read(addon.key, "settings")
        saved.keys().forEach { values.put(it, saved.get(it)) }
        return values
    }

    private suspend fun runtime(key: String): MorneyeRuntime = runtimeLock.withLock {
        val addon = _addons.value.firstOrNull { it.key == key }
        if (addon == null || !addon.enabled) throw MorneyePackageError("This addon is not installed or is turned off")
        runtimes[key]?.takeIf { !it.closed }?.let { return@withLock it }
        val code = withContext(Dispatchers.IO) { File(File(packages, key), "index.js").readText() }
        val bootstrap = withContext(Dispatchers.IO) { context.assets.open("morneye_bootstrap.js").bufferedReader().use { it.readText() } }
        val config = JSONObject()
            .put("permissions", addon.manifest.optJSONObject("permissions") ?: JSONObject())
            .put("signedSession", addon.manifest.opt("signedSession") ?: JSONObject.NULL)
            .put("settings", settings(addon))
            .put("rawFfmpeg", addon.manifest.optJSONObject("capabilities")?.opt("rawFfmpeg") ?: JSONObject.NULL)
            .put("heapMb", 64)
        val host = MorneyeHost(context, key, addon.permissions, storage, appVersion, File(context.cacheDir, "morneye/work/$key"))
        hosts[key] = host
        val started = MorneyeRuntime.start(code, bootstrap, config, host)
        runtimes[key] = started
        if (started.methods.contains("initialize")) started.invoke("initialize", JSONArray().put(settings(addon)))
        started
    }

    /**
     * Resolves one search hit to a local audio file: getTrack → checkAvailability → download.
     * The add-on does the provider work; the host only fetches and stores bytes in the add-on's cache folder.
     */
    suspend fun fetch(hit: MorneyeResult, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        val addon = _addons.value.firstOrNull { it.key == hit.addonKey && it.enabled }
            ?: throw MorneyePackageError("This addon is not installed or is turned off")
        if (!addon.manifest.optJSONObject("permissions").let { it?.optBoolean("file") == true }) {
            throw MorneyePackageError("${addon.displayName} has no file permission, so it cannot download")
        }
        val rt = runtime(addon.key)
        if (!rt.methods.contains("download")) throw MorneyePackageError("${addon.displayName} cannot download tracks")
        var track = JSONObject()
        if (rt.methods.contains("getTrack")) {
            (rt.invoke("getTrack", JSONArray().put(hit.id)) as? JSONObject)?.let { track = it }
        }
        if (track.length() == 0) {
            track.put("id", hit.id).put("name", hit.title).put("artists", hit.artist).put("duration_ms", hit.durationMs ?: 0)
        }
        var trackId = hit.id
        if (rt.methods.contains("checkAvailability")) {
            val options = JSONObject().put("track", track).put("duration_ms", track.opt("duration_ms") ?: 0)
            val ok = rt.invoke(
                "checkAvailability",
                JSONArray().put(track.optString("isrc")).put(track.optString("name")).put(track.optString("artists")).put(options),
                25_000
            ) as? JSONObject
            if (ok == null || !ok.optBoolean("available")) {
                throw MorneyePackageError(ok?.optString("reason")?.takeIf { it.isNotBlank() } ?: "The addon cannot provide this track")
            }
            trackId = ok.optString("track_id").ifBlank { ok.optString("trackId") }.ifBlank { hit.id }
        }
        val quality = settings(addon).optString("quality").ifBlank {
            addon.manifest.optJSONArray("qualityOptions")?.let { a ->
                (0 until a.length()).firstNotNullOfOrNull { i ->
                    val o = a.optJSONObject(i); o?.optString("id")?.takeIf { it.isNotBlank() } ?: a.optString(i).takeIf { it.isNotBlank() && o == null }
                }
            } ?: ""
        }
        val dir = File(context.cacheDir, "morneye/work/${addon.key}/${System.currentTimeMillis()}")
        dir.mkdirs()
        val out = File(dir, "audio.flac")
        val host = hosts[addon.key]
        host?.onProgress = onProgress
        try {
            val result = rt.invoke(
                "download",
                JSONArray().put(trackId).put(quality).put(out.path).put(JSONObject().put("resolutionTimeoutMs", 60000)),
                30 * 60_000L
            ) as? JSONObject
            if (result == null || !result.optBoolean("success")) {
                throw MorneyePackageError(result?.optString("error_message")?.takeIf { it.isNotBlank() }
                    ?: result?.optString("error")?.takeIf { it.isNotBlank() } ?: "The addon download failed")
            }
            if (result.has("decryption") || result.optString("decryption_key").isNotBlank()) {
                throw MorneyePackageError("This addon returns encrypted audio, which needs ffmpeg support that is not in this build yet")
            }
            val path = listOf("file_path", "filePath", "path").map { result.optString(it) }.firstOrNull { it.isNotBlank() } ?: out.path
            val file = File(path).canonicalFile
            val base = File(context.cacheDir, "morneye/work/${addon.key}").canonicalFile
            if (!file.path.startsWith(base.path + File.separator) || !file.isFile || file.length() == 0L) {
                throw MorneyePackageError("The addon produced no usable file")
            }
            return file
        } finally {
            host?.onProgress = null
        }
    }

    /** Searches every enabled add-on that can browse; one add-on's failure doesn't hide the others' results. */
    suspend fun search(query: String, limit: Int = 20): List<MorneyeResult> {
        val out = ArrayList<MorneyeResult>()
        for (addon in _addons.value.filter { it.enabled }) {
            try {
                out += searchOne(addon, query, limit)
            } catch (_: Throwable) {
                // reported per add-on by the UI later; skipped here
            }
        }
        return out
    }

    private suspend fun searchOne(addon: MorneyeAddon, query: String, limit: Int): List<MorneyeResult> {
        val rt = runtime(addon.key)
        val handler = addon.manifest.optJSONObject("urlHandler")
        val raw: Any? = when {
            handler?.optBoolean("enabled") == true && Regex("^[a-z]+:", RegexOption.IGNORE_CASE).containsMatchIn(query) && rt.methods.contains("handleUrl") ->
                rt.invoke("handleUrl", JSONArray().put(query))
            rt.methods.contains("searchTracks") -> rt.invoke("searchTracks", JSONArray().put(query).put(limit))
            rt.methods.contains("customSearch") -> rt.invoke(
                "customSearch",
                JSONArray().put(query).put(JSONObject().put("limit", limit).put("filter", "tracks"))
            )
            else -> null
        }
        val list: JSONArray = when (raw) {
            is JSONArray -> raw
            is JSONObject -> raw.optJSONArray("tracks")
                ?: raw.optJSONObject("album")?.optJSONArray("tracks")
                ?: raw.optJSONObject("artist")?.optJSONArray("top_tracks")
                ?: raw.optJSONObject("track")?.let { JSONArray().put(it) }
                ?: JSONArray()
            else -> JSONArray()
        }
        val results = ArrayList<MorneyeResult>()
        for (i in 0 until list.length()) {
            val t = list.optJSONObject(i) ?: continue
            val id = t.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: continue
            val title = t.optString("name").ifBlank { t.optString("title") }
            if (title.isBlank()) continue
            if (t.has("item_type") && t.optString("item_type") != "track") continue
            val artist = when (val a = t.opt("artists") ?: t.opt("artist")) {
                is String -> a
                is JSONArray -> (0 until a.length()).joinToString(", ") { idx -> a.opt(idx).let { v -> (v as? JSONObject)?.optString("name") ?: v.toString() } }
                is JSONObject -> a.optString("name")
                else -> ""
            }
            val album = when (val a = t.opt("album")) {
                is String -> a
                is JSONObject -> a.optString("name").ifBlank { a.optString("title") }
                else -> t.optString("album_name").ifBlank { null }
            }?.takeIf { it.isNotBlank() }
            val duration = (t.opt("duration_ms") as? Number)?.toLong()
                ?: (t.opt("duration") as? Number)?.toLong()?.let { if (it < 100_000) it * 1000 else it }
            results += MorneyeResult(addon.key, addon.displayName, id, title, artist, album, artwork(t), duration)
        }
        return results
    }

    private fun artwork(track: JSONObject): String? {
        for (key in listOf("images", "image", "cover_art", "cover_url", "coverUrl", "artwork_url", "artworkUrl", "thumbnail", "album_art", "albumArt")) {
            when (val v = track.opt(key)) {
                is String -> if (v.startsWith("http")) return v
                is JSONArray -> for (i in 0 until v.length()) {
                    val item = v.opt(i)
                    val url = if (item is JSONObject) item.optString("url") else item?.toString()
                    if (url != null && url.startsWith("http")) return url
                }
            }
        }
        (track.opt("album") as? JSONObject)?.let { album ->
            for (key in listOf("images", "image", "cover_art", "cover_url")) {
                when (val v = album.opt(key)) {
                    is String -> if (v.startsWith("http")) return v
                    is JSONArray -> if (v.length() > 0) (v.opt(0) as? JSONObject)?.optString("url")?.takeIf { it.startsWith("http") }?.let { return it }
                }
            }
        }
        return null
    }

    // ---- package checks ------------------------------------------------------------------

    private fun readLimited(stream: java.io.InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > limit) throw MorneyePackageError("Addon package exceeds 32 MB")
        }
        return out.toByteArray()
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val files = LinkedHashMap<String, ByteArray>()
        var total = 0L
        var count = 0
        try {
            ZipInputStream(bytes.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (++count > 100) throw MorneyePackageError("Addon package contains too many files")
                    val name = entry.name
                    val unsafe = name.isEmpty() || name.contains('\\') || name.startsWith("/") ||
                        Regex("^[A-Za-z]:").containsMatchIn(name) || name.split('/').any { it == ".." || it == "." } ||
                        files.containsKey(name)
                    if (unsafe) throw MorneyePackageError("Addon package contains an unsafe archive path")
                    if (entry.isDirectory) continue
                    val data = readLimited64(zip, 64L * 1024 * 1024 - total)
                    total += data.size
                    files[name] = data
                }
            }
        } catch (error: MorneyePackageError) {
            throw error
        } catch (_: Exception) {
            throw MorneyePackageError("This isn’t a Morneye package")
        }
        return files
    }

    private fun readLimited64(stream: java.io.InputStream, limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > limit) throw MorneyePackageError("Unpacked addon package exceeds 64 MB")
        }
        return out.toByteArray()
    }

    private fun compareVersions(a: String?, b: String?): Int {
        fun parts(v: String?) = (v ?: "0").split('.').map { it.toIntOrNull() ?: 0 }
        val l = parts(a)
        val r = parts(b)
        for (i in 0 until maxOf(l.size, r.size)) {
            val d = l.getOrElse(i) { 0 } - r.getOrElse(i) { 0 }
            if (d != 0) return d.coerceIn(-1, 1)
        }
        return 0
    }

    private fun validateManifest(json: JSONObject): JSONObject {
        val name = json.optString("name")
        if (!Regex("^[a-z0-9][a-z0-9_-]{0,99}$").matches(name) ||
            json.opt("displayName") !is String ||
            !Regex("""^\d+\.\d+\.\d+(?:[-+][\w.-]+)?$""").matches(json.optString("version"))
        ) throw MorneyePackageError("Invalid Morneye package manifest")
        val types = json.optJSONArray("type")?.let { a -> (0 until a.length()).map { a.optString(it) } }
        val linkReader = json.optJSONObject("urlHandler")?.optBoolean("enabled") == true
        if (types == null || !(types.contains("download_provider") || (types.contains("metadata_provider") && linkReader))) {
            throw MorneyePackageError("Only download-capable or playlist-link Morneye addons can be installed")
        }
        if (compareVersions(json.optString("minAppVersion").ifBlank { null }, COMPAT_VERSION) > 0) {
            throw MorneyePackageError("This addon requires Morneye compatibility ${json.optString("minAppVersion")}")
        }
        json.optJSONArray("requiredRuntimeFeatures")?.let { req ->
            for (i in 0 until req.length()) {
                val match = Regex("^([A-Za-z]+)@(\\d+)$").find(req.optString(i))
                val have = match?.let { FEATURES[it.groupValues[1]] }
                if (have == null || have < match.groupValues[2].toInt()) {
                    throw MorneyePackageError("Unsupported runtime feature: ${req.optString(i)}")
                }
            }
        }
        val permissions = json.optJSONObject("permissions")
        val network = permissions?.optJSONArray("network")
        if (network == null || network.length() > 100 ||
            (0 until network.length()).any { !Regex("^(?:\\*\\.)?[a-z0-9.-]+$", RegexOption.IGNORE_CASE).matches(network.opt(it) as? String ?: "") }
        ) throw MorneyePackageError("Invalid addon network permissions")
        if (json.optJSONObject("signedSession") != null && permissions?.optBoolean("storage") != true) {
            throw MorneyePackageError("Signed sessions require storage permission")
        }
        if ((json.optJSONArray("settings")?.length() ?: 0) > 100 || (json.optJSONArray("qualityOptions")?.length() ?: 0) > 30) {
            throw MorneyePackageError("Addon manifest is too large")
        }
        return json
    }

    private companion object {
        const val COMPAT_VERSION = "5.3.0"
        val FEATURES = mapOf(
            "signedSession" to 3, "sessionRefresh" to 1, "sessionGrant" to 1, "globalAction" to 1,
            "webviewAuth" to 1, "downloadSegments" to 1, "patternedFileTransform" to 1,
            "preparedContext" to 1, "accountForms" to 1, "accountDownloadMode" to 1,
            "directMedia" to 1, "deferredPreview" to 1
        )
    }
}
