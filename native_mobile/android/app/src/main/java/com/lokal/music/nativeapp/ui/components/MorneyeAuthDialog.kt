package com.lokal.music.nativeapp.ui.components

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lokal.music.nativeapp.morneye.MorneyeAddon
import com.lokal.music.nativeapp.morneye.MorneyePackages
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import com.lokal.music.nativeapp.ui.theme.LokalType
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * In-app WebView dialog for Morneye add-on verification / OAuth login (1:1 `morneye_auth_sheet.dart`).
 * Automatically intercepts the add-on's callback URL and closes once accepted.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MorneyeAuthDialog(
    packages: MorneyePackages,
    addon: MorneyeAddon,
    url: String,
    onDismiss: (Boolean) -> Unit
) {
    val palette = LocalLokalPalette.current
    val scope = rememberCoroutineScope()
    var finishing by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = { onDismiss(false) },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 24.dp)
                .clip(RoundedCornerShape(topStart = LokalRadius.Xl, topEnd = LokalRadius.Xl))
                .background(palette.obsidianBg)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        addon.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "Finish on the page. This closes automatically once verified.",
                        fontSize = LokalType.Caption,
                        color = palette.textSecondary
                    )
                }
                IconButton(onClick = { onDismiss(false) }) {
                    Icon(Icons.Default.Close, "Close", tint = palette.textSecondary)
                }
            }
            if (finishing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = palette.accent)
            errorText?.let {
                Text(
                    it,
                    color = palette.danger,
                    fontSize = LokalType.Small,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                )
            }
            AndroidView(
                modifier = Modifier.fillMaxSize().weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val target = request?.url?.toString() ?: return false
                                val isCb = try { packages.isAuthCallback(addon.key, target) } catch (_: Throwable) { false }
                                if (isCb) {
                                    if (!finishing) {
                                        finishing = true
                                        errorText = null
                                        scope.launch {
                                            try {
                                                val res = packages.handleAuthCallback(addon.key, target)
                                                if (res.optBoolean("success", true)) {
                                                    onDismiss(true)
                                                } else {
                                                    finishing = false
                                                    errorText = res.optString("error").ifBlank { "The add-on didn't accept this login." }
                                                }
                                            } catch (e: Throwable) {
                                                finishing = false
                                                errorText = e.message ?: "Verification failed"
                                            }
                                        }
                                    }
                                    return true
                                }
                                val scheme = request.url.scheme?.lowercase() ?: ""
                                return scheme != "https" && scheme != "about" && scheme != "data"
                            }
                        }
                        loadUrl(url)
                    }
                }
            )
        }
    }
}

data class CapturedYtmSession(
    val cookiesJson: String,
    val visitorData: String,
    val clientVersion: String,
    val username: String
)

/**
 * First-party YouTube Music in-app WebView sign-in dialog (1:1 `youtube_music_sign_in.dart`).
 * Uses the platform WebView's real user-agent and captures session only when `ytcfg.LOGGED_IN` is true.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeMusicSignInDialog(
    onCaptured: (CapturedYtmSession) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalLokalPalette.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var onMusicPage by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf(false) }

    val loginUrl = "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true&continue=https%3A%2F%2Fmusic.youtube.com%2F"
    val probeJs = """
        (function() {
          try {
            if (!window.ytcfg || typeof window.ytcfg.get !== 'function') return null;
            return JSON.stringify({
              loggedIn: !!window.ytcfg.get('LOGGED_IN'),
              visitorData: String(window.ytcfg.get('VISITOR_DATA') || ''),
              clientVersion: String(window.ytcfg.get('INNERTUBE_CLIENT_VERSION') || ''),
              sessionIndex: String(window.ytcfg.get('SESSION_INDEX') || '')
            });
          } catch (e) { return null; }
        })()
    """.trimIndent()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 24.dp)
                .imePadding()
                .clip(RoundedCornerShape(topStart = LokalRadius.Xl, topEnd = LokalRadius.Xl))
                .background(palette.obsidianBg)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Sign in to YouTube Music", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text("Your session is stored securely on this device.", fontSize = LokalType.Caption, color = palette.textSecondary)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, "Close", tint = palette.textSecondary)
                }
            }
            errorText?.let {
                Text(it, color = palette.danger, fontSize = LokalType.Small, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
            }
            AndroidView(
                modifier = Modifier.fillMaxSize().weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                onMusicPage = false
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                onMusicPage = url?.startsWith("https://music.youtube.com") == true
                                if (onMusicPage) errorText = null
                            }
                        }
                        webViewRef = this
                        loadUrl(loginUrl)
                    }
                }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceCard)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    if (onMusicPage) "Choose your profile, then confirm." else "Sign in with Google to continue.",
                    fontSize = LokalType.Small,
                    color = palette.textSecondary,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = onMusicPage && !capturing,
                    onClick = {
                        val wv = webViewRef ?: return@Button
                        capturing = true
                        errorText = null
                        wv.evaluateJavascript(probeJs) { raw ->
                            try {
                                val unquoted = raw?.trim()?.removeSurrounding("\"")?.replace("\\\"", "\"")?.replace("\\\\", "\\").orEmpty()
                                val obj = JSONObject(unquoted)
                                if (!obj.optBoolean("loggedIn")) {
                                    capturing = false
                                    errorText = "YouTube Music has not confirmed a signed-in profile yet. Finish choosing your account, then retry."
                                    return@evaluateJavascript
                                }
                                CookieManager.getInstance().flush()
                                val cookieStr = CookieManager.getInstance().getCookie("https://music.youtube.com").orEmpty()
                                if (cookieStr.isBlank()) {
                                    capturing = false
                                    errorText = "No YouTube Music session cookies found yet."
                                    return@evaluateJavascript
                                }
                                val cookiesJson = JSONObject()
                                cookieStr.split(";").forEach { part ->
                                    val kv = part.trim().split("=", limit = 2)
                                    if (kv.size == 2 && kv[0].isNotBlank()) cookiesJson.put(kv[0].trim(), kv[1].trim())
                                }
                                val hasSigning = cookiesJson.optString("SAPISID").isNotBlank() ||
                                    cookiesJson.optString("__Secure-3PAPISID").isNotBlank() ||
                                    cookiesJson.optString("__Secure-1PAPISID").isNotBlank()
                                if (!hasSigning) {
                                    capturing = false
                                    errorText = "Session is still missing Google signing cookies. Wait a second and tap again."
                                    return@evaluateJavascript
                                }
                                onCaptured(
                                    CapturedYtmSession(
                                        cookiesJson = cookiesJson.toString(),
                                        visitorData = obj.optString("visitorData"),
                                        clientVersion = obj.optString("clientVersion"),
                                        username = "YouTube Music Account"
                                    )
                                )
                            } catch (_: Throwable) {
                                capturing = false
                                errorText = "Could not read YouTube Music session state. Finish loading the page and retry."
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(if (capturing) "Saving…" else "Use this account", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
