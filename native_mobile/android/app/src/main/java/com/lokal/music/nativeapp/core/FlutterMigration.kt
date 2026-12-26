package com.lokal.music.nativeapp.core

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import com.lokal.music.nativeapp.morneye.MorneyeStorage
import com.lokal.music.nativeapp.model.RadioStation
import com.lokal.music.nativeapp.model.Track
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.ObjectInputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.MGF1ParameterSpec
import java.util.UUID
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * Idempotent first-run migrator from Flutter Lokal Mobile (Android) to Lokal Native 1.0.0.
 * Directly reads:
 * 1. `FlutterSharedPreferences` (`flutter.*` keys, including encoded doubles and JSON/Java string lists)
 * 2. `FlutterSecureStorage` via AndroidKeyStore (supports BOTH v10 RSA-OAEP+AES-GCM and legacy v9 RSA-PKCS1+AES-CBC)
 * 3. `app_flutter/Lokal Backups/lokal-auto-backup-*.json.gz` (play history & songs)
 * 4. `filesDir/morneye/` (decrypts Flutter `.enc` files using `lokal.morneye.master.v1` into Native `MorneyeStorage`)
 */
object FlutterMigration {
    private const val DONE_KEY = "flutter_migration_v1_done"
    private const val HISTORY_V2_KEY = "flutter_history_migration_v2_done"
    private const val MOTION_CACHE_V3_KEY = "flutter_motion_cache_v3_done"
    private const val FLUTTER_DOUBLE_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu"
    private const val FLUTTER_LIST_JSON_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIGxpc3Qu!"
    private const val FLUTTER_LIST_LEGACY_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIGxpc3Qu"
    private const val SECURE_KEY_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIHNlY3VyZSBzdG9yYWdlCg_"
    private const val AES_KEY_PREF_V10 = "AESVGhpcyBpcyB0aGUga2V5IGZvciBhIHNlY3VyZSBzdG9yYWdlIEFFUyBLZXkK"
    private const val AES_KEY_PREF_V9_TYPO = "VGhpcyBpcyB0aGUga2V5IGZvcihBIHNlY3XyZZBzdG9yYWdlIEFFUyBLZXkK"
    private const val AES_KEY_PREF_V9 = "VGhpcyBpcyB0aGUga2V5IGZvciBhIHNlY3VyZSBzdG9yYWdlIEFFUyBLZXkK"

    fun runIfNeeded(context: Context, core: LokalCoreClient) {
        val prefs = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        if (core.getSetting(DONE_KEY) != "true") {
            try {
                val allPrefs = prefs.all
                val secure = readAllFlutterSecureStorage(context)

                val hasFlutterPrefs = allPrefs.keys.any { it.startsWith("flutter.") }
                val hasFlutterSecrets = secure.isNotEmpty()
                val hasFlutterMorneye = File(context.filesDir, "morneye/index.json").exists() ||
                    File(context.filesDir, "spotiflac/index.json").exists()
                val backupFile = findLatestAutoBackup(context)

                if (hasFlutterPrefs || hasFlutterSecrets || hasFlutterMorneye || backupFile != null) {
                    LokalDiagnostics.info("Migration", "Starting seamless Flutter -> Native migration (prefs=${allPrefs.size}, secrets=${secure.size})")
                    migrateAccountsAndSources(core, prefs, secure)
                    migratePreferences(core, prefs)
                    migrateCollectionsAndRadio(core, prefs)
                    migratePlaylistsAndLikes(core, prefs)
                    migrateMorneyeAddons(context, secure["lokal.morneye.master.v1"])
                    LokalDiagnostics.info("Migration", "Completed core Flutter -> Native v1 migration")
                }
                core.setSetting(DONE_KEY, "true")
            } catch (t: Throwable) {
                LokalDiagnostics.error("Migration", "Flutter v1 migration encountered a recoverable error", t)
                runCatching { core.setSetting(DONE_KEY, "true") }
            }
        }

        // Incremental v2 pass: recover FULL pre-migration play history directly from flick_player.isar
        // + uncapped Lokal Backups (with original timestamps!) and migrate greeting + motion cover prefs.
        if (core.getSetting(HISTORY_V2_KEY) != "true") {
            try {
                migrateV2PrefsAndHistory(context, core, prefs)
                core.setSetting(HISTORY_V2_KEY, "true")
            } catch (t: Throwable) {
                LokalDiagnostics.error("Migration", "Flutter history v2 migration error", t)
                runCatching { core.setSetting(HISTORY_V2_KEY, "true") }
            }
        }

        // Incremental v3 pass: import saved Flutter Canvas / Moving Cover offline cache & per-song disabled list.
        if (core.getSetting(MOTION_CACHE_V3_KEY) != "true") {
            try {
                migrateV3MotionCache(context, core, prefs)
                core.setSetting(MOTION_CACHE_V3_KEY, "true")
            } catch (t: Throwable) {
                LokalDiagnostics.error("Migration", "Flutter motion cache v3 migration error", t)
                runCatching { core.setSetting(MOTION_CACHE_V3_KEY, "true") }
            }
        }
    }

