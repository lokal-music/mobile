package com.lokal.music.nativeapp.core

import android.annotation.SuppressLint
import android.app.Activity
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Native port of Flutter's `SpotifyWebSession`:
 * Uses a short-lived hidden WebView attached behind the Activity's root view to load
 * `https://open.spotify.com/` with the listener's own `sp_dc` cookie, capturing the live
 * WebPlayer `accessToken`, `clientToken`, and Pathfinder GraphQL `queryHashes` required for
 * Spotify Discovery and Spotify Canvas.
 */
object SpotifyWebSession {
    data class MintedTokens(
        val accessToken: String,
        val clientToken: String?,
        val expiresAtMs: Long,
        val queryHashes: Map<String, String>
    ) {
        fun toJsonString(): String {
            val hashesObj = JSONObject()
            queryHashes.forEach { (k, v) -> hashesObj.put(k, v) }
            return JSONObject()
                .put("accessToken", accessToken)
                .put("clientToken", clientToken ?: "")
                .put("expiresAtMs", expiresAtMs)
                .put("queryHashes", hashesObj)
                .toString()
        }
    }

    private const val SPOTIFY_OPEN_URL = "https://open.spotify.com/"
    private const val BRIDGE_NAME = "KonnektedSpotifyTokenBridge"
    private const val HARVEST_TIMEOUT_MS = 24_000L
    private const val CANVAS_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

    private val SESSION_HOOK_JS = """
        (function () {
          if (window.__lokalSpotifySessionHook) return;
          window.__lokalSpotifySessionHook = true;
          const operations = new Set(['home', 'canvas', 'searchTracks', 'fetchPlaylist', 'fetchLibraryTracks', 'libraryV3', 'addToLibrary']);
          const report = value => { try { const bridge=window.KonnektedSpotifyTokenBridge;const data=JSON.stringify(value);if(bridge.postMessage)bridge.postMessage(data);else bridge.onSessionPayload(data); } catch (_) {} };
          const spotify = raw => { if(typeof raw!=='string')return false;try { const u = new URL(raw, location.href); return u.protocol === 'https:' && (u.hostname === 'spotify.com' || u.hostname.endsWith('.spotify.com')); } catch (_) { return false; } };
          function headers(raw, input, init) {
            if (!spotify(raw)) return;
            try {
              const h = new Headers(init && init.headers || input && input.headers || {});
              const auth = h.get('authorization'), client = h.get('client-token');
              if (auth || client) report({kind:'headers', authorization:auth, clientToken:client});
              let body = init && init.body;
              if (!body) { const u = new URL(raw, location.href); body = JSON.stringify({operationName:u.searchParams.get('operationName'),extensions:JSON.parse(u.searchParams.get('extensions') || '{}')}); }
              if (typeof body === 'string') {
                const q = JSON.parse(body), hash = q.extensions && q.extensions.persistedQuery && q.extensions.persistedQuery.sha256Hash;
                if (operations.has(q.operationName) && /^[a-f0-9]{64}$/.test(hash || '')) report({kind:'hash',operation:q.operationName,hash});
              }
            } catch (_) {}
          }
          function payload(raw, text) {
            if (!spotify(raw)) return;
            try {
              const u = new URL(raw, location.href), data = JSON.parse(text);
              if (/\/api\/token|\/get_access_token/.test(u.pathname)) report({kind:'access',data});
              else if (u.hostname === 'clienttoken.spotify.com' && u.pathname === '/v1/clienttoken') report({kind:'client',data});
            } catch (_) {}
          }
          const originalFetch = window.fetch;
          if (originalFetch) window.fetch = function(input, init) {
            const raw = input && input.url || input;
            headers(raw,input,init);
            const result = originalFetch.apply(this,arguments);
            if (spotify(raw)) result.then(res => {
              try { const u = new URL(raw,location.href); if (/\/api\/token|\/get_access_token|\/v1\/clienttoken/.test(u.pathname)) res.clone().text().then(text=>payload(raw,text)).catch(()=>{}); } catch (_) {}
            }).catch(()=>{});
            return result;
          };
          const open = XMLHttpRequest.prototype.open, send = XMLHttpRequest.prototype.send, set = XMLHttpRequest.prototype.setRequestHeader;
          XMLHttpRequest.prototype.open = function(method,url) { this.__lokalUrl=url;this.__lokalHeaders={};return open.apply(this,arguments); };
          XMLHttpRequest.prototype.setRequestHeader = function(key,value) { (this.__lokalHeaders || (this.__lokalHeaders={}))[key]=value;return set.apply(this,arguments); };
          XMLHttpRequest.prototype.send = function(body) {
            const xhr=this;headers(xhr.__lokalUrl,null,{headers:xhr.__lokalHeaders,body});
            xhr.addEventListener('load',()=>{try {payload(xhr.__lokalUrl,xhr.responseText);}catch(_){}});
            return send.apply(this,arguments);
          };
          const scripts = new Set();
          function scanScripts() {
            for (const entry of performance.getEntriesByType('resource')) {
              if (scripts.size >= 12 || scripts.has(entry.name)) continue;
              let u;try {u=new URL(entry.name);}catch(_){continue;}
              if (u.protocol!=='https:' || !(/^(open\.spotify\.com|[^/]+\.scdn\.co)$/.test(u.hostname)) || !u.pathname.endsWith('.js')) continue;
              scripts.add(entry.name);
              originalFetch(entry.name,{credentials:'omit'}).then(r=>r.text()).then(js=>{
                if(js.length>8000000)return;
                const pattern=/["'](canvas|searchTracks|libraryV3|fetchLibraryTracks|addToLibrary|home|fetchPlaylist)["']\s*,\s*["'](?:query|mutation)["']\s*,\s*["']([0-9a-f]{64})["']/g;
                let m;while((m=pattern.exec(js)))report({kind:'hash',operation:m[1],hash:m[2]});
              }).catch(()=>{});
            }
          }
          if (originalFetch) { scanScripts();const interval=setInterval(scanScripts,700);setTimeout(()=>clearInterval(interval),12000); }
        })();
    """.trimIndent()

