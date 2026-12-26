import Foundation
import Security
import CryptoKit
import zlib

/// Idempotent first-run migrator from Flutter Lokal Mobile (iOS) to Lokal Native 1.0.0.
/// Preserves accounts/tokens/cookies (Keychain), UserDefaults preferences, profile,
/// followed artists, saved online albums, playlists, liked songs, radio favorites,
/// automatic `.json.gz` backup history, and Morneye add-ons.
enum FlutterMigration {
    private static let doneKey = "flutter_migration_v1_done"
    private static let historyV2Key = "flutter_history_migration_v2_done"
    private static let motionCacheV3Key = "flutter_motion_cache_migration_v3_done"
    private static let secureService = "flutter_secure_storage_service"

    /// Ensures `lokal_native.db` lives in `Library/Application Support/` (never exposed in iOS Files app).
    static func resolveAndMigrateDatabasePath() -> String {
        let fm = FileManager.default
        let appSupport = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? fm.urls(for: .documentDirectory, in: .userDomainMask).first!
        try? fm.createDirectory(at: appSupport, withIntermediateDirectories: true)
        let targetDb = appSupport.appendingPathComponent("lokal_native.db")

        if !fm.fileExists(atPath: targetDb.path),
           let docs = fm.urls(for: .documentDirectory, in: .userDomainMask).first {
            let legacyDb = docs.appendingPathComponent("lokal_native.db")
            if fm.fileExists(atPath: legacyDb.path) {
                for suffix in ["", "-wal", "-shm"] {
                    let src = docs.appendingPathComponent("lokal_native.db\(suffix)")
                    let dst = appSupport.appendingPathComponent("lokal_native.db\(suffix)")
                    if fm.fileExists(atPath: src.path) {
                        try? fm.moveItem(at: src, to: dst)
                    }
                }
            }
        }
        return targetDb.path
    }

    static func runIfNeeded(core: LokalCoreBridge) {
        let defaults = UserDefaults.standard
        let oldContainerRoot = defaults.string(forKey: "flutter.lokal.ios.container_root")
        let currentHome = NSHomeDirectory()

        if getSetting(core, doneKey) != "true" {
            let allDefaults = defaults.dictionaryRepresentation()
            let hasFlutterPrefs = allDefaults.keys.contains { $0.hasPrefix("flutter.") }
            let hasFlutterSecrets = readKeychain("konnekted.spotify.tokens.v1") != nil
                || readKeychain("lokal.ytmusic.session.v1") != nil
                || readKeychain("lastfm_session_key") != nil
                || readKeychain("listenbrainz_user_token") != nil
                || readKeychain("kouzu_api_key") != nil
                || readKeychain("konnekted.discovery.sources.v1") != nil

            if hasFlutterPrefs || hasFlutterSecrets {
                DiagnosticsLogger.shared.log(level: "INFO", tag: "Migration", message: "Starting seamless Flutter -> Native migration")
                migrateAccountsAndSources(core: core, defaults: defaults)
                migratePreferences(core: core, defaults: defaults, oldRoot: oldContainerRoot, newRoot: currentHome)
                migrateCollectionsAndRadio(core: core, defaults: defaults)
                migratePlaylistsAndLikes(core: core, defaults: defaults, oldRoot: oldContainerRoot, newRoot: currentHome)
                migrateMorneyeAddons()
            }
            setSetting(core, doneKey, "true")
        }

        if getSetting(core, historyV2Key) != "true" {
            migrateV2PrefsAndHistory(core: core, defaults: defaults, oldRoot: oldContainerRoot, newRoot: currentHome)
            setSetting(core, historyV2Key, "true")
        }

        if getSetting(core, motionCacheV3Key) != "true" {
            migrateV3MotionCache(core: core, defaults: defaults)
            setSetting(core, motionCacheV3Key, "true")
        }
    }

