import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:flick/models/song.dart';
import 'package:flick/features/discovery/lastfm_discovery.dart';
import 'package:flick/services/lastfm/lastfm_api_client.dart';
import 'package:flick/services/lastfm/lastfm_credentials.dart';
import 'package:flick/services/online_radio_recommendations.dart';

class _TestLastFmCredentials extends LastFmCredentials {
  @override
  Future<String?> getApiKey() async => 'test-key';

  @override
  Future<String?> getSharedSecret() async => 'test-sec';
}

Song sample(String title, String artist, {String id = 'local'}) => Song(
  id: id,
  title: title,
  artist: artist,
  duration: const Duration(minutes: 3),
  fileType: 'FLAC',
  filePath: '/music/song.flac',
);

LokalDiscoveryTrack candidate(String title, String artist) =>
    LokalDiscoveryTrack(title: title, artist: artist);

void main() {
  test('catalogue audio/video duplicates are one recommendation', () {
    final result = pickOnlineRadio(
      seed: sample('Seed', 'Artist'),
      existing: [sample('Already played', 'Other', id: 'played')],
      candidates: [
        candidate('Seed (Official Audio)', 'Artist'),
        candidate('Seed (Official Lyric Video)', 'Artist'),
        candidate('Seed (Official Visualizer)', 'Artist'),
        candidate('Already played', 'Other'),
        candidate('Fresh (Official Video)', 'New artist'),
        candidate('Fresh (Lyric Video)', 'New artist'),
        candidate('Fresh', 'New artist'),
        candidate('Fresh (Live)', 'New artist'),
      ],
    );
    expect(result.map((track) => track.title),
        ['Fresh (Official Video)', 'Fresh (Live)']);
  });

  test('other artists capped at two, seed artist capped at four', () {
    final result = pickOnlineRadio(
      seed: sample('Seed', 'Artist'),
      existing: const [],
      candidates: [
        for (var i = 0; i < 8; i++) candidate('Another $i', 'Artist'),
        for (var i = 0; i < 7; i++) candidate('Other $i', 'New artist'),
        candidate('Different', 'Third artist'),
      ],
      count: 20,
    );
    expect(result.where((track) => track.artist == 'Artist'), hasLength(4));
    expect(result.where((track) => track.artist == 'New artist'), hasLength(2));
    expect(result.last.artist, 'Third artist');
  });

  test('per-artist cap groups featured credits under the lead artist', () {
    final result = pickOnlineRadio(
      seed: sample('Seed', 'Seed Artist'),
      existing: const [],
      candidates: [
        candidate('One', 'Guest Artist'),
        candidate('Two', 'Guest Artist feat. Someone'),
        candidate('Three', 'Guest Artist, Another'),
        candidate('Four', 'Different Artist'),
      ],
      count: 10,
    );
    expect(result.map((track) => track.title), ['One', 'Two', 'Four']);
  });

  test('does not suggest the same recording from another provider', () {
    final result = pickOnlineRadio(
      seed: sample('Seed', 'Artist'),
      existing: [sample('Song', 'Artist 2', id: 'offline-file')],
      candidates: [
        candidate('Song (Official Audio)', 'Artist 2'),
        candidate('Song (Official Lyric Video)', 'Artist 2'),
        candidate('New', 'Artist 3'),
      ],
    );
    expect(result.single.title, 'New');
  });

  test('featured-artist credit spellings are one recording', () {
    // The seed is a local file credited to both artists; YouTube Music radio
    // returns the same song with the guest in the title instead.
    final result = pickOnlineRadio(
      seed: sample('Mr. Carter', 'Lil Wayne, JAŸ-Z'),
      existing: [sample('I Deserve', 'Smino, NOS.', id: 'queued')],
      candidates: [
        candidate('Mr. Carter (feat. JAŸ-Z)', 'Lil Wayne'),
        candidate('I Deserve (feat. NOS.)', 'Smino'),
        candidate('Shiva (with JID & EARTHGANG)', 'Spillage Village'),
        candidate('Shiva', 'Spillage Village, JID, EARTHGANG'),
        candidate('Next', 'Other'),
      ],
    );
    expect(result.map((track) => track.title),
        ['Shiva (with JID & EARTHGANG)', 'Next']);
  });

  test('live and remix versions stay distinct recordings', () {
    final result = pickOnlineRadio(
      seed: sample('Song', 'Artist'),
      existing: const [],
      candidates: [
        candidate('Song (feat. Guest)', 'Artist'),
        candidate('Song (Live)', 'Artist'),
        candidate('Song (Official Live Video)', 'Artist'),
        candidate('Song (Guest Remix)', 'Artist'),
      ],
    );
    expect(result.map((track) => track.title),
        ['Song (Live)', 'Song (Official Live Video)', 'Song (Guest Remix)']);
  });

  test('recommend uses ListenBrainz Radio when YouTube fails and token is configured', () async {
    final mock = MockClient((request) async {
      if (request.url.host == 'api.listenbrainz.org' &&
          request.url.path == '/1/explore/lb-radio') {
        expect(request.headers['Authorization'], 'Token lb-token');
        expect(request.url.queryParameters['mode'], 'easy');
        expect(request.url.queryParameters['prompt'], 'artist:(Daft Punk)');
        return http.Response(
          jsonEncode({
            'payload': {
              'jspf': {
                'playlist': {
                  'title': 'LB Radio',
                  'track': [
                    {'title': 'Digital Love', 'creator': 'Daft Punk'},
                    {'title': 'Music Sounds Better', 'creator': 'Stardust'},
                  ],
                },
              },
            },
          }),
          200,
        );
      }
      return http.Response('unavailable', 503);
    });

    final radio = OnlineRadioRecommendations(
      httpClient: mock,
      listenBrainzTokenLoader: () async => 'lb-token',
      youtubeSessionLoader: () async => null,
      lastFmClient: LastFmApiClient(
        credentials: _TestLastFmCredentials(),
        httpClient: mock,
      ),
      pendingSong: (t) => sample(t.title, t.artist, id: 'pending:${t.key}'),
    );

    final songs = await radio.recommend(
      sample('One More Time', 'Daft Punk'),
      count: 2,
    );
    expect(songs.map((s) => s.title), ['Digital Love', 'Music Sounds Better']);
  });

  test('recommend falls back to zero-auth Deezer related-artists + top-tracks without ListenBrainz or Last.fm', () async {
    final mock = MockClient((request) async {
      if (request.url.host == 'api.deezer.com') {
        if (request.url.path == '/search/artist') {
          return http.Response(
            jsonEncode({
              'data': [
                {'id': 27, 'name': 'Daft Punk'},
              ],
            }),
            200,
          );
        }
        if (request.url.path == '/artist/27/related') {
          return http.Response(
            jsonEncode({
              'data': [
                {'id': 42, 'name': 'Justice'},
              ],
            }),
            200,
          );
        }
        if (request.url.path == '/artist/27/top') {
          return http.Response(
            jsonEncode({
              'data': [
                {
                  'title': 'Aerodynamic',
                  'artist': {'name': 'Daft Punk'},
                  'album': {'title': 'Discovery', 'cover_medium': 'https://img/dp.jpg'},
                  'duration': 207,
                },
              ],
            }),
            200,
          );
        }
        if (request.url.path == '/artist/42/top') {
          return http.Response(
            jsonEncode({
              'data': [
                {
                  'title': 'D.A.N.C.E.',
                  'artist': {'name': 'Justice'},
                  'album': {'title': 'Cross', 'cover_medium': 'https://img/j.jpg'},
                  'duration': 242,
                },
              ],
            }),
            200,
          );
        }
      }
      return http.Response('unavailable', 503);
    });

    final radio = OnlineRadioRecommendations(
      httpClient: mock,
      listenBrainzTokenLoader: () async => null,
      youtubeSessionLoader: () async => null,
      lastFmClient: LastFmApiClient(
        credentials: _TestLastFmCredentials(),
        httpClient: mock,
      ),
      pendingSong: (t) => sample(t.title, t.artist, id: 'pending:${t.key}'),
    );

    final songs = await radio.recommend(
      sample('One More Time', 'Daft Punk'),
      count: 2,
    );
    expect(songs.map((s) => s.title), ['Aerodynamic', 'D.A.N.C.E.']);
  });

  test('recommendArtist gracefully skips Last.fm error 33 and returns Deezer tracks', () async {
    var lastFmTopTrackCalls = 0;
    final mock = MockClient((request) async {
      if (request.url.host == 'api.deezer.com') {
        if (request.url.path == '/search/artist') {
          return http.Response(
            jsonEncode({
              'data': [
                {'id': 99, 'name': 'Boards of Canada'},
              ],
            }),
            200,
          );
        }
        if (request.url.path == '/artist/99/related') {
          return http.Response(jsonEncode({'data': []}), 200);
        }
        if (request.url.path == '/artist/99/top') {
          return http.Response(
            jsonEncode({
              'data': [
                {
                  'title': 'Roygbiv',
                  'artist': {'name': 'Boards of Canada'},
                },
              ],
            }),
            200,
          );
        }
      }
      if (request.url.host == 'ws.audioscrobbler.com') {
        if (request.url.queryParameters['method'] == 'artist.getTopTracks') {
          lastFmTopTrackCalls++;
        }
        return http.Response(
          jsonEncode({
            'error': 33,
            'message': 'API key must have an active Pro subscription',
          }),
          403,
        );
      }
      return http.Response('unavailable', 503);
    });

    final radio = OnlineRadioRecommendations(
      httpClient: mock,
      listenBrainzTokenLoader: () async => null,
      youtubeSessionLoader: () async => null,
      lastFmClient: LastFmApiClient(
        credentials: _TestLastFmCredentials(),
        httpClient: mock,
      ),
      pendingSong: (t) => sample(t.title, t.artist, id: 'pending:${t.key}'),
    );

    final songs = await radio.recommendArtist('Boards of Canada', count: 5);
    expect(songs.map((s) => s.title), ['Roygbiv']);
    // After artist.getSimilar returned error 33, artist.getTopTracks is skipped.
    expect(lastFmTopTrackCalls, 0);
  });
}
