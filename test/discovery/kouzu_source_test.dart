import 'dart:convert';
import 'dart:typed_data';

import 'package:flick/features/discovery/discovery_http.dart';
import 'package:flick/features/discovery/discovery_models.dart';
import 'package:flick/features/discovery/discovery_progressive_streams.dart';
import 'package:flick/features/discovery/kouzu_source.dart';
import 'package:flick/features/konnekted/konnekted_discovery.dart';
import 'package:flick/providers/opt_in_source_provider.dart';
import 'package:flick/widgets/lokal/lokal_quality.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';

Uint8List _flacHeader({
  int sampleRate = 44100,
  int channels = 2,
  int bitDepth = 16,
}) {
  final bytes = Uint8List(42);
  bytes[0] = 0x66; // f
  bytes[1] = 0x4C; // L
  bytes[2] = 0x61; // a
  bytes[3] = 0x43; // C
  bytes[4] = 0x80; // last block + STREAMINFO
  bytes[7] = 34; // length
  final sr = sampleRate & 0xFFFFF;
  final ch = (channels - 1) & 0x7;
  final bps = (bitDepth - 1) & 0x1F;
  bytes[18] = (sr >> 12) & 0xFF;
  bytes[19] = (sr >> 4) & 0xFF;
  bytes[20] = ((sr & 0x0F) << 4) | (ch << 1) | ((bps >> 4) & 0x01);
  bytes[21] = (bps & 0x0F) << 4;
  return bytes;
}

