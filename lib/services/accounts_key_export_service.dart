import 'dart:convert';
import 'dart:io';

import 'package:flick/data/database.dart';
import 'package:flick/features/discovery/discovery_settings.dart';
import 'package:flick/features/discovery/kouzu_credentials.dart';
import 'package:flick/features/discovery/youtube_music_store.dart';
import 'package:flick/features/spotify/spotify_storage.dart';
import 'package:flick/providers/opt_in_source_provider.dart';
import 'package:flick/services/lastfm/lastfm_credentials.dart';
import 'package:flick/services/listenbrainz/listenbrainz_credentials.dart';
import 'package:flick/services/share_service.dart';
import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:isar_community/isar.dart';
import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';
import 'package:share_plus/share_plus.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// Builds a portable `lokal-accounts-bundle` v1 JSON payload for importing
/// accounts, API keys, HTTP add-ons, and network server credentials from the
/// Flutter app into Lokal Native.
class AccountsKeyExportService {
  const AccountsKeyExportService();

  static const format = 'lokal-accounts-bundle';
  static const version = 1;
  static const fileName = 'lokal-accounts-keys.json';

  Future<Map<String, dynamic>> buildBundle() async {
    final prefs = await SharedPreferences.getInstance();

    // ListenBrainz
    String lbToken = '';
    String lbUser = '';
    try {
      final lb = ListenBrainzCredentials();
      lbToken = (await lb.getUserToken())?.trim() ?? '';
      lbUser = (await lb.getUsername())?.trim() ?? '';
    } catch (_) {}

    // Last.fm
    String lfKey = '';
    String lfSecret = '';
    String lfSession = '';
    String lfUser = '';
    try {
      final lf = LastFmCredentials();
      lfKey = (await lf.getApiKey())?.trim() ?? '';
      lfSecret = (await lf.getSharedSecret())?.trim() ?? '';
      lfSession = (await lf.getSessionKey())?.trim() ?? '';
      lfUser = (await lf.getUsername())?.trim() ?? '';
    } catch (_) {}

    // Spotify
    String spCookie = '';
    bool spAutoUpdate = false;
    bool spSyncLikes = false;
    try {
      final spSettings = SpotifySettingsStore();
      final tokens = await spSettings.tokenStore.readTokens();
      spCookie = tokens?.sessionCookie?.trim() ?? '';
      spAutoUpdate = await spSettings.loadPlaylistAutoUpdate();
      spSyncLikes = await spSettings.loadDiscoveryEnabled();
    } catch (_) {}

    // YouTube Music
    Map<String, String> ytmCookies = const {};
    String ytmVisitorData = '';
    String ytmClientVersion = '';
    try {
      final session = await YoutubeMusicSessionStore().read();
      if (session != null && session.signedIn) {
        ytmCookies = session.cookies;
        ytmVisitorData = session.visitorData ?? '';
        ytmClientVersion = session.clientVersion ?? '';
      }
    } catch (_) {}

    // Kouzu
    String kouzuKey = '';
    try {
      kouzuKey = (await KouzuCredentials().getApiKey())?.trim() ?? '';
    } catch (_) {}

    // HTTP Add-ons
    final addons = <Map<String, dynamic>>[];
    bool ytmCatalogEnabled = true;
    try {
      final ds = await DiscoverySettingsStore().load();
      ytmCatalogEnabled = ds.youtubeEnabled;
      for (final a in ds.addons) {
        addons.add({
          'id': a.id,
          'label': a.label,
          'endpoint': a.endpoint,
          if (a.manifestUrl != null) 'manifest_url': a.manifestUrl,
          'signing_key': a.signingKey,
          'enabled': a.enabled,
        });
      }
    } catch (_) {}

    // Network Servers
    final servers = <Map<String, dynamic>>[];
    try {
      if (Database.isInitialized) {
        final rows = await Database.networkServers.where().findAll();
        for (final s in rows) {
          if (s.baseUrl.trim().isEmpty || s.protocol.trim().isEmpty) continue;
          servers.add({
            'id': 'flutter_${s.id}',
            'label': s.label,
            'protocol': s.protocol,
            'base_url': s.baseUrl,
            'username': s.username ?? '',
            'token': s.token ?? '',
          });
        }
      }
    } catch (_) {}

    return {
      'format': format,
      'version': version,
      'source': 'lokal-flutter',
      'exported_at': DateTime.now().toUtc().toIso8601String(),
      'accounts': {
        'listenbrainz': {'token': lbToken, 'username': lbUser},
        'lastfm': {
          'api_key': lfKey,
          'shared_secret': lfSecret,
          'session_key': lfSession,
          'username': lfUser,
        },
        'spotify': {
          'cookie': spCookie,
          'username': '',
          'auto_update_playlists': spAutoUpdate,
          'sync_likes': spSyncLikes,
        },
        'ytm': {
          'cookies': ytmCookies.isEmpty ? null : ytmCookies,
          'username': '',
          'visitor_data': ytmVisitorData,
          'client_version': ytmClientVersion,
        },
      },
      'sources': {
        'kouzu_api_key': kouzuKey,
        'kouzu_enabled': prefs.getBool(kouzuEnabledPreferenceKey) ?? kouzuKey.isNotEmpty,
        'monochrome_enabled': prefs.getBool(monochromeEnabledPreferenceKey) ?? false,
        'soundcloud_enabled': prefs.getBool(soundCloudEnabledPreferenceKey) ?? true,
        'ytm_catalogue_enabled': ytmCatalogEnabled,
      },
      'http_addons': addons,
      'network_servers': servers,
    };
  }

  Future<String> exportJsonString() async {
    final bundle = await buildBundle();
    return const JsonEncoder.withIndent('  ').convert(bundle);
  }

  Future<void> copyToClipboard() async {
    final jsonStr = await exportJsonString();
    await Clipboard.setData(ClipboardData(text: jsonStr));
  }

  Future<File> writeAndShareFile(BuildContext context) async {
    final jsonStr = await exportJsonString();
    final dir = await getTemporaryDirectory();
    final file = File(p.join(dir.path, fileName));
    await file.writeAsString(jsonStr, flush: true);
    if (context.mounted) {
      await shareWithContext(
        context,
        files: [XFile(file.path, mimeType: 'application/json', name: fileName)],
        subject: 'Lokal Accounts & Keys Export',
      );
    }
    return file;
  }
}
