import 'package:flick/models/song.dart';
import 'package:flick/services/online_preparation_tracker.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';

Song _song({
  String id = 'song-1',
  bool pending = false,
  String? filePath = 'https://example.com/stream.flac',
}) => Song(
  id: id,
  title: 'Song $id',
  artist: 'Artist',
  duration: const Duration(minutes: 3),
  fileType: pending ? 'ONLINE' : 'FLAC',
  sourcePackage: pending ? Song.pendingSourcePackage : null,
  filePath: filePath,
);

void main() {
  group('isPlayableResolvedSong', () {
    test('rejects null, pending placeholders, and songs without a filePath', () {
      expect(isPlayableResolvedSong(null), isFalse);
      expect(isPlayableResolvedSong(_song(pending: true, filePath: null)), isFalse);
      expect(isPlayableResolvedSong(_song(pending: true)), isFalse);
      expect(isPlayableResolvedSong(_song(filePath: null)), isFalse);
      expect(isPlayableResolvedSong(_song()), isTrue);
    });
  });

  group('OnlinePreparationTracker', () {
    test('clears loading state on early return when token is still current', () {
      final isLoading = ValueNotifier<bool>(false);
      final title = ValueNotifier<String?>(null);
      final timedOut = <String>[];
      final tracker = OnlinePreparationTracker(
        isLoading: isLoading,
        title: title,
        onTimeout: timedOut.add,
      );
      addTearDown(() {
        tracker.dispose();
        isLoading.dispose();
        title.dispose();
      });

      final token = tracker.begin('First Song');
      expect(isLoading.value, isTrue);
      expect(title.value, 'First Song');

      // While a pending lookup is still active, _playInternal's finally must not clear.
      expect(tracker.clearIfCurrent(token, hasPendingLookup: true), isFalse);
      expect(isLoading.value, isTrue);

      // Once no pending lookup is active, an early return clears the toast.
      expect(tracker.clearIfCurrent(token, hasPendingLookup: false), isTrue);
      expect(isLoading.value, isFalse);
      expect(title.value, isNull);
      expect(timedOut, isEmpty);
    });

    test('superseded request cannot clear a newer song preparation', () {
      final isLoading = ValueNotifier<bool>(false);
      final title = ValueNotifier<String?>(null);
      final tracker = OnlinePreparationTracker(
        isLoading: isLoading,
        title: title,
        onTimeout: (_) {},
      );
      addTearDown(() {
        tracker.dispose();
        isLoading.dispose();
        title.dispose();
      });

      final firstToken = tracker.begin('First Song');
      final secondToken = tracker.begin('Second Song');

      expect(tracker.clearIfCurrent(firstToken), isFalse);
      expect(isLoading.value, isTrue);
      expect(title.value, 'Second Song');

      expect(tracker.clearIfCurrent(secondToken), isTrue);
      expect(isLoading.value, isFalse);
      expect(title.value, isNull);
    });

    test('cancel clears in-flight resolved handoff and invalidates its token', () {
      final isLoading = ValueNotifier<bool>(false);
      final title = ValueNotifier<String?>(null);
      final tracker = OnlinePreparationTracker(
        isLoading: isLoading,
        title: title,
        onTimeout: (_) {},
      );
      addTearDown(() {
        tracker.dispose();
        isLoading.dispose();
        title.dispose();
      });

      final handoffToken = tracker.begin('Resolved Song');
      tracker.cancel();

      expect(isLoading.value, isFalse);
      expect(title.value, isNull);
      expect(tracker.clearIfCurrent(handoffToken), isFalse);
    });

    testWidgets('fires safety-net timeout if preparation never completes', (
      tester,
    ) async {
      final isLoading = ValueNotifier<bool>(false);
      final title = ValueNotifier<String?>(null);
      final timedOut = <String>[];
      late final OnlinePreparationTracker tracker;
      tracker = OnlinePreparationTracker(
        isLoading: isLoading,
        title: title,
        onTimeout: (timedOutTitle) {
          timedOut.add(timedOutTitle);
          tracker.cancel();
        },
      );
      addTearDown(() {
        tracker.dispose();
        isLoading.dispose();
        title.dispose();
      });

      tracker.begin('Stalled Track');
      await tester.pump(const Duration(seconds: 44));
      expect(timedOut, isEmpty);
      expect(isLoading.value, isTrue);

      await tester.pump(const Duration(seconds: 1));
      expect(timedOut, ['Stalled Track']);
      expect(isLoading.value, isFalse);
      expect(title.value, isNull);
    });

    testWidgets(
      'clearing or advancing preparation disarms the previous deadline',
      (tester) async {
        final isLoading = ValueNotifier<bool>(false);
        final title = ValueNotifier<String?>(null);
        final timedOut = <String>[];
        final tracker = OnlinePreparationTracker(
          isLoading: isLoading,
          title: title,
          onTimeout: timedOut.add,
        );
        addTearDown(() {
          tracker.dispose();
          isLoading.dispose();
          title.dispose();
        });

        final first = tracker.begin('Pending Track');
        await tester.pump(const Duration(seconds: 30));
        expect(timedOut, isEmpty);

        // Advancing to resolved handoff re-arms a fresh 45s window.
        final second = tracker.begin('Resolved Track');
        expect(second, greaterThan(first));
        await tester.pump(const Duration(seconds: 30));
        expect(timedOut, isEmpty);
        expect(isLoading.value, isTrue);

        // Completing playback clears the timer completely.
        expect(tracker.clearIfCurrent(second), isTrue);
        await tester.pump(const Duration(minutes: 2));
        expect(timedOut, isEmpty);
      },
    );
  });
}
