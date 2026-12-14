// Native Kouzu (Muzo Data) lossless FLAC catalogue and streaming source.
// API reference: https://data.kouzu.in/
// Search uses Lokal's free YouTube Music guest catalogue (0 Kouzu credits),
// falling back to Kouzu's /api/v1/ytm/search only when needed.
import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';

import 'discovery_http.dart';
import 'discovery_models.dart';
import 'discovery_sources.dart';

class KouzuUsage {
  const KouzuUsage({
    required this.ok,
    this.usageToday,
    this.dailyLimit,
    this.remainingToday,
    this.streamLimit,
    this.error,
  });

  final bool ok;
  final int? usageToday;
  final int? dailyLimit;
  final int? remainingToday;
  final String? streamLimit;
  final String? error;
}

class KouzuFlacInfo {
  const KouzuFlacInfo({
    required this.sampleRate,
    required this.bitDepth,
    required this.channels,
  });

  final int sampleRate;
  final int bitDepth;
  final int channels;
}

class KouzuConnectResult {
  const KouzuConnectResult({
    required this.apiKey,
    this.account,
    this.isNewUser = false,
  });

  final String apiKey;
  final String? account;
  final bool isNewUser;
}

abstract final class KouzuSource {
  static const host = 'data.kouzu.in';
  static final RegExp trackIdPattern = RegExp(r'^[\w-]{11}$');

  static const keyRequiredMessage =
      'Kouzu (Muzo Data) requires a free API key. Connect or paste your key in Settings → Online sources.';
  static const invalidKeyMessage =
      'Your Kouzu API key was rejected. Reconnect or update your key in Settings → Online sources.';
  static const quotaExceededMessage =
      'Your Kouzu daily credit limit has been reached (resets at 00:00 UTC).';
  static const notCachedMessage =
      'This track is not yet in Kouzu’s lossless cache and has been queued for ingestion. Try again shortly.';

  static String normalizeApiKey(String? raw) {
    final trimmed = (raw ?? '')
        .trim()
        .replaceFirst(RegExp(r'^Bearer\s+', caseSensitive: false), '')
        .trim();
    if (trimmed.isEmpty ||
        trimmed.length > 512 ||
        RegExp(r'[\r\n\s]').hasMatch(trimmed)) {
      return '';
    }
    return trimmed;
  }

  static Uri streamUri(String videoId) {
    if (!trackIdPattern.hasMatch(videoId)) {
      throw const DiscoveryException('Invalid Kouzu track ID.');
    }
    return Uri.https(host, '/api/v1/stream/lossless', {'id': videoId});
  }

  /// Parses the FLAC STREAMINFO metadata block from the start of a FLAC stream.
  static KouzuFlacInfo? parseFlacStreamInfo(Uint8List bytes) {
    if (bytes.length < 26) return null;
    if (bytes[0] != 0x66 ||
        bytes[1] != 0x4C ||
        bytes[2] != 0x61 ||
        bytes[3] != 0x43) {
      return null; // 'fLaC'
    }
    final blockType = bytes[4] & 0x7F;
    if (blockType != 0) return null;
    final blockLen = (bytes[5] << 16) | (bytes[6] << 8) | bytes[7];
    if (blockLen < 34) return null;
    final sampleRate =
        (bytes[18] << 12) | (bytes[19] << 4) | ((bytes[20] & 0xF0) >> 4);
    final channels = ((bytes[20] & 0x0E) >> 1) + 1;
    final bitDepth = (((bytes[20] & 0x01) << 4) | ((bytes[21] & 0xF0) >> 4)) + 1;
    if (sampleRate < 8000 || sampleRate > 768000) return null;
    if (bitDepth < 8 || bitDepth > 64) return null;
    if (channels < 1 || channels > 8) return null;
    return KouzuFlacInfo(
      sampleRate: sampleRate,
      bitDepth: bitDepth,
      channels: channels,
    );
  }

