package com.lokal.music.nativeapp.audio

import android.content.Context
import android.net.Uri
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.InnerTubeLogLevel
import com.metrolist.innertubex.InnerTubeLogger
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.PoTokenResult
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.extraction.generateClientPlaybackNonce
import com.metrolist.innertubex.models.YouTubeLocale
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ResolvedNativeVideo(
    val videoId: String,
    val audioUrl: String,
    val videoUrl: String,
    val headers: Map<String, String>,
    val height: Int?
)

data class ResolvedNativeAudio(
    val videoId: String,
    val audioUrl: String,
    val headers: Map<String, String>,
    val codec: String,
    val bitrateKbps: Int
)

/**
 * Self-contained Android native InnerTubeX music-video resolver for `MergingMediaSource`.
 * Walks non-PoToken clients, validates both adaptive `googlevideo.com` legs via byte-range
 * preflight probing, excludes refused client profiles for 10 minutes, and returns `null`
 * cleanly so the UI transparently falls back to YouTube's official IFrame embed.
 */
object NativeMusicVideoResolver {
    private const val PLAYER_CONFIG_URL =
        "https://raw.githubusercontent.com/ZemerTeam/zemer-cipher/master/library/src/main/assets/player_configs.json"
    private const val EXCLUDE_MS = 600_000L
    private const val KEPT_PLAYERS = 3

    private val resolveMutex = Mutex()
    private val excluded = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()

    @Volatile
    private var initialized = false
    private var okHttp: OkHttpClient? = null
    private var extractor: InnerTubeExtractor? = null
    private var innerTube: InnerTube? = null

    fun isPlayableMediaUrl(value: String): Boolean {
        val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme == "https" &&
            (host == "googlevideo.com" || host.endsWith(".googlevideo.com"))
    }

