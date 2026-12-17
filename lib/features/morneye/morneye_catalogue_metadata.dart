import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;

/// Bounded public catalogue metadata backfill for Morneye addons (notably
/// Amazon Music) whose search or track endpoints omit album names, release
/// dates, track/disc numbers, or genres.
///
/// Requires a strict normalized title + lead-artist match (and compatible
/// duration when both sides report one) so unrelated tracks never pollute
/// search or download metadata.
class MorneyeCatalogueMetadata {
  MorneyeCatalogueMetadata._();

  static const int _cacheLimit = 400;
  static const Duration _cacheTtl = Duration(minutes: 30);
  static final Map<String, ({DateTime at, Map<String, Object?>? value})>
  _cache = {};

  static String normalizeText(String? value) {
    if (value == null || value.isEmpty) return '';
    return value
        .toLowerCase()
        .replaceAll(RegExp(r'\([^)]*\)|\[[^\]]*\]'), ' ')
        .replaceAll(
          RegExp(r'\b(?:feat\.?|ft\.?|featuring)\b.*$', caseSensitive: false),
          '',
        )
        .replaceAll(RegExp(r"['’`]"), '')
        .replaceAll(RegExp(r'[^\p{L}\p{N}]+', unicode: true), ' ')
        .trim();
  }

  static String leadArtist(Object? value) {
    final String text;
    if (value is List) {
      text = value
          .map((a) => a is String ? a : (a is Map ? '${a['name'] ?? ''}' : ''))
          .where((s) => s.trim().isNotEmpty)
          .join(', ');
    } else {
      text = value?.toString() ?? '';
    }
    return text
        .split(
          RegExp(
            r'\s*(?:,|&|;|/|\b(?:feat\.?|ft\.?|featuring|with|x)\b)\s*',
            caseSensitive: false,
          ),
        )
        .first
        .trim();
  }

  static bool _titlesMatch(String? a, String? b) {
    final x = normalizeText(a);
    final y = normalizeText(b);
    return x.isNotEmpty && y.isNotEmpty && x == y;
  }

  static bool _artistsMatch(Object? a, Object? b) {
    final x = normalizeText(leadArtist(a));
    final y = normalizeText(leadArtist(b));
    if (x.isEmpty || y.isEmpty) return false;
    return x == y || x.contains(y) || y.contains(x);
  }

  static bool _durationCompatible(int aMs, int bMs) {
    if (aMs <= 0 || bMs <= 0) return true;
    return (aMs - bMs).abs() <= 15000;
  }

  static Map<String, Object?>? metadataFromItunesResults(
    List? results, {
    required String title,
    required String artist,
    int durationMs = 0,
  }) {
    if (results == null || results.isEmpty) return null;
    Map? best;
    var bestScore = -1;
    for (final raw in results) {
      if (raw is! Map || raw['wrapperType'] != 'track') continue;
      if (!_titlesMatch(raw['trackName']?.toString(), title)) continue;
      if (!_artistsMatch(raw['artistName'], artist)) continue;
      final rowMs = (raw['trackTimeMillis'] as num?)?.toInt() ?? 0;
      if (!_durationCompatible(rowMs, durationMs)) continue;
      var score = 10;
      final collection = raw['collectionName']?.toString() ?? '';
      if (collection.isNotEmpty &&
          !RegExp(
            r'\b(?:single|karaoke|tribute)\b',
            caseSensitive: false,
          ).hasMatch(collection)) {
        score += 3;
      }
      if (raw['releaseDate'] != null) score += 1;
      if (((raw['trackNumber'] as num?)?.toInt() ?? 0) > 0) score += 1;
      if ((raw['primaryGenreName']?.toString().trim().isNotEmpty ?? false)) {
        score += 1;
      }
      if (score > bestScore) {
        bestScore = score;
        best = raw;
      }
    }
    if (best == null) return null;

    final out = <String, Object?>{};
    final album = best['collectionName']?.toString().trim() ?? '';
    if (album.isNotEmpty) {
      out['album'] = album;
      out['album_name'] = album;
    }
    final collectionArtist =
        best['collectionArtistName']?.toString().trim() ?? '';
    final trackArtist = best['artistName']?.toString().trim() ?? '';
    final albumArtist = collectionArtist.isNotEmpty
        ? collectionArtist
        : trackArtist;
    if (albumArtist.isNotEmpty) out['album_artist'] = albumArtist;

    final releaseRaw = best['releaseDate']?.toString() ?? '';
    if (releaseRaw.length >= 10) {
      final date = releaseRaw.substring(0, 10);
      if (RegExp(r'^\d{4}-\d{2}-\d{2}$').hasMatch(date)) {
        out['release_date'] = date;
        out['year'] = int.tryParse(date.substring(0, 4));
      }
    }
    final trackNo = (best['trackNumber'] as num?)?.toInt() ?? 0;
    if (trackNo > 0) out['track_number'] = trackNo;
    final discNo = (best['discNumber'] as num?)?.toInt() ?? 0;
    if (discNo > 0) out['disc_number'] = discNo;
    final trackCount = (best['trackCount'] as num?)?.toInt() ?? 0;
    if (trackCount > 0) out['total_tracks'] = trackCount;
    final genre = best['primaryGenreName']?.toString().trim() ?? '';
    if (genre.isNotEmpty) out['genre'] = genre;
    return out.isEmpty ? null : out;
  }