  /// Best-effort, free catalog ingest call (no key, no daily quota cost).
  static Future<void> queueCatalog(
    DiscoveryHttp http,
    Iterable<String> ids,
  ) async {
    final valid = ids
        .where((id) => trackIdPattern.hasMatch(id))
        .toSet()
        .take(50)
        .toList();
    if (valid.isEmpty) return;
    try {
      await http.json(
        Uri.https(host, '/api/v1/stream/add', {'id': valid.join(',')}),
      );
    } catch (_) {
      // Best-effort warmup; never fail search or playback.
    }
  }

  static Future<List<DiscoveryTrack>> search(
    DiscoveryHttp http,
    String query, {
    int limit = 20,
    String? apiKey,
    bool queueIngest = true,
  }) async {
    final text = query.trim();
    if (text.isEmpty) return const [];
    if (text.length > 200) {
      throw const DiscoveryException('Search is limited to 200 characters.');
    }
    final safeLimit = limit.clamp(1, 50).toInt();
    List<DiscoveryTrack> results;
    try {
      final ytm = await YoutubeMusicCatalog(http).search(text);
      results = [
        for (final track in ytm.take(safeLimit))
          if (trackIdPattern.hasMatch(track.id))
            DiscoveryTrack(
              id: track.id,
              title: track.title,
              artist: track.artist,
              album: track.album,
              duration: track.duration,
              artwork: track.artwork,
              source: DiscoverySource.kouzu,
              sourceName: 'Kouzu',
              sourceUrl: streamUri(track.id),
              // Kouzu serves untouched FLAC; bit depth & sample rate remain
              // unknown until measured from STREAMINFO or native decode.
              catalogueQuality: 'LOSSLESS',
              catalogueCodec: 'FLAC',
            ),
      ];
    } catch (error) {
      final key = normalizeApiKey(apiKey);
      if (key.isEmpty) rethrow;
      results = await _searchViaKouzuApi(
        http,
        text,
        limit: safeLimit,
        apiKey: key,
      );
    }
    if (queueIngest && results.isNotEmpty) {
      unawaited(queueCatalog(http, results.take(10).map((t) => t.id)));
    }
    return results;
  }

  static Future<List<DiscoveryTrack>> _searchViaKouzuApi(
    DiscoveryHttp http,
    String query, {
    required int limit,
    required String apiKey,
  }) async {
    Map<String, dynamic> payload;
    try {
      payload = await http.json(
        Uri.https(host, '/api/v1/ytm/search', {
          'q': query,
          'filter': 'songs',
          'limit': '$limit',
        }),
        headers: {
          'X-API-Key': apiKey,
          'Authorization': 'Bearer $apiKey',
        },
      );
    } on DiscoveryException catch (error) {
      if (error.message.contains('HTTP 401')) {
        throw const DiscoveryException(invalidKeyMessage);
      }
      if (error.message.contains('HTTP 429')) {
        throw const DiscoveryException(quotaExceededMessage);
      }
      rethrow;
    }
    final rows = payload['items'];
    if (rows is! List) {
      throw const DiscoveryException(
        'Kouzu returned an unsupported catalogue response.',
      );
    }
    final tracks = <DiscoveryTrack>[];
    final seen = <String>{};
    for (final entry in rows.take(limit)) {
      if (entry is! Map) continue;
      final id = (entry['id'] ?? entry['videoId'])?.toString() ?? '';
      final title = discoveryText(entry['title']);
      if (!trackIdPattern.hasMatch(id) || title == null || !seen.add(id)) {
        continue;
      }
      final rawArtists = entry['artists'];
      final artist = rawArtists is List
          ? rawArtists
                .map(
                  (a) => a is Map
                      ? discoveryText(a['name'])
                      : discoveryText(a),
                )
                .whereType<String>()
                .take(8)
                .join(', ')
          : discoveryText(entry['artist']) ?? '';
      String? artwork;
      final thumbs = entry['thumbnails'];
      if (thumbs is List && thumbs.isNotEmpty) {
        final candidates = thumbs.whereType<Map>().toList()
          ..sort(
            (a, b) =>
                ((b['width'] as num?) ?? 0).compareTo((a['width'] as num?) ?? 0),
          );
        for (final thumb in candidates) {
          final raw = discoveryText(thumb['url'], maxLength: 2000);
          final parsed = raw == null ? null : Uri.tryParse(raw);
          if (parsed?.scheme == 'https' &&
              parsed?.host.isNotEmpty == true &&
              parsed?.userInfo.isEmpty == true) {
            artwork = raw;
            break;
          }
        }
      }
      final albumObj = entry['album'];
      final album = albumObj is Map
          ? discoveryText(albumObj['name'])
          : discoveryText(albumObj);
      final durationSec = entry['durationSeconds'] ?? entry['duration'];
      tracks.add(
        DiscoveryTrack(
          id: id,
          title: title,
          artist: artist.isEmpty ? 'Artist not supplied' : artist,
          album: album,
          duration: durationSec is num && durationSec.isFinite && durationSec > 0
              ? discoveryDuration(durationSec)
              : null,
          artwork: artwork,
          source: DiscoverySource.kouzu,
          sourceName: 'Kouzu',
          sourceUrl: streamUri(id),
          catalogueQuality: 'LOSSLESS',
          catalogueCodec: 'FLAC',
        ),
      );
    }
    return tracks;
  }

