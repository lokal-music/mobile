import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;

import 'lastfm_discovery.dart';

/// ListenBrainz Discovery: Daily & Weekly Jams / Exploration playlists,
/// collaborative-filtering recommendations, top artists & releases, and
/// recent listen history — completely free and open, no API key required.

const _lbBaseUrl = 'https://api.listenbrainz.org';
const _jspfPlaylistExt = 'https://musicbrainz.org/doc/jspf#playlist';
const _jspfTrackExt = 'https://musicbrainz.org/doc/jspf#track';
const _requestTimeout = Duration(seconds: 10);

String _coverArtUrl(String? caaReleaseMbid) {
  final mbid = caaReleaseMbid?.trim() ?? '';
  if (mbid.isEmpty) return '';
  return 'https://coverartarchive.org/release/${Uri.encodeComponent(mbid)}/front-250';
}

String _mbidFromIdentifier(Object? raw) {
  final value = switch (raw) {
    String s => s.trim(),
    List list when list.isNotEmpty => '${list.first}'.trim(),
    _ => '',
  };
  if (value.isEmpty) return '';
  final uri = Uri.tryParse(value);
  if (uri != null && uri.pathSegments.isNotEmpty) {
    for (var i = uri.pathSegments.length - 1; i >= 0; i--) {
      if (uri.pathSegments[i].isNotEmpty) return uri.pathSegments[i];
    }
  }
  return value;
}

int _intOf(Object? value) => value is num
    ? value.toInt()
    : value is String
    ? int.tryParse(value) ?? double.tryParse(value)?.toInt() ?? 0
    : 0;

Map<String, String> _lbHeaders(String? token) {
  final trimmed = token?.trim() ?? '';
  return {
    'Accept': 'application/json',
    'User-Agent': 'Lokal/1.0 (https://lokal-music.github.io)',
    if (trimmed.isNotEmpty) 'Authorization': 'Token $trimmed',
  };
}

class _LbResponse {
  const _LbResponse({this.data, this.noContent = false, this.error});

  final Map<String, dynamic>? data;
  final bool noContent;
  final String? error;

  bool get ok => error == null;
}

Future<_LbResponse> _lbGet(
  http.Client client,
  String path, {
  Map<String, String>? queryParameters,
  String? token,
}) async {
  try {
    final uri = Uri.parse(
      '$_lbBaseUrl$path',
    ).replace(queryParameters: queryParameters);
    final response = await client
        .get(uri, headers: _lbHeaders(token))
        .timeout(_requestTimeout);
    if (response.statusCode == 204) {
      return const _LbResponse(noContent: true);
    }
    if (response.statusCode < 200 || response.statusCode >= 300) {
      return _LbResponse(
        error: 'HTTP ${response.statusCode}: ${response.reasonPhrase ?? 'error'}',
      );
    }
    if (response.body.trim().isEmpty) {
      return const _LbResponse(noContent: true);
    }
    final decoded = jsonDecode(response.body);
    if (decoded is Map<String, dynamic>) {
      return _LbResponse(data: decoded);
    }
    return const _LbResponse(error: 'Unexpected JSON response');
  } catch (error) {
    return _LbResponse(error: '$error');
  }
}

/// Priority score for ListenBrainz created-for playlists (lower = shown first).
int _playlistPriority(String sourcePatch, String title) {
  final patch = sourcePatch.toLowerCase();
  final lowerTitle = title.toLowerCase();
  if (patch == 'daily-jams' || lowerTitle.contains('daily jams')) return 0;
  if (patch == 'weekly-jams' || lowerTitle.contains('weekly jams')) return 1;
  if (patch == 'weekly-exploration' ||
      lowerTitle.contains('weekly exploration')) {
    return 2;
  }
  if (patch.contains('weekly-new') || lowerTitle.contains('new releases')) {
    return 3;
  }
  if (patch.contains('top-discoveries') ||
      lowerTitle.contains('top discoveries')) {
    return 4;
  }
  return 10;
}