    /**
     * Reconciles Flutter playlists (whose `songIds` are local Isar IDs or file paths without `songSnapshots`)
     * against the real MediaStore tracks in SQLite. Safe to call after library scans and on startup;
     * populates already-created empty playlists in-place by name with zero duplicates.
     */
    fun reconcileFlutterPlaylists(context: Context, core: LokalCoreClient): Int {
        val prefs = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        val rawPlaylists = prefString(prefs, "playlists")
            ?: extractBackupField(context, "playlists")
            ?: return 0
        if (rawPlaylists.isBlank() || rawPlaylists == "[]") return 0

        val appFlutter = context.getDir("flutter", Context.MODE_PRIVATE)
        val isarPath = listOf(
            File(appFlutter, "flick_player.isar"),
            File(context.filesDir, "flick_player.isar"),
            File(appFlutter, "flick_player.pre-storage-migration.isar")
        ).firstOrNull { it.isFile }?.absolutePath

        val backupSongsJson = extractBackupField(context, "songs")
        val linked = runCatching {
            core.importFlutterPlaylists(rawPlaylists, isarPath, backupSongsJson)
        }.getOrDefault(0)
        if (linked > 0) {
            core.setSetting("flutter_playlists_v4_hydrated", "true")
            LokalDiagnostics.info("Migration", "Reconciled Flutter playlists: linked $linked real library tracks")
        }
        return linked
    }

    private fun extractBackupField(context: Context, key: String): String? {
        val backup = findLatestAutoBackup(context) ?: return null
        return runCatching {
            val raw = GZIPInputStream(backup.inputStream()).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(raw)
            if (key == "playlists") {
                root.optJSONObject("preferences")?.optString("playlists")?.takeIf { it.isNotBlank() }
                    ?: root.optJSONArray("playlists")?.toString()
            } else {
                root.optJSONArray(key)?.toString()
            }
        }.getOrNull()
    }

    private fun migrateV3MotionCache(context: Context, core: LokalCoreClient, prefs: SharedPreferences) {
        val disabled = prefStringList(prefs, "lokal.motion.disabled_songs")
        if (disabled.isNotEmpty()) {
            val existing = core.getSetting("motion_disabled_songs")
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
                .toMutableSet()
            existing.addAll(disabled.map { it.trim() }.filter { it.isNotEmpty() })
            core.setSetting("motion_disabled_songs", existing.joinToString("\n"))
        }

        val appFlutter = context.getDir("flutter", Context.MODE_PRIVATE)
        val candidates = listOf(
            File(context.filesDir, "motion_art_offline"),
            File(appFlutter, "motion_art_offline")
        )
        var total = 0
        for (dir in candidates) {
            if (dir.isDirectory) {
                total += runCatching { core.importFlutterMotionCache(dir.absolutePath) }.getOrDefault(0)
            }
        }
        LokalDiagnostics.info("Migration", "Imported $total saved Flutter Canvas/motion cover entries into persistent cache")
    }

    private fun migrateV2PrefsAndHistory(context: Context, core: LokalCoreClient, prefs: SharedPreferences) {
        // Migrate showHomeGreeting & motion cover preferences if not yet explicitly set in Native
        prefString(prefs, "lokal.appearance.v1")?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let { a ->
                if (a.has("showHomeGreeting") && core.getSetting("show_home_greeting") == null) {
                    core.setSetting("show_home_greeting", a.optBoolean("showHomeGreeting", true).toString())
                }
            }
        }
        prefBool(prefs, "animated_album_art")?.let { enabled ->
            if (core.getSetting("motion_covers_enabled") == null) {
                core.setSetting("motion_covers_enabled", enabled.toString())
            }
        }
        val motionSources = prefStringList(prefs, "lokal.motion.sources")
        if (motionSources.isNotEmpty() && core.getSetting("motion_cover_sources") == null) {
            core.setSetting("motion_cover_sources", motionSources.joinToString(","))
        }
        prefBool(prefs, "lokal.motion.spotify_first")?.let { spFirst ->
            if (core.getSetting("motion_spotify_first") == null) {
                core.setSetting("motion_spotify_first", spFirst.toString())
            }
        }