    private static func migrateV3MotionCache(core: LokalCoreBridge, defaults: UserDefaults) {
        let fm = FileManager.default
        let appSupport = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
        let docs = fm.urls(for: .documentDirectory, in: .userDomainMask).first
        let cacheCandidates = [
            appSupport?.appendingPathComponent("motion_art_offline"),
            docs?.appendingPathComponent("motion_art_offline")
        ].compactMap { $0 }
        for dir in cacheCandidates where fm.fileExists(atPath: dir.path) {
            _ = core.dispatchRaw(op: "import_flutter_motion_cache", payload: ["offline_dir": dir.path])
        }

        // Import Flutter per-song disabled motion covers (lokal.motion.disabled_songs)
        var disabled = Set(
            (getSetting(core, "motion_disabled_songs") ?? "")
                .components(separatedBy: "||")
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
        )
        if let arr = defaults.stringArray(forKey: "flutter.lokal.motion.disabled_songs") {
            for item in arr where !item.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                disabled.insert(item.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
            }
        } else if let raw = defaults.string(forKey: "flutter.lokal.motion.disabled_songs"),
                  let parsed = parseJsonArray(raw) as? [String] {
            for item in parsed where !item.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                disabled.insert(item.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
            }
        }
        if !disabled.isEmpty {
            setSetting(core, "motion_disabled_songs", disabled.sorted().joined(separator: "||"))
        }
    }

    /// Reconciles Flutter playlists (whose `songIds` are local Isar IDs or file paths without `songSnapshots`)
    /// against native SQLite library tracks. Populates existing empty playlists in-place by name.
    static func reconcileFlutterPlaylists(core: LokalCoreBridge) {
        let defaults = UserDefaults.standard
        let fm = FileManager.default
        let appSupport = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
        let docs = fm.urls(for: .documentDirectory, in: .userDomainMask).first

        let rawPlaylists = defaults.string(forKey: "flutter.playlists")
        guard let rawPlaylists, !rawPlaylists.isEmpty, rawPlaylists != "[]" else { return }

        let isarPath = [
            appSupport?.appendingPathComponent("flick_player.isar"),
            docs?.appendingPathComponent("flick_player.isar"),
            docs?.appendingPathComponent("flick_player.pre-storage-migration.isar")
        ].compactMap { $0 }.first(where: { fm.fileExists(atPath: $0.path) })?.path

        var payload: [String: Any] = ["playlists_json": rawPlaylists]
        if let isarPath { payload["isar_path"] = isarPath }
        let res = core.dispatchRaw(op: "import_flutter_playlists", payload: payload)
        if let dict = res.data as? [String: Any], ((dict["tracks_linked"] as? NSNumber)?.intValue ?? 0) > 0 {
            setSetting(core, "flutter_playlists_v4_hydrated", "true")
        }
    }

    private static func migrateV2PrefsAndHistory(core: LokalCoreBridge, defaults: UserDefaults, oldRoot: String?, newRoot: String) {
        if let appearance = parseJsonDict(defaults.string(forKey: "flutter.lokal.appearance.v1")),
           let showGreeting = appearance["showHomeGreeting"] as? Bool,
           getSetting(core, "show_home_greeting") == nil {
            setSetting(core, "show_home_greeting", showGreeting ? "true" : "false")
        }
        if defaults.object(forKey: "flutter.animated_album_art") != nil,
           getSetting(core, "motion_covers_enabled") == nil {
            setSetting(core, "motion_covers_enabled", defaults.bool(forKey: "flutter.animated_album_art") ? "true" : "false")
        }
        if let sources = defaults.stringArray(forKey: "flutter.lokal.motion.sources"),
           !sources.isEmpty, getSetting(core, "motion_cover_sources") == nil {
            setSetting(core, "motion_cover_sources", sources.joined(separator: ","))
        }
        if defaults.object(forKey: "flutter.lokal.motion.spotify_first") != nil,
           getSetting(core, "motion_spotify_first") == nil {
            setSetting(core, "motion_spotify_first", defaults.bool(forKey: "flutter.lokal.motion.spotify_first") ? "true" : "false")
        }

        let fm = FileManager.default
        let appSupport = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
        let docs = fm.urls(for: .documentDirectory, in: .userDomainMask).first
        let isarCandidates = [
            appSupport?.appendingPathComponent("flick_player.isar"),
            docs?.appendingPathComponent("flick_player.isar"),
            docs?.appendingPathComponent("flick_player.pre-storage-migration.isar")
        ].compactMap { $0 }
        for isarUrl in isarCandidates where fm.fileExists(atPath: isarUrl.path) {
            _ = core.dispatchRaw(op: "import_flutter_isar", payload: ["path": isarUrl.path])
        }

        migrateLatestAutoBackup(core: core, oldRoot: oldRoot, newRoot: newRoot)
    }