  static Future<Map<String, Object?>?> lookupTrack({
    required String title,
    required Object? artist,
    int durationMs = 0,
    http.Client? client,
    Duration timeout = const Duration(milliseconds: 3500),
  }) async {
    final cleanTitle = title.trim();
    final cleanArtist = leadArtist(artist);
    if (cleanTitle.isEmpty || cleanArtist.isEmpty) return null;

    final cacheKey = '${normalizeText(cleanArtist)}|${normalizeText(cleanTitle)}';
    final cached = _cache[cacheKey];
    if (cached != null && DateTime.now().difference(cached.at) < _cacheTtl) {
      return cached.value;
    }

    final owned = client == null;
    final transport = client ?? http.Client();
    try {
      final term = '$cleanArtist $cleanTitle';
      final trimmedTerm = term.length > 200 ? term.substring(0, 200) : term;
      final uri = Uri.https('itunes.apple.com', '/search', {
        'term': trimmedTerm,
        'entity': 'song',
        'limit': '8',
      });
      final response = await transport.get(uri).timeout(timeout);
      if (response.statusCode < 200 || response.statusCode >= 300) return null;
      final decoded = jsonDecode(response.body);
      final results = decoded is Map ? decoded['results'] as List? : null;
      final value = metadataFromItunesResults(
        results,
        title: cleanTitle,
        artist: cleanArtist,
        durationMs: durationMs,
      );
      _cache[cacheKey] = (at: DateTime.now(), value: value);
      if (_cache.length > _cacheLimit) {
        _cache.remove(_cache.keys.first);
      }
      return value;
    } catch (_) {
      return null;
    } finally {
      if (owned) transport.close();
    }
  }

  static Future<List<Map>> enrichSearchResults(
    List<Map> tracks, {
    required bool Function(Map track) needsEnrichment,
    required Map Function(Map base, Map<String, Object?> fallback) merge,
    http.Client? client,
    int maxLookups = 6,
    Duration budget = const Duration(milliseconds: 2500),
  }) async {
    if (tracks.isEmpty) return tracks;
    final deadline = DateTime.now().add(budget);
    final pending = <({String key, String title, Object? artist, int ms})>[];
    final seen = <String>{};
    for (final track in tracks) {
      if (pending.length >= maxLookups) break;
      if (!needsEnrichment(track)) continue;
      final title = '${track['name'] ?? track['title'] ?? ''}'.trim();
      final artist = track['artists'] ?? track['artist'];
      final lead = leadArtist(artist);
      if (title.isEmpty || lead.isEmpty) continue;
      final key = '${normalizeText(lead)}|${normalizeText(title)}';
      if (!seen.add(key)) continue;
      final ms = ((track['duration_ms'] ?? track['durationMs']) as num?)
              ?.toInt() ??
          0;
      pending.add((key: key, title: title, artist: artist, ms: ms));
    }
    if (pending.isEmpty) return tracks;

    final owned = client == null;
    final transport = client ?? http.Client();
    final resolved = <String, Map<String, Object?>>{};
    try {
      await Future.wait(
        pending.map((item) async {
          final remaining = deadline.difference(DateTime.now());
          if (remaining <= const Duration(milliseconds: 150)) return;
          final meta = await lookupTrack(
            title: item.title,
            artist: item.artist,
            durationMs: item.ms,
            client: transport,
            timeout: remaining,
          );
          if (meta != null) resolved[item.key] = meta;
        }),
      );
    } finally {
      if (owned) transport.close();
    }
    if (resolved.isEmpty) return tracks;

    return [
      for (final track in tracks)
        () {
          final title = '${track['name'] ?? track['title'] ?? ''}'.trim();
          final lead = leadArtist(track['artists'] ?? track['artist']);
          final key = '${normalizeText(lead)}|${normalizeText(title)}';
          final meta = resolved[key];
          return meta == null ? track : merge(track, meta);
        }(),
    ];
  }
}
