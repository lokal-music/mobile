import 'dart:async';
import 'dart:convert';

import 'package:flick/features/discovery/recommendation_match.dart';
import 'package:flick/features/konnekted/library/lokal_online_catalogue.dart';
import 'package:flick/l10n/l10n.dart';
import 'package:flick/services/apple_music/apple_music_metadata_service.dart';
import 'package:flick/services/apple_music/apple_music_models.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:http/http.dart' as http;
import 'package:intl/intl.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// Maximum releases retained in the Releases feed, matching desktop.
const kReleaseLimit = 100;

/// Releases dated within the last 7 days are highlighted as "New".
const kNewReleaseDays = 7;

final _isoDayPattern = RegExp(r'^(\d{4})-(\d{2})-(\d{2})');
final _yearPrefixPattern = RegExp(r'^(\d{4})');

/// Normalized artist key shared across release matching and deduplication.
String releaseArtistKey(String? name) => recommendationKey(name);

/// An album, EP, or single shown in Discovery → Releases.
@immutable
class LokalArtistRelease {
  const LokalArtistRelease({
    required this.title,
    required this.artist,
    required this.releaseDate,
    this.seedArtist = '',
    this.year,
    this.releaseType = 'album',
    this.artworkUrl = '',
    this.url = '',
    this.id,
    this.source = 'deezer',
    this.rank = 0,
  });

  final String title;
  final String artist;
  final String seedArtist;
  final String releaseDate;
  final int? year;
  final String releaseType;
  final String artworkUrl;
  final String url;
  final String? id;
  final String source;
  final int rank;

  String get effectiveSeedArtist => seedArtist.isNotEmpty ? seedArtist : artist;

  String get effectiveDate {
    final trimmed = releaseDate.trim();
    if (trimmed.isNotEmpty) return trimmed;
    return year == null ? '' : '$year';
  }

  String get releaseKey =>
      '${releaseArtistKey(artist)}\u0000${releaseArtistKey(title)}';

  /// Out less than a week ago. Only releases with a full YYYY-MM-DD date qualify.
  bool isNew({DateTime? now}) {
    final match = _isoDayPattern.firstMatch(effectiveDate);
    if (match == null) return false;
    final y = int.tryParse(match.group(1)!);
    final m = int.tryParse(match.group(2)!);
    final d = int.tryParse(match.group(3)!);
    if (y == null || m == null || d == null) return false;
    final released = DateTime.utc(y, m, d);
    final current = (now ?? DateTime.now()).toUtc();
    final age = current.difference(released);
    return !age.isNegative && age < const Duration(days: kNewReleaseDays);
  }

  /// Human-readable date label; plain YYYY-MM-DD dates stay on their calendar day.
  String dateLabel() {
    final raw = effectiveDate;
    final match = _isoDayPattern.firstMatch(raw);
    if (match != null) {
      final y = int.tryParse(match.group(1)!);
      final m = int.tryParse(match.group(2)!);
      final d = int.tryParse(match.group(3)!);
      if (y != null && m != null && d != null) {
        return DateFormat.yMMMd().format(DateTime(y, m, d));
      }
    }
    if (year != null) return '$year';
    final yearMatch = _yearPrefixPattern.firstMatch(raw);
    return yearMatch?.group(1) ?? '';
  }

  String get typeLabel => switch (releaseType) {
    'single' => lokalText('Single'),
    'ep' => lokalText('EP'),
    'album' => lokalText('Album'),
    _ => lokalText('Release'),
  };

  LokalReleaseKind get releaseKind => switch (releaseType) {
    'single' => LokalReleaseKind.single,
    'ep' => LokalReleaseKind.ep,
    'album' => LokalReleaseKind.album,
    _ => LokalReleaseKind.unknown,
  };

  LokalCatalogueAlbum toCatalogueAlbum() => LokalCatalogueAlbum(
    id: source == 'apple' ? id : null,
    title: title,
    artist: artist,
    artwork: artworkUrl,
    date: effectiveDate.isEmpty ? null : effectiveDate,
    url: url,
    releaseKind: releaseKind,
  );