    suspend fun mintTokens(activity: Activity, rawSpDc: String): MintedTokens? {
        val cookie = rawSpDc.trim().removePrefix("sp_dc=").substringBefore(";").trim()
        if (cookie.isEmpty() || activity.isFinishing || activity.isDestroyed) return null
        return withContext(Dispatchers.Main.immediate) {
            harvestSession(activity, cookie)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun harvestSession(activity: Activity, spDc: String): MintedTokens? {
        val cookies = CookieManager.getInstance().apply { setAcceptCookie(true) }
        runCatching { WebStorage.getInstance().deleteOrigin("https://open.spotify.com") }
        val cookieReady = CompletableDeferred<Boolean>()
        cookies.setCookie(SPOTIFY_OPEN_URL, "sp_dc=; Max-Age=0; Path=/; Secure") {
            cookies.setCookie(SPOTIFY_OPEN_URL, "sp_dc=$spDc; Domain=.spotify.com; Path=/; Secure; HttpOnly") { accepted ->
                cookies.flush()
                cookieReady.complete(accepted)
            }
        }
        if (withTimeoutOrNull(3000L) { cookieReady.await() } != true) return null

        val bridge = TokenBridge()
        val webView = WebView(activity)
        val host = activity.window?.decorView as? ViewGroup ?: return null
        val useMessageBridge = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        try {
            webView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            webView.isFocusable = false
            webView.isClickable = false
            host.addView(
                webView,
                0,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            webView.onResume()
            webView.settings.javaScriptEnabled = true
            webView.settings.domStorageEnabled = true
            webView.settings.userAgentString = CANVAS_USER_AGENT
            webView.settings.mediaPlaybackRequiresUserGesture = true
            cookies.setAcceptThirdPartyCookies(webView, true)

            if (useMessageBridge) {
                WebViewCompat.addWebMessageListener(
                    webView,
                    BRIDGE_NAME,
                    setOf("https://open.spotify.com")
                ) { _, message, _, isMainFrame, _ ->
                    if (isMainFrame) bridge.onSessionPayload(message.data)
                }
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    SESSION_HOOK_JS,
                    setOf("https://open.spotify.com")
                )
            }

            webView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !isSpotifyOpenUrl(request.url.toString())

                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    if (isSpotifyOpenUrl(url)) view.evaluateJavascript(SESSION_HOOK_JS, null)
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (isSpotifyOpenUrl(url)) view.evaluateJavascript(SESSION_HOOK_JS, null)
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {}
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {}

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val hostName = request.url.host.orEmpty()
                    if (request.url.scheme == "https" && (hostName == "spotify.com" || hostName.endsWith(".spotify.com"))) {
                        bridge.captureHeaders(request.requestHeaders)
                    }
                    return null
                }
            }

            webView.loadUrl(SPOTIFY_OPEN_URL)
            withTimeoutOrNull(HARVEST_TIMEOUT_MS) { bridge.ready.await() }
            for (attempt in 0 until 8) {
                if (bridge.hashes.containsKey("home") && bridge.hashes.containsKey("canvas")) break
                delay(450L)
            }
            if (bridge.anonymous || bridge.accessToken == null) return null
            return MintedTokens(
                accessToken = bridge.accessToken!!,
                clientToken = bridge.clientToken,
                expiresAtMs = minOf(bridge.expiresAtMs, bridge.clientExpiresAtMs),
                queryHashes = bridge.hashes.toMap()
            )
        } catch (t: Throwable) {
            LokalDiagnostics.warn("SpotifyWebSession", "Token harvest error: ${t.message}")
            return null
        } finally {
            runCatching {
                if (useMessageBridge) WebViewCompat.removeWebMessageListener(webView, BRIDGE_NAME)
            }
            runCatching { webView.stopLoading() }
            runCatching { host.removeView(webView) }
            runCatching { webView.destroy() }
        }
    }