  static List<Uri> _collectHttpsUrls(Object? primary, Object? list) {
    final seen = <String>{};
    final urls = <Uri>[];
    void addRaw(Object? raw) {
      if (raw is! String) return;
      final uri = Uri.tryParse(raw.trim());
      if (uri == null ||
          uri.scheme != 'https' ||
          uri.host.isEmpty ||
          uri.userInfo.isNotEmpty ||
          uri.hasFragment) {
        return;
      }
      final href = uri.toString();
      if (seen.add(href)) urls.add(uri);
    }

    addRaw(primary);
    if (list is List) {
      for (final item in list) {
        addRaw(item);
      }
    }
    return urls;
  }

  static Future<KouzuFlacInfo?> _probeFlacHeader(
    DiscoveryHttp http,
    Uri url,
    Map<String, String> headers, {
    Future<void>? cancel,
  }) async {
    try {
      final bytes = BytesBuilder(copy: false);
      await http.transfer(
        url,
        headers: {...headers, 'Range': 'bytes=0-63'},
        maxBytes: 1024,
        isMetadata: true,
        verifyContentLength: false,
        allowPartial: true,
        deadline: const Duration(seconds: 4),
        cancel: cancel,
        onChunk: bytes.add,
      );
      return parseFlacStreamInfo(bytes.takeBytes());
    } catch (_) {
      return null;
    }
  }