    private static func rebasePath(_ raw: String?, oldRoot: String?, newRoot: String) -> String? {
        guard let raw, !raw.isEmpty else { return nil }
        if let oldRoot, !oldRoot.isEmpty, raw.hasPrefix(oldRoot) {
            return newRoot + String(raw.dropFirst(oldRoot.count))
        }
        return raw
    }

    private static func readKeychain(_ account: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: secureService,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess, let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private static func parseJsonDict(_ raw: String?) -> [String: Any]? {
        guard let raw, let data = raw.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    private static func parseJsonArray(_ raw: String?) -> [Any]? {
        guard let raw, let data = raw.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [Any]
    }

    private static func migrateAccountsAndSources(core: LokalCoreBridge, defaults: UserDefaults) {
        var accounts: [String: Any] = [:]
        var sources: [String: Any] = [:]
        var httpAddons: [[String: Any]] = []

        if let token = readKeychain("listenbrainz_user_token"), !token.isEmpty {
            accounts["listenbrainz"] = [
                "token": token,
                "username": readKeychain("listenbrainz_username") ?? ""
            ]
        }
        if let apiKey = readKeychain("lastfm_api_key"), !apiKey.isEmpty {
            accounts["lastfm"] = [
                "api_key": apiKey,
                "shared_secret": readKeychain("lastfm_shared_secret") ?? "",
                "session_key": readKeychain("lastfm_session_key") ?? "",
                "username": readKeychain("lastfm_username") ?? ""
            ]
        }
        if let sp = parseJsonDict(readKeychain("konnekted.spotify.tokens.v1")) {
            let cookie = (sp["sessionCookie"] as? String) ?? ""
            if !cookie.isEmpty {
                var metaName = ""
                if let meta = parseJsonDict(defaults.string(forKey: "flutter.konnekted.spotify.metadata.v1")) {
                    metaName = (meta["displayName"] as? String) ?? (meta["username"] as? String) ?? ""
                }
                accounts["spotify"] = [
                    "cookie": cookie,
                    "username": metaName
                ]
            }
        }
        if let ytm = parseJsonDict(readKeychain("lokal.ytmusic.session.v1")) {
            if let cookies = ytm["cookies"] as? [String: Any], !cookies.isEmpty {
                accounts["ytm"] = [
                    "cookies": cookies,
                    "visitorData": (ytm["visitorData"] as? String) ?? "",
                    "clientVersion": (ytm["clientVersion"] as? String) ?? ""
                ]
            }
        }

        if let kouzuKey = readKeychain("kouzu_api_key"), !kouzuKey.isEmpty {
            sources["kouzu_api_key"] = kouzuKey
            sources["kouzu_enabled"] = true
        }
        if defaults.object(forKey: "flutter.lokal_monochrome_enabled") != nil {
            sources["monochrome_enabled"] = defaults.bool(forKey: "flutter.lokal_monochrome_enabled")
        }
        if defaults.object(forKey: "flutter.lokal_soundcloud_enabled") != nil {
            sources["soundcloud_enabled"] = defaults.bool(forKey: "flutter.lokal_soundcloud_enabled")
        }
        if defaults.object(forKey: "flutter.lokal_kouzu_enabled") != nil {
            sources["kouzu_enabled"] = defaults.bool(forKey: "flutter.lokal_kouzu_enabled")
        }

        if let disc = parseJsonDict(readKeychain("konnekted.discovery.sources.v1")) {
            if let ytEnabled = disc["youtubeEnabled"] as? Bool {
                setSetting(core, "ytm_catalogue_enabled", ytEnabled ? "true" : "false")
            }
            if let addons = disc["addons"] as? [[String: Any]] {
                for a in addons {
                    let ep = (a["endpoint"] as? String) ?? ""
                    guard !ep.isEmpty else { continue }
                    httpAddons.append([
                        "id": (a["id"] as? String) ?? UUID().uuidString,
                        "label": (a["label"] as? String) ?? "Add-on",
                        "endpoint": ep,
                        "manifest_url": (a["manifestUrl"] as? String) ?? "",
                        "signing_key": (a["signingKey"] as? String) ?? (a["token"] as? String) ?? "",
                        "enabled": (a["enabled"] as? Bool) ?? true
                    ])
                }
            }
        }

        if !accounts.isEmpty || !sources.isEmpty || !httpAddons.isEmpty {
            let bundle: [String: Any] = [
                "format": "lokal-accounts-bundle",
                "version": 1,
                "source": "flutter-ios-migration",
                "accounts": accounts,
                "sources": sources,
                "http_addons": httpAddons
            ]
            if let data = try? JSONSerialization.data(withJSONObject: bundle),
               let jsonStr = String(data: data, encoding: .utf8) {
                _ = core.dispatchRaw(op: "accounts_import_bundle", payload: ["bundle_json": jsonStr])
            }
        }

        // Preserve paired desktop origin for Lokal Link
        if let origin = defaults.string(forKey: "flutter.konnekted.lokal_remote.origin.v1"), !origin.isEmpty {
            setSetting(core, "remote_last_origin", origin)
        }
    }

    private static func migratePreferences(core: LokalCoreBridge, defaults: UserDefaults, oldRoot: String?, newRoot: String) {
        if let profile = parseJsonDict(defaults.string(forKey: "flutter.lokal.you.profile.v1")) {
            if let username = profile["username"] as? String, !username.isEmpty {
                setSetting(core, "profile_name", username)
            }
            if let avatar = rebasePath(profile["avatarPath"] as? String, oldRoot: oldRoot, newRoot: newRoot),
               FileManager.default.fileExists(atPath: avatar) {
                setSetting(core, "profile_avatar_path", avatar)
            }
        }

        if let appearance = parseJsonDict(defaults.string(forKey: "flutter.lokal.appearance.v1")) {
            if let fs = appearance["fullscreenCover"] as? Bool, fs {
                setSetting(core, "player_artwork_style", PlayerArtworkStyle.fullscreenCover.rawValue)
                setSetting(core, "fullscreen_cover_mode", "true")
            }
            if let showGreeting = appearance["showHomeGreeting"] as? Bool {
                setSetting(core, "show_home_greeting", showGreeting ? "true" : "false")
            }
            if let accent = appearance["accent"] as? String, !accent.isEmpty {
                setSetting(core, "accent_theme", accent)
            }
        }

        if defaults.object(forKey: "flutter.lyrics_auto_fetch") != nil {
            setSetting(core, "lyrics_auto_fetch", defaults.bool(forKey: "flutter.lyrics_auto_fetch") ? "true" : "false")
        }
        if defaults.object(forKey: "flutter.swipe_queue_directions_reversed") != nil {
            setSetting(core, "swipe_queue_directions_reversed", defaults.bool(forKey: "flutter.swipe_queue_directions_reversed") ? "true" : "false")
        }
        if defaults.object(forKey: "flutter.audio_crossfade_duration_secs") != nil {
            let secs = Int(defaults.double(forKey: "flutter.audio_crossfade_duration_secs").rounded())
            setSetting(core, "crossfade_sec", String(max(0, min(12, secs))))
        }
    }

    private static func migrateCollectionsAndRadio(core: LokalCoreBridge, defaults: UserDefaults) {
        if let followed = defaults.stringArray(forKey: "flutter.lokal.artist.follow.names.v1"), !followed.isEmpty {
            setSetting(core, "followed_artists", followed.joined(separator: "||"))
        }
        if let savedRaw = defaults.string(forKey: "flutter.lokal.library.saved_online_albums.v1"),
           let arr = parseJsonArray(savedRaw) as? [[String: Any]] {
            let normalized: [[String: Any]] = arr.compactMap { a in
                guard let title = a["title"] as? String, !title.isEmpty else { return nil }
                return [
                    "id": (a["id"] as? String) ?? UUID().uuidString,
                    "title": title,
                    "artist": (a["artist"] as? String) ?? "",
                    "artwork_url": (a["artwork"] as? String) ?? (a["artwork_url"] as? String) ?? "",
                    "release_date": a["date"] ?? NSNull(),
                    "year": NSNull(),
                    "track_count": a["trackCount"] ?? NSNull(),
                    "kind": (a["kind"] as? String) ?? "album",
                    "url": (a["url"] as? String) ?? ""
                ]
            }
            if let data = try? JSONSerialization.data(withJSONObject: normalized),
               let s = String(data: data, encoding: .utf8) {
                setSetting(core, "saved_online_albums_json", s)
            }
        }
        let radioRaw = defaults.string(forKey: "flutter.lokal_station_favorites_v1")
            ?? defaults.string(forKey: "flutter.lokal_radio_favorites")
        if let radioMap = parseJsonDict(radioRaw) {
            for (_, v) in radioMap {
                guard let st = v as? [String: Any],
                      let url = st["url"] as? String, !url.isEmpty else { continue }
                let payload: [String: Any] = [
                    "station": [
                        "id": (st["id"] as? String) ?? UUID().uuidString,
                        "name": (st["title"] as? String) ?? (st["name"] as? String) ?? "Radio",
                        "url": url,
                        "codec": (st["codec"] as? String) ?? "MP3",
                        "bitrate_kbps": (st["bitrate"] as? Int) ?? 128,
                        "country": (st["country"] as? String) ?? "",
                        "country_code": (st["countrycode"] as? String) ?? "",
                        "tags": (st["genre"] as? String) ?? "",
                        "favicon": (st["icon"] as? String) ?? NSNull(),
                        "is_lossless": (st["lossless"] as? Bool) ?? false
                    ]
                ]
                _ = core.dispatchRaw(op: "radio_favorite_toggle", payload: payload)
            }
        }
    }

    private static func migratePlaylistsAndLikes(core: LokalCoreBridge, defaults: UserDefaults, oldRoot: String?, newRoot: String) {
        var tracksToUpsert: [[String: Any]] = []
        var likedIds = Set<String>()

        // Liked songs metadata (covers both local & online likes!)
        let favIds = Set(defaults.stringArray(forKey: "flutter.favorite_song_ids") ?? [])
        if let metaMap = parseJsonDict(defaults.string(forKey: "flutter.favorite_online_song_metadata_v1")) {
            for (songId, raw) in metaMap {
                guard let m = raw as? [String: Any] else { continue }
                let rawPath = rebasePath(m["filePath"] as? String, oldRoot: oldRoot, newRoot: newRoot) ?? ""
                let trackId = rawPath.isEmpty ? "flutter_like:\(songId)" : rawPath
                if favIds.isEmpty || favIds.contains(songId) {
                    likedIds.insert(trackId)
                }
                tracksToUpsert.append(makeTrackDict(id: trackId, uri: rawPath, meta: m, liked: true))
            }
        }

        // Playlists + songSnapshots
        var playlistImports: [(name: String, trackIds: [String])] = []
        if let plsRaw = defaults.string(forKey: "flutter.playlists"),
           let pls = parseJsonArray(plsRaw) as? [[String: Any]] {
            for pl in pls {
                guard let name = pl["name"] as? String, !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { continue }
                let songIds = (pl["songIds"] as? [String]) ?? []
                let snapshots = (pl["songSnapshots"] as? [String: Any]) ?? [:]
                var resolvedIds: [String] = []
                for sid in songIds {
                    if let snap = snapshots[sid] as? [String: Any] {
                        let rawPath = rebasePath(snap["filePath"] as? String, oldRoot: oldRoot, newRoot: newRoot) ?? ""
                        let tid = rawPath.isEmpty ? "flutter_pl:\(sid)" : rawPath
                        tracksToUpsert.append(makeTrackDict(id: tid, uri: rawPath, meta: snap, liked: likedIds.contains(tid)))
                        resolvedIds.append(tid)
                    }
                }
                playlistImports.append((name: name, trackIds: resolvedIds))
            }
        }

        if !tracksToUpsert.isEmpty {
            _ = core.dispatchRaw(op: "upsert_tracks", payload: ["tracks": tracksToUpsert])
        }
        for pl in playlistImports {
            if let created = core.dispatchDecode(op: "create_playlist", payload: ["name": pl.name, "description": ""], as: PlaylistModel.self) {
                for tid in pl.trackIds {
                    _ = core.dispatchRaw(op: "add_track_to_playlist", payload: ["playlist_id": created.id, "track_id": tid])
                }
            }
        }
    }

    private static func migrateLatestAutoBackup(core: LokalCoreBridge, oldRoot: String?, newRoot: String) {
        let fm = FileManager.default
        guard let appSupport = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else { return }
        let backupDir = appSupport.appendingPathComponent("Lokal Backups")
        guard let files = try? fm.contentsOfDirectory(at: backupDir, includingPropertiesForKeys: [.contentModificationDateKey]),
              let latest = files
                .filter({ $0.lastPathComponent.hasSuffix(".json.gz") })
                .sorted(by: { $0.lastPathComponent > $1.lastPathComponent })
                .first,
              let compressed = try? Data(contentsOf: latest),
              let rawData = gunzip(compressed),
              let root = (try? JSONSerialization.jsonObject(with: rawData)) as? [String: Any] else {
            return
        }

        var songById: [String: [String: Any]] = [:]
        if let songs = root["songs"] as? [[String: Any]] {
            var batch: [[String: Any]] = []
            for s in songs {
                let sid = "\(s["id"] ?? "")"
                songById[sid] = s
                if let fp = rebasePath(s["filePath"] as? String, oldRoot: oldRoot, newRoot: newRoot), !fp.isEmpty {
                    batch.append(makeTrackDict(id: fp, uri: fp, meta: s, liked: false))
                }
            }
            if !batch.isEmpty {
                _ = core.dispatchRaw(op: "upsert_tracks", payload: ["tracks": batch])
            }
        }

        if let recent = root["recentlyPlayed"] as? [[String: Any]] {
            for entry in recent.prefix(100) {
                let sid = "\(entry["songId"] ?? "")"
                let listened = (entry["listenedMs"] as? Int64) ?? 30_000
                if let s = songById[sid],
                   let fp = rebasePath(s["filePath"] as? String, oldRoot: oldRoot, newRoot: newRoot), !fp.isEmpty {
                    _ = core.dispatchRaw(op: "record_play", payload: [
                        "track": makeTrackDict(id: fp, uri: fp, meta: s, liked: false),
                        "listened_ms": max(30_000, listened)
                    ])
                }
            }
        }
    }

    private static func migrateMorneyeAddons() {
        let fm = FileManager.default
        guard let appSupport = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else { return }
        let root = appSupport.appendingPathComponent("morneye")
        let indexUrl = root.appendingPathComponent("index.json")
        guard let data = try? Data(contentsOf: indexUrl),
              let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let packages = obj["packages"] as? [[String: Any]] else {
            return
        }

        let masterKeyData: Data? = readKeychain("lokal.morneye.master.v1").flatMap { Data(base64Encoded: $0) }
        let stateDir = root.appendingPathComponent("state")
        try? fm.createDirectory(at: stateDir, withIntermediateDirectories: true)

        var enabledMap: [String: Bool] = [:]
        var originsMap: [String: String] = [:]

        for pkg in packages {
            guard let oldKey = pkg["key"] as? String,
                  let manifest = pkg["manifest"] as? [String: Any],
                  let name = manifest["name"] as? String, !name.isEmpty else { continue }
            enabledMap[name] = (pkg["enabled"] as? Bool) ?? true
            if let repoId = pkg["repository_id"] as? String, !repoId.isEmpty {
                originsMap[name] = repoId
            }

            let oldPkgDir = root.appendingPathComponent("packages").appendingPathComponent(oldKey)
            let newPkgDir = root.appendingPathComponent("packages").appendingPathComponent(name)
            if fm.fileExists(atPath: oldPkgDir.path) && !fm.fileExists(atPath: newPkgDir.path) {
                try? fm.moveItem(at: oldPkgDir, to: newPkgDir)
            }

            let oldDataDir = root.appendingPathComponent("data").appendingPathComponent(oldKey)
            let plainStorage = oldDataDir.appendingPathComponent("storage.json")
            if fm.fileExists(atPath: plainStorage.path) {
                try? fm.copyItem(at: plainStorage, to: stateDir.appendingPathComponent("\(name).storage.json"))
            }
            if let mk = masterKeyData, mk.count == 32 {
                for purpose in ["settings", "auth", "credentials", "session"] {
                    let encFile = oldDataDir.appendingPathComponent("\(purpose).enc")
                    if let encData = try? Data(contentsOf: encFile),
                       let plain = decryptMorneyeEnc(data: encData, masterKey: mk, purpose: purpose, namespaceKey: oldKey) {
                        try? plain.write(to: stateDir.appendingPathComponent("\(name).\(purpose).json"))
                    }
                }
            }
        }

        if let repos = obj["repositories"] as? [[String: Any]],
           let reposData = try? JSONSerialization.data(withJSONObject: repos) {
            try? reposData.write(to: root.appendingPathComponent("repos.json"))
        }
        let newIndex: [String: Any] = ["enabled": enabledMap, "repoOrigins": originsMap]
        if let newIndexData = try? JSONSerialization.data(withJSONObject: newIndex) {
            try? newIndexData.write(to: indexUrl)
        }
    }

    private static func decryptMorneyeEnc(data: Data, masterKey: Data, purpose: String, namespaceKey: String) -> Data? {
        guard data.count > 28 else { return nil }
        let msg = Data("Lokal Morneye storage v1\0\(purpose)\0\(namespaceKey)".utf8)
        let derived = HMAC<SHA256>.authenticationCode(for: msg, using: SymmetricKey(data: masterKey))
        let aesKey = SymmetricKey(data: Data(derived))
        guard let box = try? AES.GCM.SealedBox(combined: data) else { return nil }
        return try? AES.GCM.open(box, using: aesKey)
    }

    private static func gunzip(_ data: Data) -> Data? {
        guard !data.isEmpty else { return nil }
        var stream = z_stream()
        var status = inflateInit2_(&stream, MAX_WBITS + 32, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size))
        guard status == Z_OK else { return nil }
        defer { inflateEnd(&stream) }

        var output = Data()
        let chunkSize = 16384
        var buffer = [UInt8](repeating: 0, count: chunkSize)
        data.withUnsafeBytes { rawBuf in
            guard let base = rawBuf.bindMemory(to: Bytef.self).baseAddress else { return }
            stream.next_in = UnsafeMutablePointer(mutating: base)
            stream.avail_in = uInt(data.count)
            repeat {
                buffer.withUnsafeMutableBytes { outBuf in
                    stream.next_out = outBuf.bindMemory(to: Bytef.self).baseAddress
                    stream.avail_out = uInt(chunkSize)
                    status = inflate(&stream, Z_NO_FLUSH)
                }
                let produced = chunkSize - Int(stream.avail_out)
                if produced > 0 { output.append(buffer, count: produced) }
            } while status == Z_OK
        }
        return status == Z_STREAM_END ? output : nil
    }

    private static func makeTrackDict(id: String, uri: String, meta: [String: Any], liked: Bool) -> [String: Any] {
        let isRemote = uri.hasPrefix("http://") || uri.hasPrefix("https://") || uri.isEmpty
        return [
            "id": id,
            "title": (meta["title"] as? String) ?? "Unknown Title",
            "artist": (meta["artist"] as? String) ?? "Unknown Artist",
            "album": (meta["album"] as? String) ?? "Unknown Album",
            "genre": (meta["genre"] as? String) ?? "",
            "year": (meta["year"] as? Int) ?? 0,
            "duration_ms": (meta["durationMs"] as? Int64) ?? 0,
            "uri": uri,
            "artwork_uri": (meta["albumArt"] as? String) ?? NSNull(),
            "codec": (meta["codec"] as? String) ?? (meta["fileType"] as? String) ?? "audio",
            "quality_tier": (meta["resolution"] as? String) ?? "Local",
            "liked": liked,
            "is_remote_stream": isRemote
        ]
    }

    private static func getSetting(_ core: LokalCoreBridge, _ key: String) -> String? {
        let res = core.dispatchRaw(op: "get_setting", payload: ["key": key])
        guard res.ok, let dict = res.data as? [String: Any] else {
            return nil
        }
        return dict["value"] as? String
    }

    private static func setSetting(_ core: LokalCoreBridge, _ key: String, _ value: String) {
        _ = core.dispatchRaw(op: "set_setting", payload: ["key": key, "value": value])
    }
}
