import 'dart:convert';

import 'package:http/http.dart' as http;

import '../features/discovery/lastfm_discovery.dart';
import '../features/discovery/listenbrainz_discovery.dart'
    show parseListenBrainzJspfTracks;
import '../features/discovery/recommendation_match.dart'
    show leadArtist, recommendationKey, titleKey;
import '../features/discovery/youtube_music_account.dart';
import '../features/discovery/youtube_music_store.dart';
import '../features/konnekted/konnekted_discovery.dart' show discoveryPendingSong;
import '../models/song.dart';
import 'lastfm/lastfm_api_client.dart';
import 'listenbrainz/listenbrainz_credentials.dart';

/// Online radio returns catalogue metadata; the normal QueuePreResolver
/// resolves actual audio as the tracks approach playback, never in bulk.
class OnlineRadioRecommendations {
  const OnlineRadioRecommendations({
    this.httpClient,
    this.listenBrainzTokenLoader,
    this.youtubeSessionLoader,
    this.lastFmClient,
    this.pendingSong = discoveryPendingSong,
  });

  final http.Client? httpClient;
  final Future<String?> Function()? listenBrainzTokenLoader;
  final Future<YoutubeMusicSession?> Function()? youtubeSessionLoader;
  final LastFmApiClient? lastFmClient;
  final Song Function(LokalDiscoveryTrack) pendingSong;

  static const _clientVersion = '1.20250901.03.00';
  static const _maxBatch = 20;
  static String? _liveVersion;
  static DateTime? _versionReadAt;

