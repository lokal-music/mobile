package com.lokal.music.nativeapp.cast

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import com.lokal.music.nativeapp.model.CastDevice
import com.lokal.music.nativeapp.model.LocalOutputRoute
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * 1:1 port of Flutter's `CastController.kt` + `CastMediaLoad.kt` for Google Home / Chromecast
 * and local MediaRouter output routes. GMS-safe so GMS-free devices never crash at startup.
 */
class CastManager(private val context: Context) {
    private val mediaRouter: MediaRouter by lazy { MediaRouter.getInstance(context) }
    private val castContext: CastContext? by lazy {
        try {
            CastContext.getSharedInstance(context)
        } catch (e: Throwable) {
            Log.w("CastManager", "Cast SDK unavailable: ${e.message}")
            null
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    private val routeSelector: MediaRouteSelector = MediaRouteSelector.Builder()
        .addControlCategory(CastMediaControlIntent.categoryForCast("2060B9B3"))
        .build()

    private var connectedSession: CastSession? = null
    private var activeRouteId: String? = null
    private var attachedClient: RemoteMediaClient? = null
    private var mediaClientCallback: RemoteMediaClient.Callback? = null
    private var statusTicker: Runnable? = null
    private var lastVolume: Double? = null
    private var onConnectCallback: ((Result<Unit>) -> Unit)? = null
    private var pendingRouteId: String? = null

    var onStatus: ((positionMs: Long, durationMs: Long, playing: Boolean, finished: Boolean) -> Unit)? = null
    var onVolumeChanged: ((Double) -> Unit)? = null
    var onSessionEnded: (() -> Unit)? = null

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) = onSessionReady(session)
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = onSessionReady(session)
        override fun onSessionEnded(session: CastSession, error: Int) {
            if (connectedSession != null && connectedSession !== session) return
            connectedSession = null
            activeRouteId = null
            detachClient()
            onConnectCallback?.invoke(Result.failure(RuntimeException("Cast session ended")))
            onConnectCallback = null
            onSessionEnded?.invoke()
        }
        override fun onSessionStarting(p0: CastSession) {}
        override fun onSessionStartFailed(p0: CastSession, code: Int) {
            onConnectCallback?.invoke(Result.failure(RuntimeException("Could not start Cast session ($code)")))
            onConnectCallback = null
        }
        override fun onSessionEnding(p0: CastSession) {}
        override fun onSessionResuming(p0: CastSession, p1: String) {}
        override fun onSessionResumeFailed(p0: CastSession, code: Int) {
            onConnectCallback?.invoke(Result.failure(RuntimeException("Could not resume Cast session ($code)")))
            onConnectCallback = null
        }
        override fun onSessionSuspended(session: CastSession, reason: Int) {
            if (connectedSession === session) detachClient()
        }
    }

