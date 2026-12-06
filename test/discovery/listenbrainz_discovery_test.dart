import 'dart:convert';

import 'package:flick/features/discovery/lastfm_discovery.dart';
import 'package:flick/features/discovery/listenbrainz_discovery.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

final _now = DateTime.utc(2026, 12, 6, 12);
int get _nowSeconds => _now.millisecondsSinceEpoch ~/ 1000;

Map<String, dynamic> _createdForEntry(
  String mbid,
  String title,
  String sourcePatch,
) => {
  'playlist': {
    'identifier': 'https://listenbrainz.org/playlist/$mbid',
    'title': title,
    'creator': 'listenbrainz',
    'extension': {
      'https://musicbrainz.org/doc/jspf#playlist': {
        'additional_metadata': {
          'algorithm_metadata': {'source_patch': sourcePatch},
        },
      },
    },
  },
};

Map<String, dynamic> _jspfTrack(
  String artist,
  String title, {
  String album = 'Album',
  String? caaReleaseMbid,
  int durationMs = 210000,
}) => {
  'title': title,
  'creator': artist,
  'album': album,
  'duration': durationMs,
  'identifier': ['https://musicbrainz.org/recording/rec-$title'],
  if (caaReleaseMbid != null)
    'extension': {
      'https://musicbrainz.org/doc/jspf#track': {
        'additional_metadata': {'caa_release_mbid': caaReleaseMbid},
      },
    },
};