/// Parses JSPF `playlist.track[]` into [LokalDiscoveryTrack]s.
List<LokalDiscoveryTrack> parseListenBrainzJspfTracks(
  Map<String, dynamic> playlist, {
  String? reason,
}) {
  final rawTracks = playlist['track'];
  if (rawTracks is! List) return const [];
  final out = <LokalDiscoveryTrack>[];
  for (final raw in rawTracks) {
    if (raw is! Map) continue;
    final title = '${raw['title'] ?? ''}'.trim();
    final artist = '${raw['creator'] ?? ''}'.trim();
    if (title.isEmpty || artist.isEmpty) continue;
    final album = '${raw['album'] ?? ''}'.trim();
    final durationMs = _intOf(raw['duration']);
    String? caaReleaseMbid;
    final ext = raw['extension'];
    if (ext is Map) {
      final trackExt = ext[_jspfTrackExt];
      if (trackExt is Map) {
        final additional = trackExt['additional_metadata'];
        if (additional is Map) {
          caaReleaseMbid = additional['caa_release_mbid']?.toString();
        }
      }
    }
    final identifier = raw['identifier'];
    final url = switch (identifier) {
      String s => s,
      List list when list.isNotEmpty => '${list.first}',
      _ => '',
    };
    out.add(
      LokalDiscoveryTrack(
        title: title,
        artist: artist,
        album: album,
        artworkUrl: _coverArtUrl(caaReleaseMbid),
        url: url,
        duration: durationMs > 0 ? Duration(milliseconds: durationMs) : null,
        reason: reason,
      ),
    );
  }
  return out;
}

/// Loads tracks for a single ListenBrainz JSPF playlist by [playlistMbid].
Future<List<LokalDiscoveryTrack>> loadListenBrainzPlaylistTracks({
  required String playlistMbid,
  String? token,
  http.Client? client,
}) async {
  final mbid = playlistMbid.trim();
  if (mbid.isEmpty) return const [];
  final ownClient = client == null;
  final httpClient = client ?? http.Client();
  try {
    final res = await _lbGet(
      httpClient,
      '/1/playlist/${Uri.encodeComponent(mbid)}',
      token: token,
    );
    final playlist = res.data?['playlist'];
    if (playlist is! Map<String, dynamic>) return const [];
    final title = '${playlist['title'] ?? ''}'.trim();
    return parseListenBrainzJspfTracks(
      playlist,
      reason: title.isNotEmpty ? title : null,
    );
  } finally {
    if (ownClient) httpClient.close();
  }
}

List<T> _uniqueBy<T>(Iterable<T> items, String Function(T) keyOf) {
  final seen = <String>{};
  return [
    for (final item in items)
      if (seen.add(keyOf(item))) item,
  ];
}

List<T> _rotate<T>(List<T> items, int offset) =>
    items.isEmpty ? items : [...items.skip(offset), ...items.take(offset)];

class _LbSeedCacheEntry {
  const _LbSeedCacheEntry(this.at, this.cacheKey, this.result);

  final DateTime at;
  final String cacheKey;
  final LokalDiscovery result;
}

final _seeds = <String, _LbSeedCacheEntry>{};
const _seedTtl = Duration(minutes: 5);

/// Clears the in-memory ListenBrainz Discovery cache (used in tests or on sign-out).
void forgetListenBrainzSeeds() => _seeds.clear();

