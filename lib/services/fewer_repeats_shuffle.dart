import 'dart:math';

const shuffleHistoryLimit = 200;
const _declumpLookahead = 14;

/// Continuous Weighted Smart Shuffle (Efraimidis-Spirakis exponential race)
/// with an adaptive cooldown window and optional O(N) artist de-clumping.
///
/// Fixes the 180-song stuck-subset repeat bug caused by rigid fixed-size
/// recency bucket walls:
/// - Cooldown scales smoothly with library size: `min(recent.length, round(n * 0.35).clamp(1, 60))`
/// - Recent tracks (`rank < cooldown`) receive a smooth quadratic penalty:
///   `w = 0.04 + 0.36 * (rank / cooldown)^2`
/// - Older played tracks (`rank >= cooldown`) compete freely at `w = 1.0`
/// - Unplayed tracks receive a gentle `w = 1.22` freshness boost without forming a hard wall
/// - Key `k = -ln(U) / w` sorts items via weighted sampling without replacement
/// - Optional O(N) lookahead pass separates consecutive identical artists
List<T> fewerRepeatsShuffle<T>(
  List<T> items, {
  required String Function(T) idOf,
  String Function(T)? artistOf,
  List<String> recentIds = const [],
  Random? random,
}) {
  final n = items.length;
  if (n <= 1) return List<T>.of(items);

  final ranks = <String, int>{};
  for (final id in recentIds.take(shuffleHistoryLimit)) {
    if (id.isNotEmpty) {
      ranks.putIfAbsent(id, () => ranks.length);
    }
  }

  final uniqueRecent = ranks.length;
  final cooldown = uniqueRecent == 0
      ? 0
      : min(uniqueRecent, (n * 0.35).round().clamp(1, 60));

  final rng = random ?? Random();
  final scored = List<({int index, double key})>.generate(n, (i) {
    final rank = ranks[idOf(items[i])];
    final double weight;
    if (rank != null && cooldown > 0 && rank < cooldown) {
      final ratio = rank / cooldown;
      weight = 0.04 + 0.36 * ratio * ratio;
    } else if (rank != null) {
      weight = 1.0;
    } else {
      weight = 1.22;
    }
    final u = rng.nextDouble().clamp(1e-12, 1.0 - 1e-12);
    return (index: i, key: -log(u) / weight);
  });

  scored.sort((a, b) => a.key.compareTo(b.key));
  final ordered = [for (final entry in scored) items[entry.index]];

  if (artistOf != null) {
    final normArtists = [
      for (final item in ordered) artistOf(item).trim().toLowerCase(),
    ];
    for (var i = 1; i < n; i++) {
      final prev = normArtists[i - 1];
      if (prev.isEmpty || normArtists[i] != prev) continue;
      final limit = min(n, i + _declumpLookahead);
      for (var j = i + 1; j < limit; j++) {
        if (normArtists[j] != prev) {
          final tmpItem = ordered[i];
          ordered[i] = ordered[j];
          ordered[j] = tmpItem;
          final tmpArtist = normArtists[i];
          normArtists[i] = normArtists[j];
          normArtists[j] = tmpArtist;
          break;
        }
      }
    }
  }

  return ordered;
}