  LokalArtistRelease copyWith({
    String? title,
    String? artist,
    String? seedArtist,
    String? releaseDate,
    int? year,
    String? releaseType,
    String? artworkUrl,
    String? url,
    String? id,
    String? source,
    int? rank,
  }) => LokalArtistRelease(
    title: title ?? this.title,
    artist: artist ?? this.artist,
    seedArtist: seedArtist ?? this.seedArtist,
    releaseDate: releaseDate ?? this.releaseDate,
    year: year ?? this.year,
    releaseType: releaseType ?? this.releaseType,
    artworkUrl: artworkUrl ?? this.artworkUrl,
    url: url ?? this.url,
    id: id ?? this.id,
    source: source ?? this.source,
    rank: rank ?? this.rank,
  );

  Map<String, dynamic> toJson() => {
    'title': title,
    'artist': artist,
    'seedArtist': seedArtist,
    'releaseDate': releaseDate,
    if (year != null) 'year': year,
    'releaseType': releaseType,
    'artworkUrl': artworkUrl,
    'url': url,
    if (id != null) 'id': id,
    'source': source,
    'rank': rank,
  };

  factory LokalArtistRelease.fromJson(Map<String, dynamic> json) =>
      LokalArtistRelease(
        title: (json['title'] ?? '').toString(),
        artist: (json['artist'] ?? '').toString(),
        seedArtist: (json['seedArtist'] ?? '').toString(),
        releaseDate: (json['releaseDate'] ?? '').toString(),
        year: json['year'] is int
            ? json['year'] as int
            : int.tryParse((json['year'] ?? '').toString()),
        releaseType: (json['releaseType'] ?? 'album').toString(),
        artworkUrl: (json['artworkUrl'] ?? '').toString(),
        url: (json['url'] ?? '').toString(),
        id: json['id']?.toString(),
        source: (json['source'] ?? 'deezer').toString(),
        rank: json['rank'] is int ? json['rank'] as int : 0,
      );
}

/// Newest releases first, capped at [limit], excluding future-dated entries
/// and keeping catalogue order ([LokalArtistRelease.rank]) on ties.
List<LokalArtistRelease> latestReleases(
  Iterable<LokalArtistRelease> releases, {
  DateTime? now,
  int limit = kReleaseLimit,
}) {
  final current = (now ?? DateTime.now()).toUtc();
  final eligible = <LokalArtistRelease>[];
  for (final release in releases) {
    if (release.title.trim().isEmpty || release.artist.trim().isEmpty) continue;
    final date = release.effectiveDate;
    final yearMatch = _yearPrefixPattern.firstMatch(date);
    final year = yearMatch == null ? null : int.tryParse(yearMatch.group(1)!);
    if (year == null || year <= 0) continue;
    if (year > current.year) continue;
    final dayMatch = _isoDayPattern.firstMatch(date);
    if (dayMatch != null) {
      final y = int.tryParse(dayMatch.group(1)!);
      final m = int.tryParse(dayMatch.group(2)!);
      final d = int.tryParse(dayMatch.group(3)!);
      if (y != null && m != null && d != null) {
        final released = DateTime.utc(y, m, d);
        if (released.isAfter(current)) continue;
      }
    }
    eligible.add(release);
  }
  eligible.sort((a, b) {
    final byDate = b.effectiveDate.compareTo(a.effectiveDate);
    if (byDate != 0) return byDate;
    return a.rank.compareTo(b.rank);
  });
  final seen = <String>{};
  final unique = <LokalArtistRelease>[];
  for (final release in eligible) {
    if (seen.add(release.releaseKey)) {
      unique.add(release);
      if (unique.length >= limit) break;
    }
  }
  return unique;
}

/// Relative timestamp matching desktop's `ago()` formatting.
String formatReleaseCheckAge(DateTime? checkedAt, {DateTime? now}) {
  if (checkedAt == null) return '';
  final current = now ?? DateTime.now();
  final minutes = current.difference(checkedAt).inMinutes;
  if (minutes < 1) return lokalText('Just now');
  if (minutes < 60) {
    return lokalText('{count} min ago', args: {'count': minutes});
  }
  final hours = (minutes / 60).round();
  if (hours < 24) {
    return lokalText('{count} h ago', args: {'count': hours});
  }
  return DateFormat.yMMMd().format(checkedAt);
}

const _deezerTypes = <String, String>{
  'album': 'album',
  'single': 'single',
  'ep': 'ep',
  'compile': 'album',
};