/// Loads ListenBrainz Discovery shelves for [username]:
/// - `mixes`: Daily Jams, Weekly Jams, Weekly Exploration & other created-for playlists
/// - `freshFinds`: collaborative-filtering recommendations blended with exploration tracks
/// - `history` & `quickPicks`: recent listens + 7-day play-count ranking
/// - `artists`: top artists (`month` → `quarter` → `all_time`)
/// - `albums`: top releases with Cover Art Archive artwork (`month` → `quarter` → `all_time`)
Future<LokalDiscovery> loadListenBrainzDiscovery({
  required String username,
  String? token,
  http.Client? client,
  int page = 0,
  bool force = false,
  DateTime? now,
}) async {
  final user = username.trim();
  if (user.isEmpty) {
    throw const LokalDiscoveryFailure(
      'Connect ListenBrainz in Data → Accounts to load your Discovery shelves.',
    );
  }
  final at = now ?? DateTime.now();
  page = page.clamp(0, 1000);
  final userKey = user.toLowerCase();
  final cacheKey = '${token?.trim() ?? ''}|$page';
  final cached = _seeds[userKey];
  if (!force &&
      cached != null &&
      cached.cacheKey == cacheKey &&
      !at.isBefore(cached.at) &&
      at.difference(cached.at) < _seedTtl) {
    return cached.result;
  }

  final ownClient = client == null;
  final httpClient = client ?? http.Client();
  final encodedUser = Uri.encodeComponent(user);
  final warnings = <String>[];

  try {
    Future<List<LokalDiscoveryMix>?> fetchMixes() async {
      final listRes = await _lbGet(
        httpClient,
        '/1/user/$encodedUser/playlists/createdfor',
        queryParameters: const {'count': '25'},
        token: token,
      );
      if (!listRes.ok) {
        warnings.add('playlists: ${listRes.error}');
        return null;
      }
      if (listRes.noContent || listRes.data == null) return const [];
      final rawPlaylists = listRes.data!['playlists'];
      if (rawPlaylists is! List) return const [];

      final candidates =
          <({String mbid, String title, String creator, String patch, int priority})>[];
      final seenMbids = <String>{};
      for (final item in rawPlaylists) {
        if (item is! Map) continue;
        final playlist = item['playlist'];
        if (playlist is! Map) continue;
        final mbid = _mbidFromIdentifier(playlist['identifier']);
        if (mbid.isEmpty || !seenMbids.add(mbid)) continue;
        final title = '${playlist['title'] ?? ''}'.trim();
        if (title.isEmpty) continue;
        final creator = '${playlist['creator'] ?? 'ListenBrainz'}'.trim();
        var patch = '';
        final ext = playlist['extension'];
        if (ext is Map) {
          final pExt = ext[_jspfPlaylistExt];
          if (pExt is Map) {
            final additional = pExt['additional_metadata'];
            if (additional is Map) {
              final algo = additional['algorithm_metadata'];
              if (algo is Map) {
                patch = '${algo['source_patch'] ?? ''}'.trim();
              }
            }
          }
        }
        candidates.add((
          mbid: mbid,
          title: title,
          creator: creator.isEmpty ? 'ListenBrainz' : creator,
          patch: patch,
          priority: _playlistPriority(patch, title),
        ));
      }
      candidates.sort((a, b) => a.priority.compareTo(b.priority));
      final selected = candidates.take(8).toList();
      if (selected.isEmpty) return const [];

      final resolved = await Future.wait(
        selected.map((entry) async {
          final detailRes = await _lbGet(
            httpClient,
            '/1/playlist/${Uri.encodeComponent(entry.mbid)}',
            token: token,
          );
          final playlist = detailRes.data?['playlist'];
          final tracks = playlist is Map<String, dynamic>
              ? parseListenBrainzJspfTracks(playlist, reason: entry.title)
              : const <LokalDiscoveryTrack>[];
          final artwork = tracks
              .map((t) => t.artworkUrl)
              .firstWhere((url) => url.isNotEmpty, orElse: () => '');
          final author = switch (entry.patch.toLowerCase()) {
            'daily-jams' => 'ListenBrainz · Daily Jams',
            'weekly-jams' => 'ListenBrainz · Weekly Jams',
            'weekly-exploration' => 'ListenBrainz · Weekly Exploration',
            _ => entry.creator,
          };
          return LokalDiscoveryMix(
            id: entry.mbid,
            title: entry.title,
            author: author,
            artworkUrl: artwork,
            tracks: tracks,
          );
        }),
      );
      return resolved;
    }

    Future<List<LokalDiscoveryTrack>?> fetchCfRecommendations() async {
      final cfRes = await _lbGet(
        httpClient,
        '/1/cf/recommendation/user/$encodedUser/recording',
        queryParameters: const {'count': '50'},
        token: token,
      );
      if (!cfRes.ok) {
        warnings.add('cf_recommendations: ${cfRes.error}');
        return null;
      }
      if (cfRes.noContent || cfRes.data == null) return const [];
      final payload = cfRes.data!['payload'];
      final rawMbids = payload is Map ? payload['mbids'] : null;
      if (rawMbids is! List || rawMbids.isEmpty) return const [];

      final allMbids = <String>[];
      for (final item in rawMbids) {
        if (item is Map) {
          final mbid = '${item['recording_mbid'] ?? ''}'.trim();
          if (mbid.isNotEmpty) allMbids.add(mbid);
        }
      }
      if (allMbids.isEmpty) return const [];

      final rotated = _rotate(
        allMbids,
        page == 0 ? 0 : (page * 10) % allMbids.length,
      );

      // Batch metadata resolution in chunks of up to 25 recording MBIDs.
      final batches = <List<String>>[];
      for (var i = 0; i < rotated.length && batches.length < 2; i += 25) {
        final end = i + 25 > rotated.length ? rotated.length : i + 25;
        batches.add(rotated.sublist(i, end));
      }

      final tracks = <LokalDiscoveryTrack>[];
      for (final batch in batches) {
        final metaRes = await _lbGet(
          httpClient,
          '/1/metadata/recording/',
          queryParameters: {
            'recording_mbids': batch.join(','),
            'inc': 'artist release',
          },
          token: token,
        );
        if (!metaRes.ok || metaRes.data == null) {
          if (!metaRes.ok) warnings.add('metadata: ${metaRes.error}');
          continue;
        }
        final map = metaRes.data!;
        for (final mbid in batch) {
          final entry = map[mbid];
          if (entry is! Map) continue;
          final rec = entry['recording'];
          final artistObj = entry['artist'];
          final releaseObj = entry['release'];

          final title = rec is Map ? '${rec['name'] ?? ''}'.trim() : '';
          var artist = '';
          if (artistObj is Map) {
            artist = '${artistObj['name'] ?? artistObj['artist_credit_name'] ?? ''}'
                .trim();
            if (artist.isEmpty && artistObj['artists'] is List) {
              final list = artistObj['artists'] as List;
              if (list.isNotEmpty && list.first is Map) {
                artist = '${(list.first as Map)['name'] ?? ''}'.trim();
              }
            }
          }
          if (title.isEmpty || artist.isEmpty) continue;

          final album = releaseObj is Map
              ? '${releaseObj['name'] ?? ''}'.trim()
              : '';
          final caaMbid = releaseObj is Map
              ? releaseObj['caa_release_mbid']?.toString()
              : null;
          final lengthMs = rec is Map ? _intOf(rec['length']) : 0;

          tracks.add(
            LokalDiscoveryTrack(
              title: title,
              artist: artist,
              album: album,
              artworkUrl: _coverArtUrl(caaMbid),
              url: 'https://musicbrainz.org/recording/$mbid',
              duration: lengthMs > 0 ? Duration(milliseconds: lengthMs) : null,
              reason: 'Recommended by ListenBrainz',
            ),
          );
        }
      }
      return tracks;
    }

    Future<List<LokalDiscoveryTrack>?> fetchRecentListens() async {
      final res = await _lbGet(
        httpClient,
        '/1/user/$encodedUser/listens',
        queryParameters: const {'count': '100'},
        token: token,
      );
      if (!res.ok) {
        warnings.add('listens: ${res.error}');
        return null;
      }
      if (res.noContent || res.data == null) return const [];
      final payload = res.data!['payload'];
      final rawListens = payload is Map ? payload['listens'] : null;
      if (rawListens is! List) return const [];

      final out = <LokalDiscoveryTrack>[];
      for (final raw in rawListens) {
        if (raw is! Map) continue;
        final meta = raw['track_metadata'];
        if (meta is! Map) continue;
        final title = '${meta['track_name'] ?? ''}'.trim();
        final artist = '${meta['artist_name'] ?? ''}'.trim();
        if (title.isEmpty || artist.isEmpty) continue;
        final album = '${meta['release_name'] ?? ''}'.trim();
        final listenedAt = _intOf(raw['listened_at']);

        String? caaMbid;
        int durationMs = 0;
        final mbidMapping = meta['mbid_mapping'];
        if (mbidMapping is Map) {
          caaMbid = mbidMapping['caa_release_mbid']?.toString();
        }
        final additional = meta['additional_info'];
        if (additional is Map) {
          caaMbid ??= additional['caa_release_mbid']?.toString();
          durationMs = _intOf(additional['duration_ms']);
          if (durationMs <= 0) {
            final secs = _intOf(additional['duration']);
            if (secs > 0) durationMs = secs * 1000;
          }
        }
        out.add(
          LokalDiscoveryTrack(
            title: title,
            artist: artist,
            album: album,
            artworkUrl: _coverArtUrl(caaMbid),
            scrobbledAt: listenedAt > 0 ? listenedAt : null,
            duration: durationMs > 0 ? Duration(milliseconds: durationMs) : null,
          ),
        );
      }
      return out;
    }

    Future<List<LokalDiscoveryArtist>?> fetchTopArtists() async {
      String? lastError;
      var anyOk = false;
      for (final range in const ['month', 'quarter', 'all_time']) {
        final res = await _lbGet(
          httpClient,
          '/1/stats/user/$encodedUser/artists',
          queryParameters: {'range': range, 'count': '30'},
          token: token,
        );
        if (!res.ok) {
          lastError = res.error;
          continue;
        }
        anyOk = true;
        if (res.noContent || res.data == null) continue;
        final payload = res.data!['payload'];
        final rawArtists = payload is Map ? payload['artists'] : null;
        if (rawArtists is! List || rawArtists.isEmpty) continue;
        final out = <LokalDiscoveryArtist>[];
        for (final raw in rawArtists) {
          if (raw is! Map) continue;
          final name = '${raw['artist_name'] ?? ''}'.trim();
          if (name.isEmpty) continue;
          final mbids = raw['artist_mbids'];
          final mbid = mbids is List && mbids.isNotEmpty ? '${mbids.first}' : '';
          out.add(
            LokalDiscoveryArtist(
              name: name,
              playcount: _intOf(raw['listen_count']),
              url: mbid.isNotEmpty ? 'https://musicbrainz.org/artist/$mbid' : '',
            ),
          );
        }
        if (out.isNotEmpty) return out.take(30).toList();
      }
      if (!anyOk && lastError != null) {
        warnings.add('artists: $lastError');
        return null;
      }
      return const [];
    }

    Future<List<LokalDiscoveryAlbum>?> fetchTopReleases() async {
      String? lastError;
      var anyOk = false;
      for (final range in const ['month', 'quarter', 'all_time']) {
        final res = await _lbGet(
          httpClient,
          '/1/stats/user/$encodedUser/releases',
          queryParameters: {'range': range, 'count': '30'},
          token: token,
        );
        if (!res.ok) {
          lastError = res.error;
          continue;
        }
        anyOk = true;
        if (res.noContent || res.data == null) continue;
        final payload = res.data!['payload'];
        final rawReleases = payload is Map ? payload['releases'] : null;
        if (rawReleases is! List || rawReleases.isEmpty) continue;
        final out = <LokalDiscoveryAlbum>[];
        for (final raw in rawReleases) {
          if (raw is! Map) continue;
          final title = '${raw['release_name'] ?? ''}'.trim();
          final artist = '${raw['artist_name'] ?? ''}'.trim();
          if (title.isEmpty || artist.isEmpty) continue;
          final caaMbid = raw['caa_release_mbid']?.toString();
          final releaseMbid = '${raw['release_mbid'] ?? ''}'.trim();
          out.add(
            LokalDiscoveryAlbum(
              title: title,
              artist: artist,
              artworkUrl: _coverArtUrl(caaMbid),
              playcount: _intOf(raw['listen_count']),
              url: releaseMbid.isNotEmpty
                  ? 'https://musicbrainz.org/release/$releaseMbid'
                  : '',
            ),
          );
        }
        if (out.isNotEmpty) return out.take(30).toList();
      }
      if (!anyOk && lastError != null) {
        warnings.add('releases: $lastError');
        return null;
      }
      return const [];
    }

    final results = await Future.wait<Object?>([
      fetchMixes(),
      fetchCfRecommendations(),
      fetchRecentListens(),
      fetchTopArtists(),
      fetchTopReleases(),
    ]);

    final mixes = results[0] as List<LokalDiscoveryMix>?;
    final cfTracks = results[1] as List<LokalDiscoveryTrack>?;
    final recentListens = results[2] as List<LokalDiscoveryTrack>?;
    final topArtists = results[3] as List<LokalDiscoveryArtist>?;
    final topAlbums = results[4] as List<LokalDiscoveryAlbum>?;

    if (results.every((value) => value == null)) {
      throw LokalDiscoveryFailure(
        warnings.isEmpty ? 'ListenBrainz did not answer.' : warnings.first,
      );
    }

    final history = recentListens?.take(100).toList();
    final quick = recentListens == null
        ? null
        : quickPicksFromHistory(recentListens, at).take(12).toList();

    // Build Fresh Finds from CF recommendations, blending in Weekly Exploration
    // and Daily Jams tracks when CF is sparse or unavailable.
    final explorationTracks = <LokalDiscoveryTrack>[];
    if (mixes != null) {
      for (final mix in mixes) {
        final lower = '${mix.author} ${mix.title}'.toLowerCase();
        if (lower.contains('exploration') || lower.contains('daily jams')) {
          explorationTracks.addAll(mix.tracks);
        }
      }
      if (explorationTracks.isEmpty) {
        for (final mix in mixes) {
          explorationTracks.addAll(mix.tracks);
        }
      }
    }

    final heardKeys = {
      for (final track in [...?history, ...?quick]) track.key,
    };

    List<LokalDiscoveryTrack>? freshFinds;
    if (cfTracks != null || explorationTracks.isNotEmpty) {
      final combined = _uniqueBy(
        [...?cfTracks, ...explorationTracks],
        (track) => track.key,
      );
      final unheard = combined
          .where((track) => !heardKeys.contains(track.key))
          .toList();
      final chosen = unheard.isNotEmpty ? unheard : combined;
      freshFinds = chosen.take(30).toList();
    }

    final discovery = LokalDiscovery(
      account: user,
      page: page,
      warnings: warnings.toSet().toList(),
      mixes: mixes,
      quickPicks: quick,
      history: history,
      artists: topArtists,
      albums: topAlbums,
      freshFinds: freshFinds,
      candidates: freshFinds ?? const [],
    );

    if (results.every((value) => value != null)) {
      _seeds[userKey] = _LbSeedCacheEntry(at, cacheKey, discovery);
      while (_seeds.length > 20) {
        _seeds.remove(_seeds.keys.first);
      }
    }

    return discovery;
  } finally {
    if (ownClient) httpClient.close();
  }
}