    private fun isSpotifyOpenUrl(rawUrl: String?): Boolean {
        val uri = rawUrl?.let(Uri::parse) ?: return false
        return uri.scheme == "https" && uri.host?.lowercase() == "open.spotify.com"
    }

    private class TokenBridge {
        val ready = CompletableDeferred<Unit>()
        @Volatile var accessToken: String? = null
        @Volatile var clientToken: String? = null
        @Volatile var anonymous = false
        @Volatile var verifiedAccess = false
        @Volatile var expiresAtMs = System.currentTimeMillis() + 45 * 60 * 1000L
        @Volatile var clientExpiresAtMs = System.currentTimeMillis() + 45 * 60 * 1000L
        val hashes = ConcurrentHashMap<String, String>()

        private fun signal() {
            if (!anonymous && accessToken != null && clientToken != null && !ready.isCompleted) {
                ready.complete(Unit)
            }
        }

        @Synchronized
        fun captureHeaders(headers: Map<String, String>) {
            headers.entries.firstOrNull { it.key.equals("Authorization", true) }?.value
                ?.takeIf { it.startsWith("Bearer ") }
                ?.removePrefix("Bearer ")
                ?.takeIf { it.isNotBlank() }
                ?.let { if (!verifiedAccess) accessToken = it }
            headers.entries.firstOrNull { it.key.equals("client-token", true) }?.value
                ?.takeIf { it.isNotBlank() && it != "null" }
                ?.let { clientToken = it }
            signal()
        }

        @Synchronized
        fun onSessionPayload(payload: String?) {
            if (payload == null || payload.length > 65536) return
            runCatching {
                val root = JSONObject(payload)
                when (root.optString("kind")) {
                    "headers" -> captureHeaders(
                        mapOf(
                            "Authorization" to root.optString("authorization"),
                            "client-token" to root.optString("clientToken")
                        )
                    )
                    "access" -> root.getJSONObject("data").let { data ->
                        anonymous = data.optBoolean("isAnonymous", false)
                        verifiedAccess = data.has("accessToken") && !anonymous
                        data.optString("accessToken").takeIf { it.isNotBlank() }?.let { accessToken = it }
                        expiresAtMs = data.optLong("accessTokenExpirationTimestampMs", expiresAtMs)
                    }
                    "client" -> root.getJSONObject("data").optJSONObject("granted_token")?.let { data ->
                        clientExpiresAtMs = System.currentTimeMillis() + data.optLong("expires_after_seconds", 3600L) * 1000L
                        data.optString("token").takeIf { it.isNotBlank() && it != "null" }?.let { clientToken = it }
                    }
                    "hash" -> {
                        val op = root.optString("operation")
                        val hash = root.optString("hash")
                        if (op in setOf("home", "canvas", "searchTracks", "fetchPlaylist", "fetchLibraryTracks", "libraryV3", "addToLibrary") &&
                            hash.matches(Regex("[a-f0-9]{64}"))
                        ) {
                            hashes[op] = hash
                        }
                    }
                }
                signal()
            }
        }
    }
}