Future<Map<String, dynamic>> _getDeezerJson(
  Uri uri,
  http.Client client,
  Duration timeout,
) async {
  final response = await client
      .get(uri, headers: const {'Accept': 'application/json'})
      .timeout(timeout);
  if (response.statusCode < 200 || response.statusCode >= 300) {
    throw StateError('Deezer answered HTTP ${response.statusCode}');
  }
  final body = jsonDecode(response.body);
  if (body is! Map<String, dynamic>) {
    throw StateError('Unexpected Deezer response');
  }
  if (body['error'] is Map) {
    final message = (body['error'] as Map)['message']?.toString();
    throw StateError(message ?? 'Deezer error');
  }
  return body;
}

/// Fetches exact-dated releases from Deezer's public catalogue for an artist
/// whose normalized name matches [artist] exactly.
Future<List<LokalArtistRelease>> fetchDeezerArtistReleases(
  String artist, {
  http.Client? client,
  Duration timeout = const Duration(seconds: 12),
}) async {
  final wanted = releaseArtistKey(artist);
  if (wanted.isEmpty) return const [];
  final ownClient = client == null;
  final httpClient = client ?? http.Client();
  try {
    final searchUri = Uri.https('api.deezer.com', '/search/artist', {
      'q': artist.trim(),
      'limit': '10',
    });
    final found = await _getDeezerJson(searchUri, httpClient, timeout);
    final candidates = (found['data'] as List? ?? const [])
        .whereType<Map>()
        .where((item) => releaseArtistKey(item['name']?.toString()) == wanted)
        .toList();
    if (candidates.isEmpty) return const [];
    candidates.sort(
      (a, b) => ((b['nb_fan'] as num?) ?? 0).compareTo(
        (a['nb_fan'] as num?) ?? 0,
      ),
    );
    final match = candidates.first;
    final id = match['id']?.toString().trim() ?? '';
    final matchedName = (match['name'] ?? artist).toString().trim();
    if (id.isEmpty) return const [];

    final albumsUri = Uri.https('api.deezer.com', '/artist/$id/albums', {
      'limit': '100',
    });
    final page = await _getDeezerJson(albumsUri, httpClient, timeout);
    final releases = <LokalArtistRelease>[];
    var rank = 0;
    for (final item in (page['data'] as List? ?? const []).whereType<Map>()) {
      final title = (item['title'] ?? '').toString().trim();
      final rawDate = (item['release_date'] ?? '').toString().trim();
      if (title.isEmpty || !_isoDayPattern.hasMatch(rawDate)) continue;
      final normalizedDate = rawDate.substring(0, 10);
      final recordType = (item['record_type'] ?? '').toString().toLowerCase();
      final artwork =
          (item['cover_xl'] ??
                  item['cover_big'] ??
                  item['cover_medium'] ??
                  '')
              .toString()
              .trim();
      releases.add(
        LokalArtistRelease(
          title: title,
          artist: matchedName.isEmpty ? artist : matchedName,
          seedArtist: artist,
          releaseDate: normalizedDate,
          year: int.tryParse(normalizedDate.substring(0, 4)),
          releaseType: _deezerTypes[recordType] ?? 'album',
          artworkUrl: artwork,
          url: (item['link'] ?? '').toString().trim(),
          id: item['id']?.toString(),
          source: 'deezer',
          rank: rank++,
        ),
      );
    }
    return releases;
  } finally {
    if (ownClient) httpClient.close();
  }
}

List<LokalArtistRelease> _mapAppleReleases(
  String seedArtist,
  List<AppleMusicAlbumMatch> matches,
) {
  final releases = <LokalArtistRelease>[];
  var rank = 0;
  for (final match in matches) {
    final title = match.name.trim();
    final rawDate = (match.releaseDate ?? '').trim();
    if (title.isEmpty || rawDate.isEmpty) continue;
    final dateMatch = _isoDayPattern.firstMatch(rawDate);
    final normalizedDate = dateMatch != null
        ? '${dateMatch.group(1)}-${dateMatch.group(2)}-${dateMatch.group(3)}'
        : rawDate;
    final kind = LokalCatalogueAlbum.fromApple(match).kind;
    final type = switch (kind) {
      LokalReleaseKind.single => 'single',
      LokalReleaseKind.ep => 'ep',
      _ => 'album',
    };
    releases.add(
      LokalArtistRelease(
        title: title,
        artist: match.artistName.trim().isEmpty
            ? seedArtist
            : match.artistName.trim(),
        seedArtist: seedArtist,
        releaseDate: normalizedDate,
        year: int.tryParse(normalizedDate.substring(0, 4)),
        releaseType: type,
        artworkUrl: (match.artworkUrl ?? '').trim(),
        url: match.url.trim(),
        id: match.collectionId.isEmpty ? null : match.collectionId,
        source: 'apple',
        rank: rank++,
      ),
    );
  }
  return releases;
}