  static Future<ResolvedDiscoveryAudio> resolve(
    DiscoveryHttp http,
    DiscoveryTrack track, {
    required String apiKey,
    bool preferSaver = false,
    bool forDownload = false,
    bool probeHeader = true,
    Future<void>? cancel,
  }) async {
    if (track.source != DiscoverySource.kouzu ||
        !trackIdPattern.hasMatch(track.id)) {
      throw const DiscoveryException('Invalid Kouzu track identity.');
    }
    final key = normalizeApiKey(apiKey);
    if (key.isEmpty) {
      throw const DiscoveryException(keyRequiredMessage);
    }
    Map<String, dynamic> payload;
    try {
      payload = await http.json(
        Uri.https(host, '/api/v1/stream', {'id': track.id}),
        headers: {
          'X-API-Key': key,
          'Authorization': 'Bearer $key',
        },
        cancel: cancel,
      );
    } on DiscoveryException catch (error) {
      if (error.message.contains('HTTP 401')) {
        throw const DiscoveryException(invalidKeyMessage);
      }
      if (error.message.contains('HTTP 429')) {
        throw const DiscoveryException(quotaExceededMessage);
      }
      if (error.message.contains('HTTP 404')) {
        unawaited(queueCatalog(http, [track.id]));
        throw const DiscoveryException(notCachedMessage);
      }
      rethrow;
    }

    final available = payload['available'] is Map
        ? payload['available'] as Map
        : const <Object?, Object?>{};
    final flacUrls = available['lossless'] == false
        ? const <Uri>[]
        : _collectHttpsUrls(payload['losslessUrl'], payload['losslessUrls']);
    final m4aUrls = available['m4a'] == false
        ? const <Uri>[]
        : _collectHttpsUrls(payload['m4aUrl'], payload['m4aUrls']);

    final useM4a =
        (preferSaver && !forDownload && m4aUrls.isNotEmpty) ||
        (flacUrls.isEmpty && m4aUrls.isNotEmpty);
    final candidates = useM4a ? m4aUrls : flacUrls;
    if (candidates.isEmpty) {
      unawaited(queueCatalog(http, [track.id]));
      throw const DiscoveryException(notCachedMessage);
    }
    if (flacUrls.isEmpty && !preferSaver) {
      unawaited(queueCatalog(http, [track.id]));
    }

    final headers = <String, String>{'Authorization': 'Bearer $key'};
    Uri selected = candidates.first;
    KouzuFlacInfo? probed;

    if (!useM4a && !forDownload && probeHeader) {
      for (final candidate in candidates) {
        final info = await _probeFlacHeader(
          http,
          candidate,
          headers,
          cancel: cancel,
        );
        if (info != null) {
          selected = candidate;
          probed = info;
          break;
        }
      }
    }

    return ResolvedDiscoveryAudio(
      selected,
      headers: headers,
      codec: useM4a ? 'AAC' : 'FLAC',
      quality: useM4a ? '320 kbps' : 'LOSSLESS',
      bitrate: useM4a ? 320000 : null,
      bitDepth: probed?.bitDepth,
      sampleRate: probed?.sampleRate,
    );
  }

  static Future<KouzuUsage> checkApiKey(
    DiscoveryHttp http,
    String apiKey,
  ) async {
    final key = normalizeApiKey(apiKey);
    if (key.isEmpty) {
      return const KouzuUsage(ok: false, error: 'Enter a Kouzu API key first.');
    }
    try {
      final data = await http.json(
        Uri.https(host, '/api/v1/user/usage'),
        headers: {
          'X-API-Key': key,
          'Authorization': 'Bearer $key',
        },
      );
      return KouzuUsage(
        ok: true,
        usageToday: (data['usageToday'] as num?)?.toInt(),
        dailyLimit: (data['dailyLimit'] as num?)?.toInt(),
        remainingToday: (data['remainingToday'] as num?)?.toInt(),
        streamLimit: data['streamLimit']?.toString() ?? 'unlimited',
      );
    } on DiscoveryException catch (error) {
      if (error.message.contains('HTTP 401')) {
        return const KouzuUsage(ok: false, error: invalidKeyMessage);
      }
      return KouzuUsage(ok: false, error: error.message);
    } catch (error) {
      return KouzuUsage(ok: false, error: error.toString());
    }
  }

