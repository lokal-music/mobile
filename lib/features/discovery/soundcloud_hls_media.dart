import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';

import 'discovery_http.dart';
import 'discovery_models.dart';

/// SoundCloud media playlist descriptor for assembling HLS audio segments
/// (such as fMP4 AAC `aac_160k`/`aac_96k` or MP3 HLS) into a real local file.
class SoundCloudHlsMedia {
  const SoundCloudHlsMedia({
    required this.playlistUrl,
    this.headers = const {},
  });

  final Uri playlistUrl;
  final Map<String, String> headers;
}

class SoundCloudHlsPlan {
  const SoundCloudHlsPlan({this.initUrl, required this.segments});

  final Uri? initUrl;
  final List<Uri> segments;
}

bool isTrustedSoundCloudMediaHost(String host) {
  final lower = host.toLowerCase();
  return lower == 'sndcdn.com' ||
      lower.endsWith('.sndcdn.com') ||
      lower == 'soundcloud.com' ||
      lower.endsWith('.soundcloud.com') ||
      lower == 'soundcloud.cloud' ||
      lower.endsWith('.soundcloud.cloud');
}

void _validateSoundCloudMediaUri(Uri uri) {
  requireHttps(uri.toString());
  if (uri.userInfo.isNotEmpty ||
      uri.hasFragment ||
      uri.host.isEmpty ||
      !isTrustedSoundCloudMediaHost(uri.host)) {
    throw const DiscoveryException(
      'SoundCloud returned an unsupported media host.',
    );
  }
}

/// Parses an unencrypted SoundCloud HLS media playlist into its optional
/// `#EXT-X-MAP` init fragment and ordered media segment URLs.
SoundCloudHlsPlan parseSoundCloudHlsPlaylist(
  String text, {
  required Uri playlistUrl,
}) {
  if (text.length > DiscoveryHttp.jsonLimit) {
    throw const DiscoveryException('The SoundCloud playlist is too large.');
  }
  final lines = text
      .split(RegExp(r'\r?\n'))
      .map((line) => line.trim())
      .where((line) => line.isNotEmpty)
      .toList();
  if (lines.isEmpty || !lines.first.startsWith('#EXTM3U')) {
    throw const DiscoveryException(
      'SoundCloud did not return a valid HLS playlist.',
    );
  }
  if (lines.any((line) => line.startsWith('#EXT-X-STREAM-INF'))) {
    throw const DiscoveryException(
      'SoundCloud returned a master playlist instead of a media playlist.',
    );
  }
  for (final line in lines) {
    if (line.startsWith('#EXT-X-KEY') &&
        !RegExp(r'METHOD\s*=\s*NONE\b', caseSensitive: false).hasMatch(line)) {
      throw const DiscoveryException(
        'This SoundCloud recording is encrypted and cannot be downloaded.',
      );
    }
  }

  Uri resolveSegment(String raw) {
    final uri = playlistUrl.resolve(raw);
    _validateSoundCloudMediaUri(uri);
    return uri;
  }

  Uri? initUrl;
  for (final line in lines) {
    if (!line.startsWith('#EXT-X-MAP')) continue;
    final match = RegExp(r'URI="([^"]+)"').firstMatch(line);
    if (match != null && match.group(1)!.trim().isNotEmpty) {
      initUrl = resolveSegment(match.group(1)!.trim());
      break;
    }
  }

  const maxSegments = 2048;
  final segments = <Uri>[];
  for (final line in lines) {
    if (line.startsWith('#')) continue;
    if (segments.length >= maxSegments) {
      throw const DiscoveryException('The SoundCloud playlist has too many segments.');
    }
    segments.add(resolveSegment(line));
  }
  if (segments.isEmpty) {
    throw const DiscoveryException('SoundCloud returned an empty playlist.');
  }

  return SoundCloudHlsPlan(
    initUrl: initUrl,
    segments: List.unmodifiable(segments),
  );
}

/// Fetches a SoundCloud HLS media playlist and writes its init fragment and
/// media segments in order into [onData], bounded by [maxBytes] and [timeout].
Future<void> downloadSoundCloudHls(
  DiscoveryHttp http,
  SoundCloudHlsMedia media, {
  required int maxBytes,
  required Duration timeout,
  required FutureOr<void> Function(List<int>) onData,
  Future<void>? cancel,
}) async {
  _validateSoundCloudMediaUri(media.playlistUrl);
  final deadline = DateTime.now().add(timeout);
  Duration remaining() {
    final left = deadline.difference(DateTime.now());
    if (left <= Duration.zero) {
      throw const DiscoveryException('The SoundCloud download timed out.');
    }
    return left;
  }

  Future<Uint8List> fetchBytes(
    Uri url, {
    required int limit,
    bool isMetadata = false,
  }) async {
    _validateSoundCloudMediaUri(url);
    DiscoveryException? lastError;
    for (var attempt = 0; attempt < 2; attempt++) {
      final buffer = BytesBuilder(copy: false);
      try {
        await http.transfer(
          url,
          headers: media.headers,
          maxBytes: limit,
          isMetadata: isMetadata,
          verifyContentLength: !isMetadata,
          deadline: remaining(),
          cancel: cancel,
          followMediaRedirects: true,
          onChunk: buffer.add,
        );
        return buffer.takeBytes();
      } on DiscoveryException catch (error) {
        if (error.message == 'Request cancelled.' || attempt == 1) rethrow;
        lastError = error;
      }
    }
    throw lastError ?? const DiscoveryException('Could not fetch SoundCloud audio.');
  }

  final playlistBytes = await fetchBytes(
    media.playlistUrl,
    limit: DiscoveryHttp.jsonLimit,
    isMetadata: true,
  );
  final plan = parseSoundCloudHlsPlaylist(
    utf8.decode(playlistBytes),
    playlistUrl: media.playlistUrl,
  );

  final urls = <Uri>[
    if (plan.initUrl != null) plan.initUrl!,
    ...plan.segments,
  ];
  var written = 0;
  const batchSize = 4;
  for (var i = 0; i < urls.length; i += batchSize) {
    final batch = urls.sublist(
      i,
      i + batchSize > urls.length ? urls.length : i + batchSize,
    );
    final chunks = await Future.wait<Uint8List>([
      for (final uri in batch)
        fetchBytes(uri, limit: 16 * 1024 * 1024),
    ]);
    for (final chunk in chunks) {
      written += chunk.length;
      if (written > maxBytes) {
        throw const DiscoveryException(
          'The audio response exceeds the per-track download limit.',
        );
      }
      await onData(chunk);
    }
  }
}
