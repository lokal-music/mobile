import 'dart:async';

import 'package:flutter/foundation.dart';

import '../models/song.dart';

/// Default safety-net deadline for online song preparation.
/// If stream resolution or player handoff never finishes within this window,
/// the tracker clears the stuck "Preparing…" toast and surfaces an error.
const Duration onlinePreparationDeadline = Duration(seconds: 45);

/// Whether [song] returned by a pending-song resolver is playable and can be
/// substituted into the queue by `replacePendingSong`.
bool isPlayableResolvedSong(Song? song) =>
    song != null && !song.isPending && song.filePath != null;

/// Tracks the UI-facing `Preparing <song>…` state, monotonically increasing
/// request tokens, and a deadline watchdog so a stalled or aborted handoff can
/// never leave [isLoading] stuck `true` indefinitely.
class OnlinePreparationTracker {
  OnlinePreparationTracker({
    required this.isLoading,
    required this.title,
    required this.onTimeout,
    this.deadline = onlinePreparationDeadline,
  });

  final ValueNotifier<bool> isLoading;
  final ValueNotifier<String?> title;
  final void Function(String timedOutTitle) onTimeout;
  final Duration deadline;

  int _generation = 0;
  Timer? _deadlineTimer;
  bool _disposed = false;

  int get generation => _generation;

  /// Advances the generation token without changing the visible loading state.
  int bump() => ++_generation;

  /// Marks [preparationTitle] as preparing, advances the generation token, and
  /// arms (or re-arms) the safety-net deadline timer.
  int begin(String preparationTitle) {
    final token = ++_generation;
    title.value = preparationTitle;
    isLoading.value = true;
    _armDeadline(token, preparationTitle);
    return token;
  }

  /// Clears the visible preparation state and disarms the deadline timer.
  void clear() {
    _deadlineTimer?.cancel();
    _deadlineTimer = null;
    if (!_disposed) {
      isLoading.value = false;
      title.value = null;
    }
  }

  /// Invalidates any in-flight preparation token and clears the visible state.
  int cancel() {
    final token = ++_generation;
    clear();
    return token;
  }

  /// Clears the visible preparation state only if [token] is still the latest
  /// preparation request and no pending lookup is still active.
  bool clearIfCurrent(int token, {bool hasPendingLookup = false}) {
    if (token != _generation || hasPendingLookup) return false;
    clear();
    return true;
  }

  void _armDeadline(int token, String preparationTitle) {
    _deadlineTimer?.cancel();
    if (_disposed) return;
    _deadlineTimer = Timer(deadline, () {
      if (_disposed || token != _generation || !isLoading.value) return;
      _deadlineTimer = null;
      onTimeout(preparationTitle);
    });
  }

  void dispose() {
    _disposed = true;
    _deadlineTimer?.cancel();
    _deadlineTimer = null;
  }
}
