import 'dart:math';

import 'package:flutter_test/flutter_test.dart';
import 'package:flick/services/fewer_repeats_shuffle.dart';

void main() {
  List<String> shuffle(
    List<String> items,
    List<String> history, {
    int seed = 7,
  }) => fewerRepeatsShuffle(
    items,
    idOf: (id) => id,
    recentIds: history,
    random: Random(seed),
  );

  test('continuous weights push recently played tracks behind fresh ones', () {
    final history = List.generate(100, (i) => '$i');
    final input = List.generate(120, (i) => '$i');
    var recentInTopTen = 0;
    const trials = 40;
    for (var s = 0; s < trials; s++) {
      final out = shuffle(input, history, seed: 100 + s);
      recentInTopTen += out.take(10).where((id) => int.parse(id) < 10).length;
    }
    // Average count of the 10 most recent songs appearing in the first 10 slots
    // should be far below uniform expectation (10 * 10 / 120 ~= 0.83 per trial).
    expect(recentInTopTen / trials, lessThan(0.25));
    expect(input.first, '0');
  });

  test('duplicates and small playlists retain every occurrence', () {
    final out = shuffle(['a', 'a', 'b'], ['a', 'b', 'a']);
    expect(out.length, 3);
    expect(out.where((x) => x == 'a').length, 2);
    expect(out.where((x) => x == 'b').length, 1);
    expect(shuffle([], []), isEmpty);
    expect(shuffle(['a'], ['a']), ['a']);
  });

  test('no history stays random; history beyond bound is ignored', () {
    final items = List.generate(1000, (i) => '$i');
    final result = shuffle(items, []);
    expect(result.toSet(), items.toSet());
    expect(result, isNot(items));
    expect(
      shuffle(
        ['last', 'fresh'],
        [...List.generate(shuffleHistoryLimit, (i) => '$i'), 'last'],
      ),
      shuffle(['last', 'fresh'], []),
    );
  });

  test('180-track library avoids stuck subset and de-clumps artists', () {
    final library = [
      for (var a = 0; a < 18; a++)
        for (var t = 0; t < 10; t++) (id: 'a${a}_t$t', artist: 'Artist $a'),
    ];
    final recent = <String>[];
    final seen = <String>{};
    var consecutiveSameArtist = 0;
    var transitions = 0;

    for (var session = 0; session < 40; session++) {
      final ordered = fewerRepeatsShuffle(
        library,
        idOf: (x) => x.id,
        artistOf: (x) => x.artist,
        recentIds: recent,
        random: Random(500 + session),
      );
      final played = ordered.take(15).toList();
      for (var i = 0; i < played.length; i++) {
        seen.add(played[i].id);
        if (i > 0) {
          transitions++;
          if (played[i - 1].artist == played[i].artist) {
            consecutiveSameArtist++;
          }
        }
        recent.remove(played[i].id);
        recent.insert(0, played[i].id);
        if (recent.length > shuffleHistoryLimit) {
          recent.removeLast();
        }
      }
    }

    expect(seen.length, greaterThan(155));
    expect(consecutiveSameArtist / transitions, lessThan(0.03));
  });
}