  /// Loopback OAuth2 + PKCE S256 Connect flow for Android and iOS.
  static Future<KouzuConnectResult> connectWithOAuth({
    required DiscoveryHttp http,
    required Future<bool> Function(Uri authorizeUri) launchUrl,
    Duration timeout = const Duration(minutes: 3),
  }) async {
    final random = Random.secure();
    String base64UrlNoPad(List<int> bytes) =>
        base64Url.encode(bytes).replaceAll('=', '');

    final verifierBytes = List<int>.generate(32, (_) => random.nextInt(256));
    final verifier = base64UrlNoPad(verifierBytes);
    final challenge = base64UrlNoPad(sha256.convert(utf8.encode(verifier)).bytes);
    final state = List<int>.generate(
      16,
      (_) => random.nextInt(256),
    ).map((b) => b.toRadixString(16).padLeft(2, '0')).join();

    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    final completer = Completer<KouzuConnectResult>();
    final redirectUri = 'http://localhost:${server.port}/kouzu/callback';

    const okHtml =
        '<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
        '<title>Connected to Kouzu</title><style>body{font-family:system-ui,sans-serif;background:#0d0d12;color:#f5f5f7;'
        'display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0;padding:24px;text-align:center}'
        '.card{max-width:360px;padding:24px;border-radius:16px;background:#171720;border:1px solid rgba(255,255,255,.1)}'
        'h1{font-size:18px;margin:0 0 8px}p{font-size:14px;color:#a1a1aa;margin:0}</style></head>'
        '<body><div class="card"><h1>Connected to Kouzu</h1><p>Return to Lokal to start streaming lossless FLAC.</p></div></body></html>';

    const cancelHtml =
        '<!doctype html><html><head><meta charset="utf-8"><title>Sign-in cancelled</title></head>'
        '<body style="font-family:system-ui,sans-serif;background:#0d0d12;color:#f5f5f7;padding:32px;text-align:center">'
        '<h2>Sign-in cancelled</h2><p>You can return to Lokal.</p></body></html>';

    late final StreamSubscription<HttpRequest> sub;
    sub = server.listen((request) async {
      try {
        if (request.uri.path != '/kouzu/callback') {
          request.response.statusCode = HttpStatus.notFound;
          await request.response.close();
          return;
        }
        final error = request.uri.queryParameters['error'];
        final returnedState = request.uri.queryParameters['state'];
        final code = request.uri.queryParameters['code'];
        if (error != null && error.isNotEmpty) {
          request.response
            ..statusCode = HttpStatus.ok
            ..headers.contentType = ContentType.html
            ..write(cancelHtml);
          await request.response.close();
          if (!completer.isCompleted) {
            completer.completeError(
              const DiscoveryException('Kouzu sign-in was cancelled.'),
            );
          }
          return;
        }
        if (code == null || code.isEmpty || returnedState != state) {
          request.response
            ..statusCode = HttpStatus.badRequest
            ..headers.contentType = ContentType.html
            ..write(cancelHtml);
          await request.response.close();
          if (!completer.isCompleted) {
            completer.completeError(
              const DiscoveryException('Kouzu sign-in state mismatch. Try again.'),
            );
          }
          return;
        }
        final tokenJson = await http.json(
          Uri.https(host, '/api/connect/token'),
          body: {
            'code': code,
            'redirect_uri': redirectUri,
            'code_verifier': verifier,
          },
        );
        final apiKey = normalizeApiKey(tokenJson['apiKey']?.toString());
        if (apiKey.isEmpty) {
          request.response
            ..statusCode = HttpStatus.badGateway
            ..headers.contentType = ContentType.html
            ..write(cancelHtml);
          await request.response.close();
          if (!completer.isCompleted) {
            completer.completeError(
              const DiscoveryException('Kouzu did not return an API key.'),
            );
          }
          return;
        }
        final user = tokenJson['user'];
        final account = user is Map
            ? (discoveryText(user['username']) ?? discoveryText(user['email']))
            : null;
        request.response
          ..statusCode = HttpStatus.ok
          ..headers.contentType = ContentType.html
          ..write(okHtml);
        await request.response.close();
        if (!completer.isCompleted) {
          completer.complete(
            KouzuConnectResult(
              apiKey: apiKey,
              account: account,
              isNewUser: tokenJson['isNewUser'] == true,
            ),
          );
        }
      } catch (err) {
        try {
          request.response.statusCode = HttpStatus.internalServerError;
          await request.response.close();
        } catch (_) {}
        if (!completer.isCompleted) {
          completer.completeError(err);
        }
      }
    });

    try {
      final authorizeUri = Uri.https(host, '/api/connect/authorize', {
        'app': 'Lokal',
        'state': state,
        'redirect_uri': redirectUri,
        'code_challenge': challenge,
        'code_challenge_method': 'S256',
      });
      final launched = await launchUrl(authorizeUri);
      if (!launched) {
        throw const DiscoveryException(
          'Could not open browser for Kouzu sign-in. Paste your API key manually instead.',
        );
      }
      return await completer.future.timeout(
        timeout,
        onTimeout: () => throw const DiscoveryException(
          'Kouzu sign-in timed out. Please try again.',
        ),
      );
    } finally {
      await sub.cancel();
      await server.close(force: true);
    }
  }
}