/// Loads dated releases for one artist: Deezer first (desktop parity), falling
/// back to Apple Music's dated artist discography when Deezer has no match.
Future<List<LokalArtistRelease>> loadArtistReleasesForFeed(
  String artist, {
  http.Client? client,
  AppleMusicMetadataService? apple,
}) async {
  try {
    final deezer = await fetchDeezerArtistReleases(artist, client: client);
    if (deezer.isNotEmpty) return deezer;
  } catch (_) {
    // Fall back to Apple Music if Deezer fails or rate-limits.
  }
  final appleService = apple ?? AppleMusicMetadataService.instance;
  final appleMatches = await appleService
      .getArtistReleases(artist)
      .timeout(const Duration(seconds: 12));
  return _mapAppleReleases(artist, appleMatches);
}

typedef ArtistReleasesLoader =
    Future<List<LokalArtistRelease>> Function(String artist);

/// Overridable release loader for tests.
final konnektedArtistReleasesLoaderProvider = Provider<ArtistReleasesLoader>(
  (ref) => (artist) => loadArtistReleasesForFeed(artist),
);

@immutable
class ReleaseCheckProgress {
  const ReleaseCheckProgress({
    required this.done,
    required this.total,
    this.added = 0,
  });

  final int done;
  final int total;
  final int added;

  double get fraction => total <= 0 ? 0 : (done / total).clamp(0.0, 1.0);
}

@immutable
class KonnektedReleasesState {
  const KonnektedReleasesState({
    this.items = const [],
    this.checkedAt,
    this.checkedArtists = 0,
    this.failures = 0,
    this.added = 0,
    this.checking,
    this.loaded = false,
  });

  final List<LokalArtistRelease> items;
  final DateTime? checkedAt;
  final int checkedArtists;
  final int failures;
  final int added;
  final ReleaseCheckProgress? checking;
  final bool loaded;

  bool get isChecking => checking != null;

  KonnektedReleasesState copyWith({
    List<LokalArtistRelease>? items,
    DateTime? checkedAt,
    bool clearCheckedAt = false,
    int? checkedArtists,
    int? failures,
    int? added,
    ReleaseCheckProgress? checking,
    bool clearChecking = false,
    bool? loaded,
  }) => KonnektedReleasesState(
    items: items ?? this.items,
    checkedAt: clearCheckedAt ? null : (checkedAt ?? this.checkedAt),
    checkedArtists: checkedArtists ?? this.checkedArtists,
    failures: failures ?? this.failures,
    added: added ?? this.added,
    checking: clearChecking ? null : (checking ?? this.checking),
    loaded: loaded ?? this.loaded,
  );
}

/// Manages Discovery → Releases outside the view lifecycle so switching tabs
/// does not cancel an in-flight check or discard its progress.
class KonnektedReleasesNotifier extends Notifier<KonnektedReleasesState> {
  static const _storageKey = 'lokal.releases.v1';
  static const _concurrency = 4;

  int _run = 0;
  Future<void>? _loadingSaved;

  @override
  KonnektedReleasesState build() => const KonnektedReleasesState();

  /// Restores the last persisted Releases check once.
  Future<void> loadSaved() {
    if (state.loaded) return Future<void>.value();
    return _loadingSaved ??= _restoreSaved().whenComplete(
      () => _loadingSaved = null,
    );
  }