void main() {
  test('KouzuSource validates IDs, normalizes API keys, and parses FLAC STREAMINFO', () {
    expect(
      KouzuSource.streamUri('R-hYM3BqTbA').toString(),
      'https://data.kouzu.in/api/v1/stream/lossless?id=R-hYM3BqTbA',
    );
    expect(
      () => KouzuSource.streamUri('bad'),
      throwsA(isA<DiscoveryException>()),
    );
    expect(
      KouzuSource.normalizeApiKey('  Bearer muzo_live_abc123  '),
      'muzo_live_abc123',
    );
    expect(KouzuSource.normalizeApiKey('has space'), '');

    final cd = KouzuSource.parseFlacStreamInfo(
      _flacHeader(sampleRate: 44100, channels: 2, bitDepth: 16),
    );
    expect(cd, isNotNull);
    expect(cd!.sampleRate, 44100);
    expect(cd.bitDepth, 16);
    expect(cd.channels, 2);

    final hiRes = KouzuSource.parseFlacStreamInfo(
      _flacHeader(sampleRate: 96000, channels: 2, bitDepth: 24),
    );
    expect(hiRes, isNotNull);
    expect(hiRes!.sampleRate, 96000);
    expect(hiRes.bitDepth, 24);

    expect(
      KouzuSource.parseFlacStreamInfo(Uint8List.fromList(utf8.encode('not-flac-header-bytes-000000'))),
      isNull,
    );
  });

  test('KouzuSource.resolve fetches lossless FLAC, measures STREAMINFO, and carries auth headers', () async {
    addTearDown(DiscoveryProgressiveStreams.instance.clear);
    final flacHeader = _flacHeader(sampleRate: 44100, channels: 2, bitDepth: 16);
    final client = MockClient((request) async {
      if (request.url.host == 'data.kouzu.in' &&
          request.url.path == '/api/v1/stream') {
        expect(request.headers['X-API-Key'], 'muzo_live_test_key');
        expect(request.url.queryParameters['id'], 'R-hYM3BqTbA');
        return http.Response(
          jsonEncode({
            'id': 'R-hYM3BqTbA',
            'available': {'lossless': true, 'm4a': true},
            'losslessUrl':
                'https://mirror1.workers.dev/muzo/cnd/flac/lossless/R-hYM3BqTbA?exp=4102444800&sig=abc',
            'losslessUrls': [
              'https://mirror1.workers.dev/muzo/cnd/flac/lossless/R-hYM3BqTbA?exp=4102444800&sig=abc',
              'https://mirror2.workers.dev/muzo/cnd/flac/lossless/R-hYM3BqTbA?exp=4102444800&sig=abc',
            ],
            'm4aUrl':
                'https://mirror1.workers.dev/muzo/cnd/m4a/stream/R-hYM3BqTbA?exp=4102444800&sig=def',
          }),
          200,
        );
      }
      if (request.url.host == 'mirror1.workers.dev' &&
          request.headers['Range'] == 'bytes=0-63') {
        return http.Response('mirror down', 502);
      }
      if (request.url.host == 'mirror2.workers.dev' &&
          request.headers['Range'] == 'bytes=0-63') {
        expect(request.headers['Authorization'], 'Bearer muzo_live_test_key');
        return http.Response.bytes(flacHeader, 206);
      }
      return http.Response('{}', 404);
    });
    addTearDown(client.close);

    const track = DiscoveryTrack(
      id: 'R-hYM3BqTbA',
      title: 'Self Aware',
      artist: 'Temper City',
      source: DiscoverySource.kouzu,
      sourceName: 'Kouzu',
      catalogueQuality: 'LOSSLESS',
      catalogueCodec: 'FLAC',
    );
    final audio = await KouzuSource.resolve(
      DiscoveryHttp(client),
      track,
      apiKey: 'muzo_live_test_key',
    );
    expect(audio.url.host, 'mirror2.workers.dev');
    expect(audio.codec, 'FLAC');
    expect(audio.bitDepth, 16);
    expect(audio.sampleRate, 44100);
    expect(audio.headers['Authorization'], 'Bearer muzo_live_test_key');

    final song = progressiveAddonSong(track, audio);
    expect(song.fileType, 'FLAC');
    expect(song.bitDepth, 16);
    expect(song.sampleRate, 44100);
    expect(LokalQualityTier.of(song), LokalQualityTier.lossless);
    expect(lokalSongResolutionLabel(song), 'FLAC · 16-bit / 44.1 kHz');

    final resolved = DiscoveryProgressiveStreams.instance.resolveRequest(
      song.filePath,
    );
    expect(resolved, isNotNull);
    expect(resolved!.url.host, 'mirror2.workers.dev');
    expect(resolved.headers['Authorization'], 'Bearer muzo_live_test_key');
  });

  test('KouzuSource.resolve supports Eco Data Mode 320 kbps M4A and enforces API key', () async {
    final client = MockClient((request) async {
      if (request.url.path == '/api/v1/stream') {
        return http.Response(
          jsonEncode({
            'id': 'R-hYM3BqTbA',
            'available': {'lossless': true, 'm4a': true},
            'losslessUrl':
                'https://mirror1.workers.dev/muzo/cnd/flac/lossless/R-hYM3BqTbA',
            'm4aUrl':
                'https://mirror1.workers.dev/muzo/cnd/m4a/stream/R-hYM3BqTbA',
          }),
          200,
        );
      }
      return http.Response('{}', 404);
    });
    addTearDown(client.close);

    const track = DiscoveryTrack(
      id: 'R-hYM3BqTbA',
      title: 'Self Aware',
      artist: 'Temper City',
      source: DiscoverySource.kouzu,
    );

    await expectLater(
      KouzuSource.resolve(DiscoveryHttp(client), track, apiKey: ''),
      throwsA(isA<DiscoveryException>()),
    );

    final saver = await KouzuSource.resolve(
      DiscoveryHttp(client),
      track,
      apiKey: 'muzo_live_test_key',
      preferSaver: true,
    );
    expect(saver.codec, 'AAC');
    expect(saver.bitrate, 320000);
    expect(saver.quality, '320 kbps');
  });

  test('KouzuSource.checkApiKey parses daily usage quota and opt-in defaults false', () async {
    SharedPreferences.setMockInitialValues({});
    expect(await isKouzuEnabled(), isFalse);

    final client = MockClient((request) async {
      expect(request.url.path, '/api/v1/user/usage');
      return http.Response(
        jsonEncode({
          'status': 'ok',
          'usageToday': 15,
          'dailyLimit': 200,
          'remainingToday': 185,
          'streamLimit': 'unlimited',
        }),
        200,
      );
    });
    addTearDown(client.close);

    final usage = await KouzuSource.checkApiKey(
      DiscoveryHttp(client),
      'muzo_live_test_key',
    );
    expect(usage.ok, isTrue);
    expect(usage.remainingToday, 185);
    expect(usage.dailyLimit, 200);
  });
}