    private suspend fun ensureInit(context: Context): Pair<InnerTube, InnerTubeExtractor> {
        val existingTube = innerTube
        val existingExt = extractor
        if (initialized && existingTube != null && existingExt != null) {
            return existingTube to existingExt
        }
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("innertubex_player_config", Context.MODE_PRIVATE)
        val playerDir = File(appCtx.filesDir, "innertubex_players").apply { mkdirs() }

        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
        okHttp = client

        val http = HttpClient(OkHttp) {
            engine { preconfigured = client }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true })
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 25_000
                connectTimeoutMillis = 12_000
                socketTimeoutMillis = 18_000
            }
            expectSuccess = false
        }

        val logger = InnerTubeLogger { event ->
            if (event.level == InnerTubeLogLevel.DEBUG) return@InnerTubeLogger
        }

        val repo = object : PlayerConfigRepository {
            override val enabled: Boolean = true
            override val sourceUrl: String = PLAYER_CONFIG_URL
            override val defaultSourceUrl: String = PLAYER_CONFIG_URL
            override var cachedJson: String
                get() = prefs.getString("json", "").orEmpty()
                set(value) { prefs.edit().putString("json", value).apply() }
            override var cachedAtMs: Long
                get() = prefs.getLong("cached_at_ms", 0L)
                set(value) { prefs.edit().putLong("cached_at_ms", value).apply() }
            override var cachedSourceUrl: String
                get() = prefs.getString("source_url", "").orEmpty()
                set(value) { prefs.edit().putString("source_url", value).apply() }
            override var cachedEtag: String
                get() = prefs.getString("etag", "").orEmpty()
                set(value) { prefs.edit().putString("etag", value).apply() }
        }

        val tokenProvider = object : TokenProvider {
            override val capabilities = TokenProviderCapabilities(
                providers = emptySet(),
                usesWebView = false
            )
            override suspend fun getPoToken(
                videoId: String,
                visitorData: String,
                cookie: String?
            ): PoTokenResult? = null
            override suspend fun close() {}
        }

        val tube = InnerTube(http, logger = logger)
        val remoteStore = RemotePlayerConfigStore(http, repo, logger)
        val cipherService = YouTubeCipherService(http, remoteStore, logger)
        cipherService.setPreprocessedPlayerCache(
            read = { key -> File(playerDir, key).takeIf { it.isFile }?.readText() },
            write = { key, value ->
                val file = File(playerDir, key)
                if (value == null) {
                    file.delete()
                } else {
                    val tmp = File(playerDir, "$key.tmp")
                    tmp.writeText(value)
                    tmp.renameTo(file)
                    playerDir.listFiles()
                        ?.filter { !it.name.endsWith(".tmp") }
                        ?.sortedByDescending { it.lastModified() }
                        ?.drop(KEPT_PLAYERS)
                        ?.forEach { it.delete() }
                }
            }
        )
        val ext = InnerTubeExtractor(
            configParser = YtConfigParserImpl(http, tube, remoteStore, logger),
            cipherService = cipherService,
            innerTube = tube,
            tokenProvider = tokenProvider,
            logger = logger
        )
        innerTube = tube
        extractor = ext
        initialized = true
        return tube to ext
    }

    private fun excludedFor(videoId: String): Set<String> {
        val now = System.currentTimeMillis()
        val map = excluded[videoId] ?: return emptySet()
        map.entries.removeIf { it.value <= now }
        return map.keys.toSet()
    }

    private fun excludeProfile(videoId: String, profileId: String) {
        excluded.getOrPut(videoId) { ConcurrentHashMap() }[profileId] =
            System.currentTimeMillis() + EXCLUDE_MS
    }

    private suspend fun probeLeg(url: String, headers: Map<String, String>): Boolean =
        withContext(Dispatchers.IO) {
            val client = okHttp ?: return@withContext false
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=0-16383")
                    .apply { headers.forEach { (k, v) -> header(k, v) } }
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code != 200 && resp.code != 206) return@withContext false
                    val body = resp.body ?: return@withContext false
                    val ct = resp.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
                    val buf = Buffer()
                    val read = body.source().read(buf, 16_384L)
                    if (read <= 0L) return@withContext false
                    val prefix = buf.clone().readUtf8(minOf(buf.size, 96L)).trimStart().lowercase()
                    if (prefix.startsWith("<!doctype html") || prefix.startsWith("<html") || prefix.startsWith("<?xml")) {
                        return@withContext false
                    }
                    ct.isEmpty() || ct.startsWith("audio/") || ct.startsWith("video/") || ct == "application/octet-stream"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            }
        }

    suspend fun resolvePlayableVideo(
        context: Context,
        videoId: String,
        maxVideoHeight: Int = 1080,
        maxAttempts: Int = 3
    ): ResolvedNativeVideo? = withContext(Dispatchers.IO) {
        if (!Regex("^[A-Za-z0-9_-]{11}$").matches(videoId)) return@withContext null
        resolveMutex.withLock {
            val (tube, ext) = try {
                ensureInit(context)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                return@withLock null
            }

            val loc = Locale.getDefault()
            tube.locale = YouTubeLocale(
                gl = loc.country.ifBlank { "US" },
                hl = loc.language.ifBlank { "en" }
            )

            repeat(maxAttempts.coerceIn(1, 3)) {
                val stream = try {
                    ext.extract(
                        videoId = videoId,
                        hints = ContentHints(
                            wantVideo = true,
                            maxVideoHeight = maxVideoHeight.coerceIn(144, 2160)
                        ).withStreamCapabilities(
                            allowHls = false,
                            allowSabr = false,
                            allowBoundedRange = true
                        ),
                        excludedClients = excludedFor(videoId),
                        audioQuality = AudioQuality.AUTO,
                        clientPlaybackNonce = generateClientPlaybackNonce()
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    return@withLock null
                } ?: return@withLock null

                if (stream.sabrBootstrap != null) {
                    excludeProfile(videoId, stream.profileId)
                    return@repeat
                }
                val audioUrl = stream.audioUrl
                val videoUrl = stream.videoUrl
                if (videoUrl.isNullOrBlank() ||
                    !isPlayableMediaUrl(audioUrl) ||
                    !isPlayableMediaUrl(videoUrl)
                ) {
                    excludeProfile(videoId, stream.profileId)
                    return@repeat
                }

                val audioOk = probeLeg(audioUrl, stream.headers)
                val videoOk = if (audioOk) probeLeg(videoUrl, stream.headers) else false
                if (audioOk && videoOk) {
                    return@withLock ResolvedNativeVideo(
                        videoId = videoId,
                        audioUrl = audioUrl,
                        videoUrl = videoUrl,
                        headers = stream.headers,
                        height = stream.videoHeight
                    )
                }
                excludeProfile(videoId, stream.profileId)
            }
            null
        }
    }

    suspend fun resolvePlayableAudio(
        context: Context,
        videoId: String,
        cookieHeader: String? = null,
        visitorData: String? = null,
        maxAttempts: Int = 3
    ): ResolvedNativeAudio? = withContext(Dispatchers.IO) {
        if (!Regex("^[A-Za-z0-9_-]{11}$").matches(videoId)) return@withContext null
        resolveMutex.withLock {
            val (tube, ext) = try {
                ensureInit(context)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                return@withLock null
            }

            val loc = Locale.getDefault()
            tube.locale = YouTubeLocale(
                gl = loc.country.ifBlank { "US" },
                hl = loc.language.ifBlank { "en" }
            )
            if (!cookieHeader.isNullOrBlank()) {
                runCatching { tube.cookie = cookieHeader }
            }
            if (!visitorData.isNullOrBlank()) {
                runCatching { tube.visitorData = visitorData }
            }

            repeat(maxAttempts.coerceIn(1, 3)) {
                val stream = try {
                    ext.extract(
                        videoId = videoId,
                        hints = ContentHints(
                            wantVideo = false
                        ).withStreamCapabilities(
                            allowHls = false,
                            allowSabr = false,
                            allowBoundedRange = true
                        ),
                        excludedClients = excludedFor(videoId),
                        audioQuality = AudioQuality.AUTO,
                        clientPlaybackNonce = generateClientPlaybackNonce()
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    return@withLock null
                } ?: return@withLock null

                if (stream.sabrBootstrap != null || !isPlayableMediaUrl(stream.audioUrl)) {
                    excludeProfile(videoId, stream.profileId)
                    return@repeat
                }
                if (probeLeg(stream.audioUrl, stream.headers)) {
                    val mime = stream.mimeType.orEmpty().lowercase()
                    val codec = when {
                        mime.contains("opus") || mime.contains("webm") -> "OPUS"
                        mime.contains("flac") -> "FLAC"
                        else -> "AAC"
                    }
                    val kbps = ((stream.bitrate ?: 0) / 1000).coerceAtLeast(64)
                    return@withLock ResolvedNativeAudio(
                        videoId = videoId,
                        audioUrl = stream.audioUrl,
                        headers = stream.headers,
                        codec = codec,
                        bitrateKbps = kbps
                    )
                }
                excludeProfile(videoId, stream.profileId)
            }
            null
        }
    }
}