  /// YouTube retires old WEB_REMIX client versions. Use the live published
  /// version for anonymous requests, caching it to avoid a homepage lookup on
  /// every track change.
  Future<String> _guestVersion(http.Client client) async {
    final at = _versionReadAt;
    if (at != null && DateTime.now().difference(at) < const Duration(hours: 1)) {
      return _liveVersion ?? _clientVersion;
    }
    _versionReadAt = DateTime.now();
    try {
      final response = await client.get(
        Uri.parse('https://music.youtube.com/'),
        headers: const {'User-Agent': 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/142.0.0.0 Safari/537.36'},
      ).timeout(const Duration(seconds: 4));
      if (response.statusCode == 200) {
        _liveVersion = RegExp(r'"INNERTUBE_CLIENT_VERSION"\s*:\s*"([^"]+)"')
            .firstMatch(response.body)?.group(1) ?? _liveVersion;
      }
    } catch (_) {
      // A stale-but-known fallback is preferable to no radio at all.
    }
    return _liveVersion ?? _clientVersion;
  }

  static final _videoId = RegExp(r'^[A-Za-z0-9_-]{11}$');

  Future<String?> _readListenBrainzToken() async {
    try {
      final token = listenBrainzTokenLoader != null
          ? await listenBrainzTokenLoader!()
          : await ListenBrainzCredentials().getUserToken();
      final trimmed = token?.trim() ?? '';
      return trimmed.isEmpty ? null : trimmed;
    } catch (_) {
      return null;
    }
  }

  Future<YoutubeMusicSession?> _readYoutubeSession() async {
    try {
      return youtubeSessionLoader != null
          ? await youtubeSessionLoader!()
          : await YoutubeMusicSessionStore().read();
    } catch (_) {
      return null;
    }
  }

  /// Queries ListenBrainz Radio (`GET /1/explore/lb-radio?prompt=artist:(...)&mode=easy`)
  /// when the user has a ListenBrainz token configured.
  Future<List<LokalDiscoveryTrack>> _listenBrainzRadio(
    http.Client client,
    String artist,
  ) async {
    final token = await _readListenBrainzToken();
    if (token == null) return const [];
    final sanitized = leadArtist(artist)
        .replaceAll(RegExp(r'[():]'), ' ')
        .replaceAll(RegExp(r'\s+'), ' ')
        .trim();
    if (sanitized.isEmpty) return const [];
    try {
      final uri = Uri.https('api.listenbrainz.org', '/1/explore/lb-radio', {
        'prompt': 'artist:($sanitized)',
        'mode': 'easy',
      });
      final response = await client
          .get(
            uri,
            headers: {
              'Accept': 'application/json',
              'Authorization': 'Token $token',
              'User-Agent': 'Lokal/1.0 (https://lokal-music.github.io)',
            },
          )
          .timeout(const Duration(seconds: 7));
      if (response.statusCode != 200) return const [];
      final decoded = jsonDecode(response.body);
      if (decoded is! Map<String, dynamic>) return const [];
      final payload = decoded['payload'];
      final jspf = payload is Map ? payload['jspf'] : null;
      final playlist = jspf is Map ? jspf['playlist'] : null;
      if (playlist is! Map<String, dynamic>) return const [];
      return parseListenBrainzJspfTracks(
        playlist,
        reason: 'ListenBrainz Radio',
      );
    } catch (_) {
      return const [];
    }
  }

  /// Free zero-auth Deezer related-artists + top-tracks fallback:
  /// `/search/artist` -> `/artist/{id}/related` -> `/artist/{id}/top`.
  Future<List<LokalDiscoveryTrack>> _deezerRelatedRadio(
    http.Client client,
    String artist, {
    bool includeSeedArtist = true,
  }) async {
    final query = leadArtist(artist).trim();
    if (query.isEmpty) return const [];
    try {
      final searchRes = await client
          .get(
            Uri.https('api.deezer.com', '/search/artist', {
              'q': query,
              'limit': '5',
            }),
          )
          .timeout(const Duration(seconds: 6));
      if (searchRes.statusCode != 200) return const [];
      final searchJson = jsonDecode(searchRes.body);
      final searchData = searchJson is Map ? searchJson['data'] : null;
      if (searchData is! List || searchData.isEmpty) return const [];

      final targetKey = recommendationKey(query);
      Map<dynamic, dynamic>? matchedArtist;
      for (final entry in searchData) {
        if (entry is! Map) continue;
        final name = (entry['name'] ?? '').toString();
        if (recommendationKey(name) == targetKey) {
          matchedArtist = entry;
          break;
        }
      }
      matchedArtist ??= searchData.first is Map ? searchData.first as Map : null;
      final seedArtistId = matchedArtist?['id']?.toString();
      if (seedArtistId == null || seedArtistId.isEmpty) return const [];

      final artistIds = <String>[if (includeSeedArtist) seedArtistId];
      try {
        final relatedRes = await client
            .get(
              Uri.https('api.deezer.com', '/artist/$seedArtistId/related', {
                'limit': '6',
              }),
            )
            .timeout(const Duration(seconds: 6));
        if (relatedRes.statusCode == 200) {
          final relJson = jsonDecode(relatedRes.body);
          final relData = relJson is Map ? relJson['data'] : null;
          if (relData is List) {
            for (final entry in relData) {
              if (entry is! Map) continue;
              final id = entry['id']?.toString() ?? '';
              if (id.isNotEmpty && !artistIds.contains(id)) {
                artistIds.add(id);
              }
              if (artistIds.length >= 5) break;
            }
          }
        }
      } catch (_) {
        // Seed artist top tracks still work even if /related fails.
      }
      if (artistIds.isEmpty) artistIds.add(seedArtistId);

      final groups = await Future.wait(
        artistIds.map((id) async {
          try {
            final topRes = await client
                .get(
                  Uri.https('api.deezer.com', '/artist/$id/top', {
                    'limit': '10',
                  }),
                )
                .timeout(const Duration(seconds: 6));
            if (topRes.statusCode != 200) return const <LokalDiscoveryTrack>[];
            final topJson = jsonDecode(topRes.body);
            final topData = topJson is Map ? topJson['data'] : null;
            if (topData is! List) return const <LokalDiscoveryTrack>[];
            return [
              for (final entry in topData)
                if (entry is Map &&
                    (entry['title'] ?? '').toString().trim().isNotEmpty)
                  LokalDiscoveryTrack(
                    title: (entry['title'] ?? '').toString().trim(),
                    artist: _deezerArtist(entry['artist']),
                    album: _deezerAlbum(entry['album']),
                    artworkUrl: _deezerArtwork(entry['album']),
                    url: (entry['link'] ?? '').toString(),
                    duration: entry['duration'] is num &&
                            (entry['duration'] as num) > 0
                        ? Duration(seconds: (entry['duration'] as num).toInt())
                        : null,
                  ),
            ];
          } catch (_) {
            return const <LokalDiscoveryTrack>[];
          }
        }),
      );

      final interleaved = <LokalDiscoveryTrack>[];
      for (var i = 0; i < 10; i++) {
        for (final group in groups) {
          if (i < group.length) interleaved.add(group[i]);
        }
      }
      return interleaved;
    } catch (_) {
      return const [];
    }
  }

  /// Song radio / Flow:
  /// YouTube Music `RDAMVM<videoId>` -> ListenBrainz Radio (if token available)
  /// -> Deezer related-artist top tracks -> optional Last.fm `track.getSimilar`
  /// (silently skipped on Pro-required error 33 or missing key).
  Future<List<Song>> recommend(
    Song seed, {
    int count = 10,
    Iterable<Song> existing = const [],
  }) async {
    if (count <= 0 || seed.artist.trim().isEmpty || seed.title.trim().isEmpty) {
      return const [];
    }
    final ownClient = httpClient == null;
    final transport = httpClient ?? http.Client();
    try {
      final session = await _readYoutubeSession();
      final candidates = <LokalDiscoveryTrack>[];
      try {
        final videoId = _seedId(seed) ??
            await _searchSeed(transport, session, seed);
        if (videoId != null) {
          if (session != null && session.signedIn) {
            candidates.addAll(await YoutubeMusicAccount(transport, session)
                .playlist('RDAMVM$videoId')
                .timeout(const Duration(seconds: 9)));
          } else {
            final root = await _guestRequest(transport, 'next', {
              'playlistId': 'RDAMVM$videoId',
              'isAudioOnly': true,
              'enablePersistentPlaylistPanel': true,
              'tunerSettingValue': 'AUTOMIX_SETTING_NORMAL',
            });
            candidates.addAll(parseYoutubeMusicTracks(root, limit: 75));
          }
        }
      } catch (_) {
        // Radio can fail transiently; continue to free fallbacks below.
      }

      if (candidates.length < count) {
        candidates.addAll(await _listenBrainzRadio(transport, seed.artist));
      }

      if (candidates.length < count) {
        candidates.addAll(await _deezerRelatedRadio(transport, seed.artist));
      }

      if (candidates.length < count) {
        try {
          final lfm = lastFmClient ?? LastFmApiClient(httpClient: transport);
          final response = await lfm.get({
            'method': 'track.getSimilar',
            'artist': seed.artist,
            'track': seed.title,
            'autocorrect': '1',
            'limit': '50',
          }).timeout(const Duration(seconds: 6));
          final tracks = (response['similartracks'] as Map?)?['track'];
          if (tracks is List) {
            candidates.addAll([
              for (final entry in tracks)
                if (entry is Map)
                  LokalDiscoveryTrack(
                    title: (entry['name'] ?? '').toString(),
                    artist: _lastFmArtist(entry['artist']),
                  ),
            ]);
          }
        } on LastFmApiException catch (error) {
          if (error.isProRequired) {
            // Silently skip Last.fm on Dec 2026 Pro-required error 33.
          }
        } catch (_) {
          // Last.fm is optional.
        }
      }

      final chosen = pickOnlineRadio(
        seed: seed,
        existing: existing,
        candidates: candidates,
        count: count.clamp(0, _maxBatch),
      );
      return [
        for (final item in chosen)
          pendingSong(item).copyWith(
            remoteId: item.videoId == null ? null : 'yt:${item.videoId}',
          ),
      ];
    } finally {
      if (ownClient) transport.close();
    }
  }

  /// Artist radio:
  /// ListenBrainz Radio (if token available) -> Deezer related artists + top
  /// tracks -> YouTube Music search -> optional Last.fm `artist.getSimilar` +
  /// `artist.getTopTracks` (silently skipped on Pro-required error 33 or
  /// missing key).
  /// Return the same pending songs as song radio, so normal playback sources
  /// and per-provider quality settings resolve the audio on demand.
  Future<List<Song>> recommendArtist(
    String artist, {
    int count = 12,
    Iterable<Song> existing = const [],
  }) async {
    if (artist.trim().isEmpty || count <= 0) return const [];
    final candidates = <LokalDiscoveryTrack>[];
    final ownClient = httpClient == null;
    final client = httpClient ?? http.Client();
    try {
      // 1. ListenBrainz Radio (when a ListenBrainz token is configured).
      candidates.addAll(await _listenBrainzRadio(client, artist));

      // 2. Free zero-auth Deezer related artists + top tracks.
      if (candidates.length < count) {
        candidates.addAll(await _deezerRelatedRadio(client, artist));
      }

      // 3. YouTube Music search fallback.
      if (candidates.length < count) {
        try {
          final session = await _readYoutubeSession();
          final Object? root = session != null && session.signedIn
              ? await YoutubeMusicAccount(client, session)
                  .request('search', {'query': artist})
                  .timeout(const Duration(seconds: 7))
              : await _guestRequest(client, 'search', {'query': artist});
          final requested = recommendationKey(leadArtist(artist));
          candidates.addAll(parseYoutubeMusicTracks(root, limit: 50).where(
            (track) => recommendationKey(leadArtist(track.artist)) == requested,
          ));
        } catch (_) {
          // Keep suggestions gathered from earlier sources.
        }
      }

      // 4. Optional Last.fm similar-artist/top-track fallback (silently skipped
      // when Pro-required error 33 or unconfigured).
      if (candidates.length < count) {
        final lfm = lastFmClient ?? LastFmApiClient(httpClient: client);
        final artists = <String>[artist];
        var lastFmProBlocked = false;
        try {
          final response = await lfm.get({
            'method': 'artist.getSimilar',
            'artist': artist,
            'autocorrect': '1',
            'limit': '8',
          }).timeout(const Duration(seconds: 6));
          final related = (response['similarartists'] as Map?)?['artist'];
          if (related is List) {
            for (final entry in related) {
              if (entry is! Map) continue;
              final name = (entry['name'] ?? '').toString().trim();
              if (name.isNotEmpty && !artists.contains(name)) artists.add(name);
              if (artists.length >= 6) break;
            }
          }
        } on LastFmApiException catch (error) {
          if (error.isProRequired) lastFmProBlocked = true;
        } catch (_) {
          // Similar artists are optional.
        }

        if (!lastFmProBlocked) {
          final groups = await Future.wait(artists.map((name) async {
            try {
              final response = await lfm.get({
                'method': 'artist.getTopTracks',
                'artist': name,
                'autocorrect': '1',
                'limit': '12',
              }).timeout(const Duration(seconds: 6));
              final tracks = (response['toptracks'] as Map?)?['track'];
              if (tracks is! List) return <LokalDiscoveryTrack>[];
              return [
                for (final entry in tracks)
                  if (entry is Map &&
                      (entry['name'] ?? '').toString().isNotEmpty)
                    LokalDiscoveryTrack(
                      title: (entry['name'] ?? '').toString(),
                      artist: _lastFmArtist(entry['artist']).isEmpty
                          ? name
                          : _lastFmArtist(entry['artist']),
                    ),
              ];
            } on LastFmApiException catch (_) {
              return <LokalDiscoveryTrack>[];
            } catch (_) {
              return <LokalDiscoveryTrack>[];
            }
          }));
          for (var i = 0; i < 12; i++) {
            for (final group in groups) {
              if (i < group.length) candidates.add(group[i]);
            }
          }
        }
      }

      final chosen = pickOnlineRadio(
        seed: Song(
          id: 'radio:artist',
          artist: artist,
          title: 'Radio',
          duration: Duration.zero,
          fileType: 'Unknown',
        ),
        existing: existing,
        candidates: candidates,
        count: count.clamp(0, _maxBatch),
      );
      return [
        for (final track in chosen)
          pendingSong(track).copyWith(
            remoteId: track.videoId == null ? null : 'yt:${track.videoId}',
          ),
      ];
    } finally {
      if (ownClient) client.close();
    }
  }

  String? _seedId(Song seed) {
    for (final raw in [seed.remoteId, seed.id]) {
      if (raw == null) continue;
      final suffix = raw.split(':').last;
      if (_videoId.hasMatch(suffix)) return suffix;
    }
    return null;
  }

  Future<String?> _searchSeed(
    http.Client client,
    YoutubeMusicSession? session,
    Song seed,
  ) async {
    final query = seed.artist + ' ' + seed.title;
    final Object? root = session != null && session.signedIn
        ? await YoutubeMusicAccount(client, session)
            .request('search', {'query': query})
            .timeout(const Duration(seconds: 7))
        : await _guestRequest(client, 'search', {'query': query});
    final candidates = parseYoutubeMusicTracks(root, limit: 20);
    final target = radioRecordingKey(seed.artist, seed.title);
    for (final track in candidates) {
      if (radioRecordingKey(track.artist, track.title) == target &&
          track.videoId != null) return track.videoId;
    }
    return null; // Never seed an unrelated artist via a fuzzy text match.
  }

  Future<Map<String, dynamic>> _guestRequest(
    http.Client client,
    String endpoint,
    Map<String, Object?> body,
  ) async {
    final version = await _guestVersion(client);
    final response = await client.post(
      Uri.https('music.youtube.com', '/youtubei/v1/$endpoint', {
        'prettyPrint': 'false',
      }),
      headers: {
        'Content-Type': 'application/json',
        'Origin': 'https://music.youtube.com',
        'Referer': 'https://music.youtube.com/',
        'X-YouTube-Client-Name': '67',
        'X-YouTube-Client-Version': version,
      },
      body: jsonEncode({
        'context': {
          'client': {
            'clientName': 'WEB_REMIX',
            'clientVersion': version,
            'hl': 'en',
            'gl': 'US',
          },
        },
        ...body,
      }),
    ).timeout(const Duration(seconds: 7));
    if (response.statusCode != 200) {
      throw StateError('YouTube Music radio HTTP ' + response.statusCode.toString());
    }
    final root = jsonDecode(response.body);
    if (root is! Map<String, dynamic>) {
      throw const FormatException('Invalid YouTube Music radio response');
    }
    return root;
  }
}

String _lastFmArtist(Object? value) {
  if (value is String) return value;
  if (value is Map) return (value['name'] ?? '').toString();
  return '';
}

String _deezerArtist(Object? value) {
  if (value is String) return value.trim();
  if (value is Map) return (value['name'] ?? '').toString().trim();
  return '';
}

String _deezerAlbum(Object? value) {
  if (value is Map) return (value['title'] ?? '').toString().trim();
  return '';
}

String _deezerArtwork(Object? value) {
  if (value is Map) {
    final url =
        (value['cover_medium'] ?? value['cover_big'] ?? value['cover'] ?? '')
            .toString()
            .trim();
    return url;
  }
  return '';
}

/// The same recording has different local/YouTube IDs. Preserve live and
/// remix variants but collapse official-video and catalogue-audio duplicates,
/// and credit spellings: a local "Lil Wayne, JAY-Z" / "Mr. Carter" and the
/// catalogue's "Lil Wayne" / "Mr. Carter (feat. JAY-Z)" are one recording.
/// Uses the library's own identity (`leadArtist` + `titleKey`).
String radioRecordingKey(String artist, String title) =>
    '${recommendationKey(leadArtist(artist))}\u001f${titleKey(title)}';

/// Bounded, de-duplicated online suggestions with per-artist diversity caps.
List<LokalDiscoveryTrack> pickOnlineRadio({
  required Song seed,
  required Iterable<Song> existing,
  required Iterable<LokalDiscoveryTrack> candidates,
  int count = 10,
}) {
  if (count <= 0) return const [];
  final seen = <String>{
    radioRecordingKey(seed.artist, seed.title),
    for (final song in existing) radioRecordingKey(song.artist, song.title),
  };
  final perArtist = <String, int>{};
  final result = <LokalDiscoveryTrack>[];
  final seedArtist = recommendationKey(leadArtist(seed.artist));
  for (final track in candidates) {
    if (result.length >= count) break;
    if (track.title.trim().isEmpty || track.artist.trim().isEmpty ||
        track.artist == 'Unknown Artist') continue;
    final recording = radioRecordingKey(track.artist, track.title);
    if (!seen.add(recording)) continue;
    final artist = recommendationKey(leadArtist(track.artist));
    final cap = artist == seedArtist ? 4 : 2;
    if ((perArtist[artist] ?? 0) >= cap) continue;
    perArtist[artist] = (perArtist[artist] ?? 0) + 1;
    result.add(track);
  }
  return List.unmodifiable(result);
}