void main() {
  setUp(forgetListenBrainzSeeds);

  test(
    'loads Daily/Weekly playlists (prioritized), CF recs + metadata, recent listens, and stats with Cover Art Archive artwork',
    () async {
      final seenAuth = <String?>[];
      final mockClient = MockClient((request) async {
        seenAuth.add(request.headers['Authorization']);
        final path = request.url.path;

        if (path == '/1/user/alice/playlists/createdfor') {
          return http.Response(
            jsonEncode({
              'playlists': [
                _createdForEntry('pl-other', 'Top Discoveries', 'top-discoveries-for-year'),
                _createdForEntry('pl-explore', 'Weekly Exploration for alice', 'weekly-exploration'),
                _createdForEntry('pl-weekly', 'Weekly Jams for alice', 'weekly-jams'),
                _createdForEntry('pl-daily', 'Daily Jams for alice', 'daily-jams'),
              ],
            }),
            200,
          );
        }
        if (path == '/1/playlist/pl-daily') {
          return http.Response(
            jsonEncode({
              'playlist': {
                'title': 'Daily Jams for alice',
                'track': [
                  _jspfTrack(
                    'Boards of Canada',
                    'Roygbiv',
                    album: 'Music Has the Right to Children',
                    caaReleaseMbid: 'caa-daily-1',
                  ),
                ],
              },
            }),
            200,
          );
        }
        if (path == '/1/playlist/pl-weekly') {
          return http.Response(
            jsonEncode({
              'playlist': {
                'title': 'Weekly Jams for alice',
                'track': [
                  _jspfTrack('Four Tet', 'Two Thousand and Seventeen'),
                ],
              },
            }),
            200,
          );
        }
        if (path == '/1/playlist/pl-explore') {
          return http.Response(
            jsonEncode({
              'playlist': {
                'title': 'Weekly Exploration for alice',
                'track': [
                  _jspfTrack('Burial', 'Archangel', caaReleaseMbid: 'caa-exp-1'),
                ],
              },
            }),
            200,
          );
        }
        if (path == '/1/playlist/pl-other') {
          return http.Response(
            jsonEncode({
              'playlist': {'title': 'Top Discoveries', 'track': []},
            }),
            200,
          );
        }
        if (path == '/1/cf/recommendation/user/alice/recording') {
          return http.Response(
            jsonEncode({
              'payload': {
                'mbids': [
                  {'recording_mbid': 'rec-1', 'score': 0.99},
                  {'recording_mbid': 'rec-2', 'score': 0.91},
                ],
              },
            }),
            200,
          );
        }
        if (path == '/1/metadata/recording/') {
          expect(request.url.queryParameters['recording_mbids'], 'rec-1,rec-2');
          expect(request.url.queryParameters['inc'], 'artist release');
          return http.Response(
            jsonEncode({
              'rec-1': {
                'recording': {'name': 'Windowlicker', 'length': 367000},
                'artist': {'name': 'Aphex Twin'},
                'release': {
                  'name': 'Windowlicker',
                  'caa_release_mbid': 'caa-aphex',
                },
              },
              'rec-2': {
                // Already heard in recent listens -> filtered out of Fresh Finds.
                'recording': {'name': 'Heard Song', 'length': 180000},
                'artist': {'name': 'Recent Artist'},
                'release': {'name': 'Recent Album'},
              },
            }),
            200,
          );
        }
        if (path == '/1/user/alice/listens') {
          return http.Response(
            jsonEncode({
              'payload': {
                'listens': [
                  {
                    'listened_at': _nowSeconds - 3600,
                    'track_metadata': {
                      'track_name': 'Heard Song',
                      'artist_name': 'Recent Artist',
                      'release_name': 'Recent Album',
                    },
                  },
                  {
                    'listened_at': _nowSeconds - 7200,
                    'track_metadata': {
                      'track_name': 'Heard Song',
                      'artist_name': 'Recent Artist',
                      'release_name': 'Recent Album',
                    },
                  },
                ],
              },
            }),
            200,
          );
        }
        if (path == '/1/stats/user/alice/artists') {
          if (request.url.queryParameters['range'] == 'month') {
            return http.Response('', 204);
          }
          expect(request.url.queryParameters['range'], 'quarter');
          return http.Response(
            jsonEncode({
              'payload': {
                'artists': [
                  {
                    'artist_name': 'Aphex Twin',
                    'listen_count': 42,
                    'artist_mbids': ['artist-mbid-1'],
                  },
                ],
              },
            }),
            200,
          );
        }
        if (path == '/1/stats/user/alice/releases') {
          if (request.url.queryParameters['range'] != 'all_time') {
            return http.Response('', 204);
          }
          return http.Response(
            jsonEncode({
              'payload': {
                'releases': [
                  {
                    'release_name': 'Selected Ambient Works 85-92',
                    'artist_name': 'Aphex Twin',
                    'listen_count': 28,
                    'caa_release_mbid': 'caa-saw',
                    'release_mbid': 'rel-saw',
                  },
                ],
              },
            }),
            200,
          );
        }
        return http.Response('not found: $path', 404);
      });

      final result = await loadListenBrainzDiscovery(
        username: 'alice',
        token: 'lb-secret-token',
        client: mockClient,
        now: _now,
      );

      expect(seenAuth, everyElement('Token lb-secret-token'));
      expect(result.account, 'alice');

      // Playlists prioritized: Daily Jams -> Weekly Jams -> Weekly Exploration -> Top Discoveries
      expect(
        result.mixes!.map((m) => m.id),
        ['pl-daily', 'pl-weekly', 'pl-explore', 'pl-other'],
      );
      expect(
        result.mixes!.first.artworkUrl,
        'https://coverartarchive.org/release/caa-daily-1/front-250',
      );
      expect(result.mixes!.first.tracks.single.title, 'Roygbiv');

      // Fresh Finds has CF rec + blended Weekly Exploration & Daily Jams, excluding heard track.
      final freshTitles = result.freshFinds!.map((t) => t.title).toList();
      expect(freshTitles, contains('Windowlicker'));
      expect(freshTitles, contains('Archangel'));
      expect(freshTitles, contains('Roygbiv'));
      expect(freshTitles, isNot(contains('Heard Song')));
      expect(
        result.freshFinds!.first.artworkUrl,
        'https://coverartarchive.org/release/caa-aphex/front-250',
      );

      // History & Quick Picks
      expect(result.history, hasLength(2));
      expect(result.quickPicks!.single.title, 'Heard Song');
      expect(result.quickPicks!.single.scrobbleCount, 2);

      // Stats with 204 fallback (quarter for artists, all_time for releases)
      expect(result.artists!.single.name, 'Aphex Twin');
      expect(result.albums!.single.title, 'Selected Ambient Works 85-92');
      expect(
        result.albums!.single.artworkUrl,
        'https://coverartarchive.org/release/caa-saw/front-250',
      );
      expect(result.warnings, isEmpty);
    },
  );

  test('partial failure keeps working shelves and nulls failed shelf', () async {
    final mockClient = MockClient((request) async {
      final path = request.url.path;
      if (path == '/1/user/alice/playlists/createdfor') {
        return http.Response('Server error', 500);
      }
      if (path == '/1/cf/recommendation/user/alice/recording') {
        return http.Response('', 204);
      }
      if (path == '/1/user/alice/listens') {
        return http.Response(jsonEncode({'payload': {'listens': []}}), 200);
      }
      if (path == '/1/stats/user/alice/artists') {
        return http.Response(
          jsonEncode({
            'payload': {
              'artists': [
                {'artist_name': 'Caribou', 'listen_count': 10},
              ],
            },
          }),
          200,
        );
      }
      if (path == '/1/stats/user/alice/releases') {
        return http.Response('', 204);
      }
      return http.Response('', 404);
    });

    final result = await loadListenBrainzDiscovery(
      username: 'alice',
      client: mockClient,
      now: _now,
    );
    expect(result.mixes, isNull);
    expect(result.artists!.single.name, 'Caribou');
    expect(result.warnings, isNotEmpty);

    final previous = const LokalDiscovery(
      account: 'alice',
      page: 0,
      mixes: [LokalDiscoveryMix(id: 'kept', title: 'Daily Jams')],
    );
    expect(result.keeping(previous).mixes!.single.id, 'kept');
  });

  test('total failure or empty username throws LokalDiscoveryFailure', () async {
    final mockClient = MockClient((_) async => http.Response('down', 503));
    await expectLater(
      loadListenBrainzDiscovery(username: 'alice', client: mockClient, now: _now),
      throwsA(isA<LokalDiscoveryFailure>()),
    );
    await expectLater(
      loadListenBrainzDiscovery(username: '   ', client: mockClient, now: _now),
      throwsA(isA<LokalDiscoveryFailure>()),
    );
  });

  test('caches discovery for 5 minutes and bypasses on force or expiry', () async {
    var requests = 0;
    final mockClient = MockClient((request) async {
      requests++;
      final path = request.url.path;
      if (path == '/1/user/alice/playlists/createdfor') {
        return http.Response(jsonEncode({'playlists': []}), 200);
      }
      if (path == '/1/cf/recommendation/user/alice/recording') {
        return http.Response('', 204);
      }
      if (path == '/1/user/alice/listens') {
        return http.Response(jsonEncode({'payload': {'listens': []}}), 200);
      }
      if (path.startsWith('/1/stats/user/alice/')) {
        return http.Response(
          jsonEncode({
            'payload': {
              'artists': [
                {'artist_name': 'A', 'listen_count': 1},
              ],
              'releases': [
                {
                  'release_name': 'R',
                  'artist_name': 'A',
                  'listen_count': 1,
                },
              ],
            },
          }),
          200,
        );
      }
      return http.Response('', 404);
    });

    await loadListenBrainzDiscovery(username: 'alice', client: mockClient, now: _now);
    final initialRequests = requests;
    expect(initialRequests, greaterThan(0));

    // Within 5 minutes: served from in-memory cache.
    await loadListenBrainzDiscovery(
      username: 'alice',
      client: mockClient,
      now: _now.add(const Duration(minutes: 2)),
    );
    expect(requests, initialRequests);

    // Force refresh bypasses cache.
    await loadListenBrainzDiscovery(
      username: 'alice',
      client: mockClient,
      force: true,
      now: _now.add(const Duration(minutes: 2)),
    );
    expect(requests, greaterThan(initialRequests));

    // After 5 minutes: cache expired.
    final afterForce = requests;
    await loadListenBrainzDiscovery(
      username: 'alice',
      client: mockClient,
      now: _now.add(const Duration(minutes: 8)),
    );
    expect(requests, greaterThan(afterForce));
  });
}