  Future<void> _restoreSaved() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final raw = prefs.getString(_storageKey);
      if (!ref.mounted) return;
      if (raw != null && raw.isNotEmpty) {
        final decoded = jsonDecode(raw);
        if (decoded is Map<String, dynamic>) {
          final items = (decoded['items'] as List? ?? const [])
              .whereType<Map>()
              .map(
                (entry) => LokalArtistRelease.fromJson(
                  Map<String, dynamic>.from(entry),
                ),
              )
              .toList();
          final checkedMs = decoded['checkedAt'];
          final checkedAt = checkedMs is int
              ? DateTime.fromMillisecondsSinceEpoch(checkedMs)
              : null;
          state = state.copyWith(
            items: items,
            checkedAt: checkedAt,
            checkedArtists: decoded['artists'] is int
                ? decoded['artists'] as int
                : 0,
            failures: decoded['failures'] is int
                ? decoded['failures'] as int
                : 0,
            added: decoded['added'] is int ? decoded['added'] as int : 0,
            loaded: true,
          );
          return;
        }
      }
    } catch (_) {
      // Corrupt or unavailable preferences start fresh.
    }
    if (ref.mounted) {
      state = state.copyWith(loaded: true);
    }
  }

  Future<void> _persist(KonnektedReleasesState snapshot) async {
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setString(
        _storageKey,
        jsonEncode({
          'items': [for (final item in snapshot.items) item.toJson()],
          'checkedAt': snapshot.checkedAt?.millisecondsSinceEpoch,
          'artists': snapshot.checkedArtists,
          'failures': snapshot.failures,
          'added': snapshot.added,
        }),
      );
    } catch (_) {
      // In-memory state stays usable if disk write fails.
    }
  }

  /// Checks every followed artist's catalogue incrementally and saves the
  /// newest [kReleaseLimit] releases.
  Future<void> check(Iterable<String> artists, {DateTime? now}) async {
    await loadSaved();
    if (!ref.mounted || state.isChecking) return;

    final byKey = <String, String>{};
    for (final raw in artists) {
      final name = raw.trim();
      final key = releaseArtistKey(name);
      if (key.isNotEmpty) byKey.putIfAbsent(key, () => name);
    }
    final names = byKey.values.toList();
    if (names.isEmpty) return;

    final runId = ++_run;
    bool isCurrent() => ref.mounted && _run == runId;

    final previous = state;
    final followedKeys = byKey.keys.toSet();
    final kept = [
      for (final release in previous.items)
        if (followedKeys.contains(releaseArtistKey(release.effectiveSeedArtist)))
          release,
    ];
    final knownKeys = {for (final release in kept) release.releaseKey};
    final found = <LokalArtistRelease>[];
    final checkNow = now ?? DateTime.now();

    List<LokalArtistRelease> currentItems() {
      final merged = <String, LokalArtistRelease>{
        for (final release in kept) release.releaseKey: release,
      };
      for (final release in found) {
        merged[release.releaseKey] = release;
      }
      return latestReleases(merged.values, now: checkNow);
    }

    int countAdded(List<LokalArtistRelease> items) =>
        items.where((r) => !knownKeys.contains(r.releaseKey)).length;

    state = state.copyWith(
      checking: ReleaseCheckProgress(done: 0, total: names.length, added: 0),
    );

    final loader = ref.read(konnektedArtistReleasesLoaderProvider);
    var done = 0;
    var failures = 0;
    var next = 0;

    final workerCount = names.length < _concurrency
        ? names.length
        : _concurrency;
    await Future.wait([
      for (var i = 0; i < workerCount; i++)
        () async {
          while (isCurrent() && next < names.length) {
            final name = names[next++];
            try {
              final albums = await loader(name);
              for (var rank = 0; rank < albums.length; rank++) {
                final album = albums[rank];
                found.add(
                  album.copyWith(
                    artist: album.artist.trim().isEmpty ? name : album.artist,
                    seedArtist: name,
                    rank: rank,
                  ),
                );
              }
            } catch (_) {
              failures++;
            }
            done++;
            if (isCurrent()) {
              final items = currentItems();
              state = state.copyWith(
                items: items,
                checking: ReleaseCheckProgress(
                  done: done,
                  total: names.length,
                  added: countAdded(items),
                ),
              );
            }
          }
        }(),
    ]);

    if (!isCurrent()) return;

    // If every lookup failed (offline) and we had a previous check, keep it.
    if (failures == names.length && previous.checkedAt != null) {
      state = previous.copyWith(
        failures: failures,
        clearChecking: true,
        loaded: true,
      );
      return;
    }

    final items = currentItems();
    final finished = KonnektedReleasesState(
      items: items,
      checkedAt: checkNow,
      checkedArtists: names.length,
      failures: failures,
      added: countAdded(items),
      checking: null,
      loaded: true,
    );
    state = finished;
    await _persist(finished);
  }

  /// Stops an active check and restores the last persisted snapshot.
  Future<void> stop() async {
    _run++;
    if (!ref.mounted) return;
    state = state.copyWith(clearChecking: true, loaded: false);
    await loadSaved();
  }
}

final konnektedReleasesProvider =
    NotifierProvider<KonnektedReleasesNotifier, KonnektedReleasesState>(
      KonnektedReleasesNotifier.new,
    );