    private val routerCallback = object : MediaRouter.Callback() {
        override fun onRouteVolumeChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
            if (route.id == activeRouteId && route.isSelected &&
                route.playbackType == MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE && route.volumeMax > 0
            ) {
                onVolumeChanged?.invoke(route.volume.toDouble() / route.volumeMax.toDouble())
            }
        }
    }

    fun start() {
        handler.post {
            try {
                castContext?.sessionManager?.addSessionManagerListener(sessionListener, CastSession::class.java)
                mediaRouter.addCallback(routeSelector, routerCallback, MediaRouter.CALLBACK_FLAG_UNFILTERED_EVENTS)
            } catch (_: Throwable) {}
        }
    }

    private fun onSessionReady(session: CastSession) {
        if (pendingRouteId != null && mediaRouter.selectedRoute.id != pendingRouteId) return
        connectedSession = session
        activeRouteId = mediaRouter.selectedRoute.id
        pendingRouteId = null
        attachClient(session)
        onConnectCallback?.invoke(Result.success(Unit))
        onConnectCallback = null
    }

    private fun attachClient(session: CastSession) {
        val client = session.remoteMediaClient ?: return
        detachClient()
        attachedClient = client
        val cb = object : RemoteMediaClient.Callback() {
            override fun onStatusUpdated() {
                emitStatus(client)
                emitVolumeIfChanged()
            }
        }
        mediaClientCallback = cb
        client.registerCallback(cb)
        try { client.requestStatus() } catch (_: Throwable) {}
        val tick = object : Runnable {
            override fun run() {
                if (connectedSession == null) return
                emitStatus(client)
                emitVolumeIfChanged()
                handler.postDelayed(this, 1000L)
            }
        }
        statusTicker = tick
        handler.postDelayed(tick, 1000L)
    }

    private fun detachClient() {
        statusTicker?.let { handler.removeCallbacks(it) }
        statusTicker = null
        mediaClientCallback?.let { attachedClient?.unregisterCallback(it) }
        mediaClientCallback = null
        attachedClient = null
        lastVolume = null
    }

    private fun emitStatus(client: RemoteMediaClient) {
        val st = client.mediaStatus
        val finished = st?.playerState == MediaStatus.PLAYER_STATE_IDLE && st.idleReason == MediaStatus.IDLE_REASON_FINISHED
        onStatus?.invoke(
            client.approximateStreamPosition.coerceAtLeast(0L),
            client.streamDuration.coerceAtLeast(0L),
            client.isPlaying,
            finished
        )
    }

    private fun emitVolumeIfChanged() {
        val v = getVolume() ?: return
        if (v != lastVolume) {
            lastVolume = v
            onVolumeChanged?.invoke(v)
        }
    }

    suspend fun discoverChromecast(timeoutMs: Long = 3500L): List<CastDevice> =
        suspendCancellableCoroutine { cont ->
            handler.post {
                if (castContext == null) {
                    if (cont.isActive) cont.resume(emptyList())
                    return@post
                }
                val scanCb = object : MediaRouter.Callback() {}
                try {
                    mediaRouter.addCallback(routeSelector, scanCb, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(emptyList())
                    return@post
                }
                val finish = Runnable {
                    try { mediaRouter.removeCallback(scanCb) } catch (_: Throwable) {}
                    val found = try {
                        mediaRouter.routes
                            .filter { !it.isDefault && it.isEnabled && it.matchesSelector(routeSelector) }
                            .map {
                                CastDevice(
                                    id = it.id,
                                    name = it.name?.toString()?.takeIf { n -> n.isNotBlank() } ?: "Chromecast",
                                    backend = "chromecast",
                                    isSonos = false
                                )
                            }
                    } catch (_: Throwable) { emptyList() }
                    if (cont.isActive) cont.resume(found)
                }
                handler.postDelayed(finish, timeoutMs)
                cont.invokeOnCancellation {
                    handler.removeCallbacks(finish)
                    try { mediaRouter.removeCallback(scanCb) } catch (_: Throwable) {}
                }
            }
        }

    fun getLocalOutputRoutes(): List<LocalOutputRoute> = try {
        mediaRouter.routes
            .filter { !it.isDefault && it.playbackType == MediaRouter.RouteInfo.PLAYBACK_TYPE_LOCAL }
            .map { r ->
                val type = when (r.deviceType) {
                    MediaRouter.RouteInfo.DEVICE_TYPE_SPEAKER -> "Speaker"
                    3 -> "Bluetooth" // DEVICE_TYPE_BLUETOOTH_A2DP
                    MediaRouter.RouteInfo.DEVICE_TYPE_TV -> "TV / Receiver"
                    MediaRouter.RouteInfo.DEVICE_TYPE_GROUP -> "Group"
                    else -> "Audio Output"
                }
                LocalOutputRoute(
                    id = r.id,
                    name = r.name?.toString().orEmpty().ifBlank { type },
                    type = type,
                    selected = r.isSelected
                )
            }
    } catch (_: Throwable) {
        emptyList()
    }

    fun selectLocalOutputRoute(id: String): Boolean = try {
        val target = if (id == "__phone__") mediaRouter.defaultRoute
        else mediaRouter.routes.firstOrNull {
            it.id == id && it.playbackType == MediaRouter.RouteInfo.PLAYBACK_TYPE_LOCAL
        } ?: return false
        mediaRouter.selectRoute(target)
        true
    } catch (_: Throwable) {
        false
    }

    fun connect(routeId: String, onResult: (Result<Unit>) -> Unit) {
        handler.post {
            val manager = castContext?.sessionManager
            if (manager == null) {
                onResult(Result.failure(IllegalStateException("Google Cast is unavailable on this device")))
                return@post
            }
            val target = mediaRouter.routes.firstOrNull { it.id == routeId && it.matchesSelector(routeSelector) }
            if (target == null) {
                onResult(Result.failure(IllegalStateException("Cast receiver is no longer available")))
                return@post
            }
            val existing = manager.currentCastSession
            if (existing?.isConnected == true && mediaRouter.selectedRoute.id == routeId) {
                connectedSession = existing
                activeRouteId = routeId
                attachClient(existing)
                onResult(Result.success(Unit))
                return@post
            }
            pendingRouteId = routeId
            onConnectCallback = onResult
            try {
                mediaRouter.selectRoute(target)
            } catch (e: Throwable) {
                onConnectCallback = null
                pendingRouteId = null
                onResult(Result.failure(e))
            }
        }
    }

    fun load(
        url: String,
        title: String,
        artist: String,
        album: String,
        artworkUrl: String?,
        contentType: String,
        autoplay: Boolean,
        positionMs: Long,
        trackId: String
    ) {
        handler.post {
            val client = (connectedSession ?: castContext?.sessionManager?.currentCastSession)?.remoteMediaClient ?: return@post
            val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
                putString(MediaMetadata.KEY_TITLE, title)
                putString(MediaMetadata.KEY_ARTIST, artist)
                if (album.isNotBlank()) putString(MediaMetadata.KEY_ALBUM_TITLE, album)
                artworkUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let {
                    addImage(WebImage(Uri.parse(it)))
                }
            }
            val info = MediaInfo.Builder(url)
                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType(contentType.takeUnless { it.contains('*') } ?: "audio/mpeg")
                .setMetadata(meta)
                .setCustomData(JSONObject().put("lokal", 1).put("trackId", trackId))
                .build()
            val req = MediaLoadRequestData.Builder()
                .setMediaInfo(info)
                .setAutoplay(autoplay)
                .setCurrentTime(positionMs.coerceAtLeast(0L))
                .build()
            try { client.load(req) } catch (_: Throwable) {}
        }
    }

    fun play() { handler.post { try { connectedSession?.remoteMediaClient?.play() } catch (_: Throwable) {} } }
    fun pause() { handler.post { try { connectedSession?.remoteMediaClient?.pause() } catch (_: Throwable) {} } }
    fun stop() { handler.post { try { connectedSession?.remoteMediaClient?.stop() } catch (_: Throwable) {} } }
    fun seek(positionMs: Long) {
        handler.post {
            try {
                connectedSession?.remoteMediaClient?.seek(
                    MediaSeekOptions.Builder().setPosition(positionMs.coerceAtLeast(0L)).build()
                )
            } catch (_: Throwable) {}
        }
    }

    fun setVolume(volume: Double) {
        handler.post {
            try {
                (connectedSession ?: castContext?.sessionManager?.currentCastSession)?.setVolume(volume.coerceIn(0.0, 1.0))
                emitVolumeIfChanged()
            } catch (_: Throwable) {}
        }
    }

    fun getVolume(): Double? = try {
        (connectedSession ?: castContext?.sessionManager?.currentCastSession)?.volume
    } catch (_: Throwable) { null }

    fun disconnect() {
        handler.post {
            try { connectedSession?.remoteMediaClient?.stop() } catch (_: Throwable) {}
            detachClient()
            connectedSession = null
            activeRouteId = null
            try { castContext?.sessionManager?.endCurrentSession(true) } catch (_: Throwable) {}
            try { mediaRouter.selectRoute(mediaRouter.defaultRoute) } catch (_: Throwable) {}
        }
    }

    fun dispatchVolumeKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val session = connectedSession ?: castContext?.sessionManager?.currentCastSession
        if (session?.isConnected != true) return false
        val route = mediaRouter.selectedRoute
        if (route.id != activeRouteId || route.volumeHandling != MediaRouter.RouteInfo.PLAYBACK_VOLUME_VARIABLE) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            val delta = if (code == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1
            route.requestUpdateVolume(delta)
        }
        return true
    }

    fun release() {
        handler.post {
            detachClient()
            try { castContext?.sessionManager?.removeSessionManagerListener(sessionListener, CastSession::class.java) } catch (_: Throwable) {}
            try { mediaRouter.removeCallback(routerCallback) } catch (_: Throwable) {}
        }
    }
}