        // 1. Directly read Flutter's live Isar database (app_flutter/flick_player.isar)
        val appFlutter = context.getDir("flutter", Context.MODE_PRIVATE)
        val isarCandidates = listOf(
            File(appFlutter, "flick_player.isar"),
            File(context.filesDir, "flick_player.isar")
        )
        var totalImported = 0
        for (isarFile in isarCandidates) {
            if (isarFile.isFile && isarFile.length() > 512L) {
                val n = runCatching { core.importFlutterIsar(isarFile.absolutePath) }.getOrDefault(0)
                totalImported += n
                LokalDiagnostics.info("Migration", "Imported $n full history plays directly from ${isarFile.name}")
            }
        }

        // 2. Also import from latest auto-backup (uncapped, preserving exact playedAt timestamps)
        findLatestAutoBackup(context)?.let { backup ->
            val n = migrateAutoBackup(core, backup)
            totalImported += n
            LokalDiagnostics.info("Migration", "Imported $n plays from auto-backup ${backup.name}")
        }
        LokalDiagnostics.info("Migration", "Completed v2 full history recovery: $totalImported plays imported")
    }

    // --- FlutterSharedPreferences typed decoders ---

    private fun prefString(prefs: SharedPreferences, key: String): String? {
        val raw = prefs.all["flutter.$key"] ?: return null
        return raw as? String
    }

    private fun prefBool(prefs: SharedPreferences, key: String): Boolean? {
        return when (val raw = prefs.all["flutter.$key"]) {
            is Boolean -> raw
            is String -> raw.equals("true", ignoreCase = true)
            else -> null
        }
    }

    private fun prefDouble(prefs: SharedPreferences, key: String): Double? {
        return when (val raw = prefs.all["flutter.$key"]) {
            is Number -> raw.toDouble()
            is String -> if (raw.startsWith(FLUTTER_DOUBLE_PREFIX)) {
                raw.removePrefix(FLUTTER_DOUBLE_PREFIX).toDoubleOrNull()
            } else raw.toDoubleOrNull()
            else -> null
        }
    }

    private fun prefStringList(prefs: SharedPreferences, key: String): List<String> {
        val raw = prefs.all["flutter.$key"] ?: return emptyList()
        if (raw is Set<*>) return raw.mapNotNull { it as? String }
        val s = raw as? String ?: return emptyList()
        if (s.startsWith(FLUTTER_LIST_JSON_PREFIX)) {
            return runCatching {
                val arr = JSONArray(s.removePrefix(FLUTTER_LIST_JSON_PREFIX))
                List(arr.length()) { arr.optString(it) }.filter { it.isNotEmpty() }
            }.getOrDefault(emptyList())
        }
        if (s.startsWith(FLUTTER_LIST_LEGACY_PREFIX)) {
            return runCatching {
                val bytes = Base64.decode(s.removePrefix(FLUTTER_LIST_LEGACY_PREFIX), Base64.DEFAULT)
                ObjectInputStream(ByteArrayInputStream(bytes)).use { ois ->
                    @Suppress("UNCHECKED_CAST")
                    (ois.readObject() as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                }
            }.getOrDefault(emptyList())
        }
        return emptyList()
    }

    // --- Direct AndroidKeyStore reader for FlutterSecureStorage (v10 OAEP+GCM & v9 PKCS1+CBC) ---

    private fun readAllFlutterSecureStorage(context: Context): Map<String, String> {
        val dataPrefs = context.getSharedPreferences("FlutterSecureStorage", Context.MODE_PRIVATE)
        val entries = dataPrefs.all.filterKeys { it.startsWith(SECURE_KEY_PREFIX) }
        if (entries.isEmpty()) return emptyMap()

        val keyPrefs = context.getSharedPreferences("FlutterSecureKeyStorage", Context.MODE_PRIVATE)
        val cfgPrefs = context.getSharedPreferences("FlutterSecureStorageConfiguration:FlutterSecureStorage", Context.MODE_PRIVATE)
            .takeIf { it.all.isNotEmpty() }
            ?: context.getSharedPreferences("FlutterSecureStorageConfiguration", Context.MODE_PRIVATE)
                .takeIf { it.all.isNotEmpty() }
            ?: dataPrefs

        val keyAlg = cfgPrefs.getString("FlutterSecureSAlgorithmKey", null).orEmpty()
        val storageAlg = cfgPrefs.getString("FlutterSecureSAlgorithmStorage", null).orEmpty()
        val preferV10 = keyAlg.contains("OAEP", ignoreCase = true) ||
            storageAlg.contains("GCM", ignoreCase = true) ||
            keyPrefs.contains(AES_KEY_PREF_V10)

        val secretKeyAndMode = if (preferV10) {
            unwrapAesKey(context, keyPrefs, oaep = true)?.let { it to true }
                ?: unwrapAesKey(context, keyPrefs, oaep = false)?.let { it to false }
        } else {
            unwrapAesKey(context, keyPrefs, oaep = false)?.let { it to false }
                ?: unwrapAesKey(context, keyPrefs, oaep = true)?.let { it to true }
        } ?: return emptyMap()

        val (aesKey, isGcm) = secretKeyAndMode
        val out = LinkedHashMap<String, String>()
        for ((prefKey, valueObj) in entries) {
            val encoded = valueObj as? String ?: continue
            val logicalKey = prefKey.removePrefix(SECURE_KEY_PREFIX)
            val plain = decryptSecureValue(encoded, aesKey, isGcm)
                ?: decryptSecureValue(encoded, aesKey, !isGcm)
            if (plain != null) {
                out[logicalKey] = plain
            }
        }
        return out
    }

    private fun unwrapAesKey(context: Context, keyPrefs: SharedPreferences, oaep: Boolean): SecretKey? {
        return runCatching {
            val wrappedB64 = if (oaep) {
                keyPrefs.getString(AES_KEY_PREF_V10, null)
                    ?: keyPrefs.getString(AES_KEY_PREF_V9_TYPO, null)
                    ?: keyPrefs.getString(AES_KEY_PREF_V9, null)
            } else {
                keyPrefs.getString(AES_KEY_PREF_V9, null)
                    ?: keyPrefs.getString(AES_KEY_PREF_V9_TYPO, null)
                    ?: keyPrefs.getString(AES_KEY_PREF_V10, null)
            } ?: return null

            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val alias = if (oaep) {
                "${context.packageName}.FlutterSecureStoragePluginKeyOAEP"
            } else {
                "${context.packageName}.FlutterSecureStoragePluginKey"
            }
            val privateKey = (ks.getKey(alias, null) as? PrivateKey) ?: return null
            val wrappedBytes = Base64.decode(wrappedB64, Base64.DEFAULT)

            val cipher = if (oaep) {
                val c = runCatching { Cipher.getInstance("RSA/ECB/OAEPPadding", "AndroidKeyStoreBCWorkaround") }
                    .getOrElse { Cipher.getInstance("RSA/ECB/OAEPPadding") }
                val spec = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
                c.init(Cipher.UNWRAP_MODE, privateKey, spec)
                c
            } else {
                val c = runCatching { Cipher.getInstance("RSA/ECB/PKCS1Padding", "AndroidKeyStoreBCWorkaround") }
                    .getOrElse { Cipher.getInstance("RSA/ECB/PKCS1Padding") }
                c.init(Cipher.UNWRAP_MODE, privateKey)
                c
            }
            cipher.unwrap(wrappedBytes, "AES", Cipher.SECRET_KEY) as? SecretKey
        }.getOrNull()
    }

    private fun decryptSecureValue(b64: String, aesKey: SecretKey, gcm: Boolean): String? {
        return runCatching {
            val raw = Base64.decode(b64, Base64.DEFAULT)
            if (gcm) {
                if (raw.size <= 12) return null
                val iv = raw.copyOfRange(0, 12)
                val ct = raw.copyOfRange(12, raw.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
                String(cipher.doFinal(ct), Charsets.UTF_8)
            } else {
                if (raw.size <= 16) return null
                val iv = raw.copyOfRange(0, 16)
                val ct = raw.copyOfRange(16, raw.size)
                val cipher = Cipher.getInstance("AES/CBC/PKCS7Padding")
                cipher.init(Cipher.DECRYPT_MODE, aesKey, IvParameterSpec(iv))
                String(cipher.doFinal(ct), Charsets.UTF_8)
            }
        }.getOrNull()
    }

    // --- Domain migrators ---

    private fun migrateAccountsAndSources(
        core: LokalCoreClient,
        prefs: SharedPreferences,
        secure: Map<String, String>
    ) {
        val accounts = JSONObject()
        val sources = JSONObject()
        val httpAddons = JSONArray()

        secure["listenbrainz_user_token"]?.takeIf { it.isNotBlank() }?.let { tok ->
            accounts.put(
                "listenbrainz",
                JSONObject()
                    .put("token", tok)
                    .put("username", secure["listenbrainz_username"].orEmpty())
            )
        }
        secure["lastfm_api_key"]?.takeIf { it.isNotBlank() }?.let { apiKey ->
            accounts.put(
                "lastfm",
                JSONObject()
                    .put("api_key", apiKey)
                    .put("shared_secret", secure["lastfm_shared_secret"].orEmpty())
                    .put("session_key", secure["lastfm_session_key"].orEmpty())
                    .put("username", secure["lastfm_username"].orEmpty())
            )
        }
        secure["konnekted.spotify.tokens.v1"]?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let { sp ->
                val cookie = sp.optString("sessionCookie")
                if (cookie.isNotBlank()) {
                    val meta = prefString(prefs, "konnekted.spotify.metadata.v1")?.let {
                        runCatching { JSONObject(it) }.getOrNull()
                    }
                    val username = meta?.optString("displayName").orEmpty()
                        .ifBlank { meta?.optString("username").orEmpty() }
                    accounts.put(
                        "spotify",
                        JSONObject().put("cookie", cookie).put("username", username)
                    )
                }
            }
        }
        secure["lokal.ytmusic.session.v1"]?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let { ytm ->
                val cookies = ytm.optJSONObject("cookies")
                if (cookies != null && cookies.length() > 0) {
                    accounts.put(
                        "ytm",
                        JSONObject()
                            .put("cookies", cookies)
                            .put("visitorData", ytm.optString("visitorData"))
                            .put("clientVersion", ytm.optString("clientVersion"))
                    )
                }
            }
        }

        secure["kouzu_api_key"]?.takeIf { it.isNotBlank() }?.let { k ->
            sources.put("kouzu_api_key", k)
            sources.put("kouzu_enabled", true)
        }
        prefBool(prefs, "lokal_monochrome_enabled")?.let { sources.put("monochrome_enabled", it) }
        prefBool(prefs, "lokal_soundcloud_enabled")?.let { sources.put("soundcloud_enabled", it) }
        prefBool(prefs, "lokal_kouzu_enabled")?.let { sources.put("kouzu_enabled", it) }

        secure["konnekted.discovery.sources.v1"]?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let { disc ->
                if (disc.has("youtubeEnabled")) {
                    core.setSetting("ytm_catalogue_enabled", disc.optBoolean("youtubeEnabled", true).toString())
                }
                val addons = disc.optJSONArray("addons")
                if (addons != null) {
                    for (i in 0 until addons.length()) {
                        val a = addons.optJSONObject(i) ?: continue
                        val ep = a.optString("endpoint")
                        if (ep.isBlank()) continue
                        httpAddons.put(
                            JSONObject()
                                .put("id", a.optString("id").ifBlank { UUID.randomUUID().toString() })
                                .put("label", a.optString("label").ifBlank { "Add-on" })
                                .put("endpoint", ep)
                                .put("manifest_url", a.optString("manifestUrl"))
                                .put("signing_key", a.optString("signingKey").ifBlank { a.optString("token") })
                                .put("enabled", a.optBoolean("enabled", true))
                        )
                    }
                }
            }
        }

        if (accounts.length() > 0 || sources.length() > 0 || httpAddons.length() > 0) {
            val bundle = JSONObject()
                .put("format", "lokal-accounts-bundle")
                .put("version", 1)
                .put("source", "flutter-android-migration")
                .put("accounts", accounts)
                .put("sources", sources)
                .put("http_addons", httpAddons)
            core.accountsImportBundle(bundle.toString())
        }

        prefString(prefs, "konnekted.lokal_remote.origin.v1")?.takeIf { it.isNotBlank() }?.let { origin ->
            core.setSetting("remote_last_origin", origin)
        }
    }

    private fun migratePreferences(core: LokalCoreClient, prefs: SharedPreferences) {
        prefString(prefs, "lokal.you.profile.v1")?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let { p ->
                p.optString("username").takeIf { it.isNotBlank() }?.let { core.setSetting("profile_name", it) }
                p.optString("avatarPath").takeIf { it.isNotBlank() && File(it).exists() }?.let {
                    core.setSetting("profile_avatar_path", it)
                }
            }
        }
        prefString(prefs, "lokal.appearance.v1")?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let { a ->
                if (a.has("fullscreenCover")) {
                    core.setSetting("fullscreen_cover_mode", a.optBoolean("fullscreenCover", false).toString())
                }
                if (a.has("showHomeGreeting")) {
                    core.setSetting("show_home_greeting", a.optBoolean("showHomeGreeting", true).toString())
                }
                if (a.optBoolean("ultraPerformanceMode", false)) {
                    core.setSetting("rendering_budget", "ultra")
                } else if (a.optBoolean("performanceMode", false)) {
                    core.setSetting("rendering_budget", "performance")
                }
                a.optString("theme").takeIf { it.isNotBlank() }?.let { core.setSetting("theme_id", it) }
                a.optString("accent").takeIf { it.isNotBlank() }?.let { core.setSetting("accent_theme", it) }
            }
        }
        prefBool(prefs, "lyrics_auto_fetch")?.let { core.setSetting("lyrics_auto_fetch", it.toString()) }
        prefBool(prefs, "swipe_queue_directions_reversed")?.let { core.setSetting("swipe_queue_directions_reversed", it.toString()) }
        prefDouble(prefs, "audio_crossfade_duration_secs")?.let { secs ->
            core.setSetting("crossfade_sec", secs.toInt().coerceIn(0, 12).toString())
        }
        prefBool(prefs, "audio_replaygain_mode")?.let { core.setSetting("replay_gain", it.toString()) }
    }

    private fun migrateCollectionsAndRadio(core: LokalCoreClient, prefs: SharedPreferences) {
        val followed = prefStringList(prefs, "lokal.artist.follow.names.v1")
        if (followed.isNotEmpty()) {
            core.setSetting("followed_artists", followed.joinToString("||"))
        }
        prefString(prefs, "lokal.library.saved_online_albums.v1")?.let { raw ->
            runCatching { JSONArray(raw) }.getOrNull()?.let { arr ->
                val normalized = JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title")
                    if (title.isBlank()) continue
                    normalized.put(
                        JSONObject()
                            .put("id", o.optString("id").ifBlank { UUID.randomUUID().toString() })
                            .put("title", title)
                            .put("artist", o.optString("artist"))
                            .put("artwork_url", o.optString("artwork").ifBlank { o.optString("artwork_url") })
                            .put("release_date", if (o.isNull("date")) JSONObject.NULL else o.optString("date"))
                            .put("year", JSONObject.NULL)
                            .put("track_count", if (o.isNull("trackCount")) JSONObject.NULL else o.optInt("trackCount"))
                            .put("kind", o.optString("kind", "album"))
                            .put("url", o.optString("url"))
                    )
                }
                if (normalized.length() > 0) {
                    core.setSetting("saved_online_albums_json", normalized.toString())
                }
            }
        }
        val radioRaw = prefString(prefs, "lokal_station_favorites_v1")
            ?: prefString(prefs, "lokal_radio_favorites")
        radioRaw?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let { map ->
                val keys = map.keys()
                while (keys.hasNext()) {
                    val st = map.optJSONObject(keys.next()) ?: continue
                    val url = st.optString("url")
                    if (url.isBlank()) continue
                    core.radioFavoriteToggle(
                        RadioStation(
                            id = st.optString("id").ifBlank { UUID.randomUUID().toString() },
                            name = st.optString("title").ifBlank { st.optString("name").ifBlank { "Radio" } },
                            url = url,
                            codec = st.optString("codec", "MP3"),
                            bitrateKbps = st.optInt("bitrate", 128),
                            country = st.optString("country"),
                            tags = st.optString("genre"),
                            favicon = st.optString("icon").takeIf { it.isNotBlank() },
                            countryCode = st.optString("countrycode"),
                            isLossless = st.optBoolean("lossless", false)
                        )
                    )
                }
            }
        }
    }

    private fun migratePlaylistsAndLikes(core: LokalCoreClient, prefs: SharedPreferences) {
        val tracksToUpsert = mutableListOf<Track>()
        val favIds = prefStringList(prefs, "favorite_song_ids").toSet()
        val likedTrackIds = HashSet<String>()

        prefString(prefs, "favorite_online_song_metadata_v1")?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let { metaMap ->
                val keys = metaMap.keys()
                while (keys.hasNext()) {
                    val sid = keys.next()
                    val m = metaMap.optJSONObject(sid) ?: continue
                    val fp = m.optString("filePath")
                    val tid = fp.ifBlank { "flutter_like:$sid" }
                    if (favIds.isEmpty() || sid in favIds) likedTrackIds.add(tid)
                    tracksToUpsert.add(jsonToTrack(tid, fp, m, liked = true))
                }
            }
        }

        val playlistsToCreate = mutableListOf<Pair<String, List<String>>>()
        prefString(prefs, "playlists")?.let { raw ->
            runCatching { JSONArray(raw) }.getOrNull()?.let { arr ->
                for (i in 0 until arr.length()) {
                    val pl = arr.optJSONObject(i) ?: continue
                    val name = pl.optString("name").trim()
                    if (name.isEmpty()) continue
                    val songIds = pl.optJSONArray("songIds") ?: JSONArray()
                    val snapshots = pl.optJSONObject("songSnapshots") ?: JSONObject()
                    val resolved = mutableListOf<String>()
                    for (j in 0 until songIds.length()) {
                        val sid = songIds.optString(j)
                        val snap = snapshots.optJSONObject(sid) ?: continue
                        val fp = snap.optString("filePath")
                        val tid = fp.ifBlank { "flutter_pl:$sid" }
                        tracksToUpsert.add(jsonToTrack(tid, fp, snap, liked = tid in likedTrackIds))
                        resolved.add(tid)
                    }
                    playlistsToCreate.add(name to resolved)
                }
            }
        }

        if (tracksToUpsert.isNotEmpty()) {
            core.upsertTracks(tracksToUpsert)
        }
        for ((name, ids) in playlistsToCreate) {
            val created = core.createPlaylist(name, "") ?: continue
            ids.forEach { tid -> core.addTrackToPlaylist(created.id, tid) }
        }
    }

    private fun findLatestAutoBackup(context: Context): File? {
        val appFlutter = context.getDir("flutter", Context.MODE_PRIVATE)
        val backupDir = File(appFlutter, "Lokal Backups")
        if (!backupDir.isDirectory) return null
        return backupDir.listFiles { f -> f.isFile && f.name.endsWith(".json.gz") }
            ?.maxByOrNull { it.name }
    }

    private fun migrateAutoBackup(core: LokalCoreClient, backupFile: File): Int {
        val raw = runCatching {
            GZIPInputStream(backupFile.inputStream()).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return 0
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return 0

        val songById = HashMap<String, JSONObject>()
        val tracks = mutableListOf<Track>()
        root.optJSONArray("songs")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val sid = s.opt("id")?.toString().orEmpty()
                if (sid.isNotEmpty()) songById[sid] = s
                val fp = s.optString("filePath")
                if (fp.isNotBlank()) {
                    tracks.add(jsonToTrack(fp, fp, s, liked = false))
                }
            }
        }
        if (tracks.isNotEmpty()) {
            core.upsertTracks(tracks)
        }

        val entries = JSONArray()
        root.optJSONArray("recentlyPlayed")?.let { recent ->
            for (i in 0 until recent.length()) {
                val entry = recent.optJSONObject(i) ?: continue
                val sid = entry.opt("songId")?.toString().orEmpty()
                val s = songById[sid] ?: continue
                val fp = s.optString("filePath")
                if (fp.isBlank()) continue
                val playedAt = parseFlutterTimestampMs(entry.opt("playedAt")) ?: continue
                val listened = entry.optLong("listenedMs", 180_000L).coerceAtLeast(30_000L)
                entries.put(
                    JSONObject()
                        .put("track_id", fp)
                        .put("title", s.optString("title").ifBlank { "Unknown Track" })
                        .put("artist", s.optString("artist").ifBlank { "Unknown Artist" })
                        .put("duration_played_ms", listened)
                        .put("played_at_ms", playedAt)
                )
            }
        }
        root.optJSONArray("playEvents")?.let { evs ->
            for (i in 0 until evs.length()) {
                val ev = evs.optJSONObject(i) ?: continue
                val playedAt = parseFlutterTimestampMs(ev.opt("playedAt")) ?: continue
                val msPlayed = ev.optLong("msPlayed", 30_000L).coerceAtLeast(1_000L)
                val tj = runCatching { JSONObject(ev.optString("trackJson")) }.getOrNull() ?: continue
                val title = tj.optString("title").trim()
                if (title.isEmpty()) continue
                val artist = tj.optString("artist").ifBlank { "Unknown Artist" }
                val tkey = ev.optString("trackKey").ifBlank { "$artist|$title" }
                entries.put(
                    JSONObject()
                        .put("track_id", "flutter_event:$tkey")
                        .put("title", title)
                        .put("artist", artist)
                        .put("duration_played_ms", msPlayed)
                        .put("played_at_ms", playedAt)
                )
            }
        }
        return core.importPlayHistory(entries)
    }

    private fun parseFlutterTimestampMs(raw: Any?): Long? {
        return when (raw) {
            is Number -> {
                val v = raw.toLong()
                when {
                    v <= 0L -> null
                    v > 100_000_000_000_000L -> v / 1000L // Isar microseconds -> ms
                    v < 10_000_000_000L -> v * 1000L // Unix seconds -> ms
                    else -> v
                }
            }
            is String -> raw.toLongOrNull()?.let { parseFlutterTimestampMs(it) }
                ?: runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrNull()
            else -> null
        }
    }

    private fun migrateMorneyeAddons(context: Context, masterKeyB64: String?) {
        val legacyRoot = File(context.filesDir, "spotiflac")
        val root = File(context.filesDir, "morneye")
        if (!root.exists() && legacyRoot.exists()) {
            legacyRoot.renameTo(root)
        }
        val indexFile = File(root, "index.json")
        if (!indexFile.exists()) return
        val obj = runCatching { JSONObject(indexFile.readText()) }.getOrNull() ?: return
        val pkgs = obj.optJSONArray("packages") ?: return // Already native format if no "packages" array

        val masterKey = masterKeyB64?.let { runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull() }
        val storage = MorneyeStorage(context)
        val enabled = JSONObject()
        val origins = JSONObject()

        for (i in 0 until pkgs.length()) {
            val pkg = pkgs.optJSONObject(i) ?: continue
            val oldKey = pkg.optString("key")
            val manifest = pkg.optJSONObject("manifest") ?: continue
            val name = manifest.optString("name")
            if (oldKey.isBlank() || name.isBlank()) continue

            enabled.put(name, pkg.optBoolean("enabled", true))
            val repoId = pkg.optString("repository_id")
            if (repoId.isNotBlank()) origins.put(name, repoId)

            val oldPkgDir = File(root, "packages/$oldKey")
            val newPkgDir = File(root, "packages/$name")
            if (oldPkgDir.isDirectory && !newPkgDir.exists()) {
                oldPkgDir.renameTo(newPkgDir)
            }

            val oldDataDir = File(root, "data/$oldKey")
            val plainStorage = File(oldDataDir, "storage.json")
            if (plainStorage.isFile) {
                runCatching { storage.write(name, "storage", JSONObject(plainStorage.readText())) }
            }
            if (masterKey != null && masterKey.size == 32) {
                for (purpose in listOf("settings", "auth", "credentials", "session")) {
                    val encFile = File(oldDataDir, "$purpose.enc")
                    if (!encFile.isFile) continue
                    val plain = decryptMorneyeEnc(encFile.readBytes(), masterKey, purpose, oldKey) ?: continue
                    runCatching { storage.write(name, purpose, JSONObject(plain)) }
                }
            }
        }

        obj.optJSONArray("repositories")?.let { repos ->
            File(root, "repos.json").writeText(repos.toString())
        }
        indexFile.writeText(
            JSONObject()
                .put("enabled", enabled)
                .put("repoOrigins", origins)
                .toString()
        )
    }

    private fun decryptMorneyeEnc(data: ByteArray, masterKey: ByteArray, purpose: String, namespaceKey: String): String? {
        if (data.size <= 28) return null
        return runCatching {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(masterKey, "HmacSHA256"))
            val derivedKey = mac.doFinal("Lokal Morneye storage v1\u0000$purpose\u0000$namespaceKey".toByteArray(Charsets.UTF_8))
            val nonce = data.copyOfRange(0, 12)
            val ctAndTag = data.copyOfRange(12, data.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(derivedKey, "AES"), GCMParameterSpec(128, nonce))
            String(cipher.doFinal(ctAndTag), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun jsonToTrack(id: String, uri: String, m: JSONObject, liked: Boolean): Track {
        val isRemote = uri.startsWith("http://") || uri.startsWith("https://") || uri.isBlank()
        return Track(
            id = id,
            title = m.optString("title").ifBlank { "Unknown Title" },
            artist = m.optString("artist").ifBlank { "Unknown Artist" },
            album = m.optString("album").ifBlank { "Unknown Album" },
            genre = m.optString("genre"),
            year = m.optInt("year", 0),
            durationMs = m.optLong("durationMs", 0L),
            uri = uri,
            artworkUri = m.optString("albumArt").takeIf { it.isNotBlank() },
            codec = m.optString("codec").ifBlank { m.optString("fileType").ifBlank { "audio" } },
            qualityTier = m.optString("resolution").ifBlank { "Local" },
            liked = liked,
            isRemoteStream = isRemote
        )
    }
}
