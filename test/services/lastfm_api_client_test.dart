import 'dart:convert';

import 'package:flick/services/lastfm/lastfm_api_client.dart';
import 'package:flick/services/lastfm/lastfm_credentials.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

class _MemoryLastFmCredentials extends LastFmCredentials {
  _MemoryLastFmCredentials({this.apiKey = 'test-key', this.secret = 'test-sec'});

  final String? apiKey;
  final String? secret;

  @override
  Future<String?> getApiKey() async => apiKey;

  @override
  Future<String?> getSharedSecret() async => secret;
}

void main() {
  group('LastFmApiException.isProRequired', () {
    test('detects error code 33 regardless of message', () {
      const err = LastFmApiException(33, 'Access denied');
      expect(err.isProRequired, isTrue);
    });

    test('detects HTTP 403 mentioning Pro subscription', () {
      const err = LastFmApiException(
        403,
        'API key must have an active Pro subscription to call this method',
      );
      expect(err.isProRequired, isTrue);
    });

    test('returns false for unrelated Last.fm and HTTP errors', () {
      expect(const LastFmApiException(6, 'Track not found').isProRequired, isFalse);
      expect(const LastFmApiException(8, 'Operation failed').isProRequired, isFalse);
      expect(const LastFmApiException(403, 'HTTP 403: Forbidden').isProRequired, isFalse);
      expect(const LastFmApiException(500, 'HTTP 500: Internal Server Error').isProRequired, isFalse);
    });
  });

  group('LastFmApiClient', () {
    test('parses HTTP 403 JSON body with error 33 as Pro-required LastFmApiException', () async {
      final mockClient = MockClient((request) async {
        expect(request.method, 'GET');
        expect(request.url.queryParameters['method'], 'user.getTopTracks');
        return http.Response(
          jsonEncode({
            'error': 33,
            'message':
                'The owner of this API key must have an active Pro subscription to call this method',
          }),
          403,
          headers: {'content-type': 'application/json'},
        );
      });

      final client = LastFmApiClient(
        credentials: _MemoryLastFmCredentials(),
        httpClient: mockClient,
      );

      await expectLater(
        client.get({'method': 'user.getTopTracks', 'user': 'alice'}),
        throwsA(
          isA<LastFmApiException>()
              .having((e) => e.code, 'code', 33)
              .having((e) => e.isProRequired, 'isProRequired', isTrue),
        ),
      );
    });

    test('parses HTTP 200 JSON body with error 33 as Pro-required LastFmApiException', () async {
      final mockClient = MockClient((_) async {
        return http.Response(
          jsonEncode({
            'error': 33,
            'message': 'API key must have an active Pro subscription',
          }),
          200,
        );
      });

      final client = LastFmApiClient(
        credentials: _MemoryLastFmCredentials(),
        httpClient: mockClient,
      );

      await expectLater(
        client.get({'method': 'track.getSimilar'}),
        throwsA(
          isA<LastFmApiException>()
              .having((e) => e.code, 'code', 33)
              .having((e) => e.isProRequired, 'isProRequired', isTrue),
        ),
      );
    });

    test('preserves signed POST scrobbling and auth methods (exempt from Pro policy)', () async {
      final calls = <Map<String, String>>[];
      final mockClient = MockClient((request) async {
        expect(request.method, 'POST');
        final fields = request.bodyFields;
        calls.add(fields);
        expect(fields['api_key'], 'test-key');
        expect(fields['format'], 'json');
        expect(fields['api_sig'], isNotEmpty);

        return switch (fields['method']) {
          'auth.getToken' => http.Response(jsonEncode({'token': 'tok-123'}), 200),
          'auth.getSession' => http.Response(
              jsonEncode({
                'session': {'name': 'alice', 'key': 'sk-123'},
              }),
              200,
            ),
          'track.updateNowPlaying' => http.Response(
              jsonEncode({'nowplaying': {}}),
              200,
            ),
          'track.scrobble' => http.Response(
              jsonEncode({
                'scrobbles': {
                  '@attr': {'accepted': 1, 'ignored': 0},
                },
              }),
              200,
            ),
          _ => http.Response('unexpected', 400),
        };
      });

      final client = LastFmApiClient(
        credentials: _MemoryLastFmCredentials(),
        httpClient: mockClient,
      );

      final tokenRes = await client.post({'method': 'auth.getToken'});
      expect(tokenRes['token'], 'tok-123');

      final sessionRes = await client.post({
        'method': 'auth.getSession',
        'token': 'tok-123',
      });
      expect((sessionRes['session'] as Map)['key'], 'sk-123');

      final npRes = await client.post({
        'method': 'track.updateNowPlaying',
        'artist': 'Daft Punk',
        'track': 'One More Time',
        'sk': 'sk-123',
      });
      expect(npRes.containsKey('nowplaying'), isTrue);

      final scrobbleRes = await client.post({
        'method': 'track.scrobble',
        'artist': 'Daft Punk',
        'track': 'One More Time',
        'timestamp': '1700000000',
        'sk': 'sk-123',
      });
      expect(scrobbleRes.containsKey('scrobbles'), isTrue);
      expect(calls.map((c) => c['method']), [
        'auth.getToken',
        'auth.getSession',
        'track.updateNowPlaying',
        'track.scrobble',
      ]);
    });
  });
}
