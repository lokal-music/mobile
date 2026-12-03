import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart' show MissingPluginException;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'lastfm_provider.dart';
import 'lokal_remote_provider.dart';

import 'package:flick/features/link/lokal_ghost_availability.dart';

import '../models/lokal_remote_state.dart';
import '../services/link/link_song_bindings.dart';
import '../services/link/remote_playback_target.dart';
import '../services/link/library_song_identity.dart';
import '../services/link/lokal_desktop_source.dart';
import '../services/lokal_remote_service.dart';
import 'songs_provider.dart';
import 'listenbrainz_provider.dart';
import '../models/playback_context.dart';
import '../models/shuffle_mode.dart';
import '../models/song.dart';
import '../services/player_service.dart';

import 'package:flick/core/utils/dev_log.dart';

// Re-export LoopMode from player_service
export '../services/player_service.dart' show LoopMode;
export '../models/shuffle_mode.dart' show ShuffleMode;
export '../models/playback_context.dart' show PlaybackContext, PlaybackSource;

/// State class representing the current player state.
@immutable
class PlayerState {
  final Song? currentSong;
  final bool isPlaying;
  final bool isBuffering;
  final Duration position;
  final Duration duration;
  final Duration bufferedPosition;
  final bool isShuffle;
  final ShuffleMode shuffleMode;
  final LoopMode loopMode;
  final double playbackSpeed;
  final Duration? sleepTimerRemaining;
  final List<Song> queue;
  final List<Song> upNext;
  final List<Song> autoplayUpNext;

  /// The full ordered playback context, including tracks before Now Playing.
  final List<Song> playlist;
  final int currentIndex;

  const PlayerState({
    this.currentSong,
    this.isPlaying = false,
    this.isBuffering = false,
    this.position = Duration.zero,
    this.duration = Duration.zero,
    this.bufferedPosition = Duration.zero,
    this.isShuffle = false,
    this.shuffleMode = ShuffleMode.off,
    this.loopMode = LoopMode.all,
    this.playbackSpeed = 1.0,
    this.sleepTimerRemaining,
    this.queue = const [],
    this.upNext = const [],
    this.autoplayUpNext = const [],
    this.playlist = const [],
    this.currentIndex = -1,
  });

  PlayerState copyWith({
    Song? currentSong,
    bool? isPlaying,
    bool? isBuffering,
    Duration? position,
    Duration? duration,
    Duration? bufferedPosition,
    bool? isShuffle,
    ShuffleMode? shuffleMode,
    LoopMode? loopMode,
    double? playbackSpeed,
    Duration? sleepTimerRemaining,
    List<Song>? queue,
    List<Song>? upNext,
    List<Song>? autoplayUpNext,
    List<Song>? playlist,
    int? currentIndex,
    bool clearSong = false,
    bool clearSleepTimer = false,
  }) {
    return PlayerState(
      currentSong: clearSong ? null : (currentSong ?? this.currentSong),
      isPlaying: isPlaying ?? this.isPlaying,
      isBuffering: isBuffering ?? this.isBuffering,
      position: position ?? this.position,
      duration: duration ?? this.duration,
      bufferedPosition: bufferedPosition ?? this.bufferedPosition,
      isShuffle: isShuffle ?? this.isShuffle,
      shuffleMode: shuffleMode ?? this.shuffleMode,
      loopMode: loopMode ?? this.loopMode,
      playbackSpeed: playbackSpeed ?? this.playbackSpeed,
      sleepTimerRemaining: clearSleepTimer
          ? null
          : (sleepTimerRemaining ?? this.sleepTimerRemaining),
      queue: queue ?? this.queue,
      upNext: upNext ?? this.upNext,
      autoplayUpNext: autoplayUpNext ?? this.autoplayUpNext,
      playlist: playlist ?? this.playlist,
      currentIndex: currentIndex ?? this.currentIndex,
    );
  }

  /// Progress as a value between 0.0 and 1.0.
  double get progress {
    if (duration.inMilliseconds == 0) return 0.0;
    return (position.inMilliseconds / duration.inMilliseconds).clamp(0.0, 1.0);
  }

  /// Whether there is a song loaded.
  bool get hasSong => currentSong != null;
}

/// Provider for the PlayerService singleton.
/// This keeps the service alive for the app lifetime.
final playerServiceProvider = Provider<PlayerService>((ref) {
  return PlayerService();
});

/// Convert a desktop snapshot without reading the phone audio engine. Only
/// Android-private cached images are passed here, never PC filesystem paths.
@visibleForTesting
Song songFromDesktopRemoteTrack(
  LokalRemoteTrack track, {
  String? artworkPath,
  int? artworkServerId,
}) {
  final id = track.id;
  final hasCoverSource = artworkServerId != null && id != null && id.isNotEmpty;
  return Song(
    id: 'desktop:$id',
    title: track.title,
    artist: track.artist,
    album: track.album,
    // The current track can reuse the already downloaded notification cover.
    // Queue items resolve their own covers through the *same* paired, bounded
    // Lokal artwork loader. Never interpret desktop artwork_path as an
    // Android filesystem path.
    albumArt: artworkPath ?? (hasCoverSource ? 'lokal-cover://$id' : null),
    filePath: hasCoverSource
        ? 'lokal://$artworkServerId/${Uri.encodeComponent(id!)}'
        : null,
    duration: Duration(milliseconds: (track.duration * 1000).round()),
    fileType: track.fileType,
    sourceType: 'lokal',
    remoteId: id,
    remoteServerId: artworkServerId,
  );
}

/// Resolves the active index in [remote.queue] for [remote.currentTrack].
/// Rejects stale indices after desktop reorders or empty shuffle lists,
/// falling back to the playing recording's position when present.
@visibleForTesting
int resolveDesktopQueueIndex(LokalRemoteSnapshot remote) {
  final queue = remote.queue;
  if (queue.isEmpty) return -1;
  final currentId = remote.currentTrack?.id;
  final reported = remote.currentIndex;
  if (reported >= 0 && reported < queue.length) {
    if (currentId == null || queue[reported].id == currentId) {
      return reported;
    }
  }
  if (currentId != null && currentId.isNotEmpty) {
    return queue.indexWhere((track) => track.id == currentId);
  }
  return -1;
}

/// Notifier that bridges PlayerService ValueNotifiers to Riverpod state.
class PlayerNotifier extends Notifier<PlayerState> {
  late PlayerService _service;
  DesktopPlaybackTarget? get _desktop {
    final link = ref.read(lokalRemoteControllerProvider);
    return link.controlsDesktop
        ? DesktopPlaybackTarget(
            outputName: link.desktopName,
            command: (action, value) => ref
                .read(lokalRemoteControllerProvider.notifier)
                .sendRawCommand(action, value),
          )
        : null;
  }

  int _desktopCurrentIndex() {
    final snapshot = ref.read(lokalRemoteControllerProvider).snapshot;
    return snapshot == null ? -1 : resolveDesktopQueueIndex(snapshot);
  }

  SongsState? _desktopLibrarySnapshot;
  PreferredLibrarySongIndex? _desktopLibraryIndex;
  Map<String, String>? _desktopPhoneIdByPath;

  /// Resolve a phone-library selection to real desktop IDs using the *same*
  /// recording matches that suppress duplicated desktop rows in Mobile.
  /// Resolves every song in [playlist] (including local-only duplicates,
  /// bound copies, offline-resolved entries, and saved playlist references)
  /// so the desktop queue matches the visible order on mobile.
  Future<DesktopLibrarySelection> _resolveDesktopSelection(
    Song selected, {
    List<Song>? playlist,
    int? playlistIndex,
  }) async {
    final connection = ref.read(lokalRemoteControllerProvider);
    if (!connection.controlsDesktop || !connection.reachable) {
      throw const LokalRemoteNetworkException(
        'Connect to the desktop before selecting a remote song.',
      );
    }
    final credentials = await ref
        .read(lokalRemoteCredentialsStoreProvider)
        .read();
    if (credentials == null ||
        credentials.desktopId == null ||
        credentials.origin != connection.config?.origin) {
      throw const LokalRemoteProtocolException(
        'Pair this desktop and sync its library before playing shared songs.',
      );
    }
    final serverId =
        connection.artworkServerId ??
        (await LokalDesktopSource.instance.ensureServer(credentials)).id;

    try {
      await LinkSongBindings.instance.ensureLoaded();
    } on MissingPluginException {
      // Unit tests without SharedPreferences mock still exercise resolution.
    }

    final library = await ref.read(songsProvider.future);
    if (!identical(_desktopLibrarySnapshot, library)) {
      _desktopLibrarySnapshot = library;
      _desktopLibraryIndex = preferredLibrarySongIndex(library.songs);
      _desktopPhoneIdByPath = {
        for (final song in library.songs)
          if (!song.isNetworkSource &&
              song.filePath?.isNotEmpty == true &&
              song.filePath?.startsWith('ghost://') != true)
            song.filePath!: song.id,
      };
    }
    final baseIndex = _desktopLibraryIndex!;
    final phoneIdByPath = _desktopPhoneIdByPath!;

    String? boundDesktopId(Song song) {
      final direct = LinkSongBindings.instance.remoteIdForSong(song, serverId);
      if (direct != null && direct.isNotEmpty) return direct;
      final path = song.filePath;
      if (path != null && path.isNotEmpty) {
        final canonicalId = phoneIdByPath[path];
        if (canonicalId != null) {
          final bound = LinkSongBindings.instance
              .peek(canonicalId, filePath: path)
              ?.servers[serverId];
          if (bound != null && bound.isNotEmpty) return bound;
        }
      }
      return null;
    }

    final items = playlist ?? <Song>[selected];
    final preserveDuplicates =
        playlistIndex != null &&
        playlistIndex >= 0 &&
        playlistIndex < items.length;
    final selectedPos = preserveDuplicates && items[playlistIndex].id == selected.id
        ? playlistIndex
        : items.indexWhere((song) => song.id == selected.id);

    // Pass 1: resolve every entry locally via direct desktop IDs, LinkSongBindings,
    // and library deduplication (including offline-resolved filePath aliases).
    final resolvedBySlot = List<String?>.generate(
      items.length,
      (i) => desktopIdForSong(
        song: items[i],
        index: baseIndex,
        desktopServerId: serverId,
        boundDesktopId: boundDesktopId,
        phoneIdByFilePath: phoneIdByPath,
      ),
    );
    var selectedTrackId = selectedPos >= 0
        ? resolvedBySlot[selectedPos]
        : desktopIdForSong(
            song: selected,
            index: baseIndex,
            desktopServerId: serverId,
            boundDesktopId: boundDesktopId,
            phoneIdByFilePath: phoneIdByPath,
          );

    bool canLookupOnDesktop(Song song) =>
        song.sourceType == null &&
        song.filePath?.startsWith('ghost://') != true &&
        song.duration > Duration.zero;

    // Pass 2: match saved playlist references / snapshots against locally
    // synced desktop rows in one shared index pass.
    final refCandidates = <Song>[];
    final refCandidateIds = <String>{};
    for (var i = 0; i < items.length; i++) {
      if (resolvedBySlot[i] == null &&
          canLookupOnDesktop(items[i]) &&
          refCandidateIds.add(items[i].id)) {
        refCandidates.add(items[i]);
      }
    }
    if (selectedTrackId == null &&
        canLookupOnDesktop(selected) &&
        refCandidateIds.add(selected.id)) {
      refCandidates.add(selected);
    }
    if (refCandidates.isNotEmpty) {
      final hasDesktopRows = library.songs.any(
        (song) =>
            song.sourceType == 'lokal' &&
            song.remoteServerId == serverId &&
            song.filePath?.startsWith('ghost://') != true,
      );
      if (hasDesktopRows) {
        final refIndex = preferredLibrarySongIndex(
          library.songs,
          recordingReferences: refCandidates,
        );
        for (var i = 0; i < items.length; i++) {
          if (resolvedBySlot[i] != null) continue;
          resolvedBySlot[i] = desktopIdForSong(
            song: items[i],
            index: refIndex,
            desktopServerId: serverId,
            boundDesktopId: boundDesktopId,
            phoneIdByFilePath: phoneIdByPath,
          );
        }
        selectedTrackId ??= selectedPos >= 0
            ? resolvedBySlot[selectedPos]
            : desktopIdForSong(
                song: selected,
                index: refIndex,
                desktopServerId: serverId,
                boundDesktopId: boundDesktopId,
                phoneIdByFilePath: phoneIdByPath,
              );
      }
    }

    // Pass 3: resolve remaining phone-local or unsynced playlist entries
    // against the paired desktop so the full visible playlist order is kept.
    final unresolvedSlotsBySongId = <String, List<int>>{};
    final unresolvedSongs = <Song>[];
    for (var i = 0; i < items.length; i++) {
      if (resolvedBySlot[i] != null || !canLookupOnDesktop(items[i])) continue;
      final slots = unresolvedSlotsBySongId[items[i].id];
      if (slots != null) {
        slots.add(i);
      } else {
        unresolvedSlotsBySongId[items[i].id] = [i];
        unresolvedSongs.add(items[i]);
      }
    }
    final selectedNeedsLookup =
        selectedTrackId == null &&
        canLookupOnDesktop(selected) &&
        !unresolvedSlotsBySongId.containsKey(selected.id);
    if (selectedNeedsLookup) {
      unresolvedSongs.add(selected);
    }

    if (unresolvedSongs.isNotEmpty) {
      final remoteService = ref.read(lokalRemoteServiceProvider);
      final newlyMatched = <Song, String>{};

      Future<String?> lookupSingle(Song song) async {
        final candidates = await remoteService.findDesktopTrackCandidates(
          credentials,
          song.title,
        );
        return matchedDesktopIdFromCandidates(
          selected: song,
          candidates: candidates,
          desktopServerId: serverId,
        );
      }

      if (unresolvedSongs.length == 1) {
        final only = unresolvedSongs.single;
        final matchedId = await lookupSingle(only);
        if (matchedId != null) newlyMatched[only] = matchedId;
      } else {
        final descriptors = <Map<String, dynamic>>[
          for (final song in unresolvedSongs)
            () {
              final binding = LinkSongBindings.instance.peek(
                song.id,
                filePath: song.filePath,
              );
              return <String, dynamic>{
                'title': song.title,
                'artist': song.artist,
                'album': song.album ?? '',
                'album_artist': song.albumArtist ?? '',
                'duration': song.duration.inMilliseconds / 1000,
                if (binding?.sha256 != null) 'file_hash': binding!.sha256,
              };
            }(),
        ];
        final batchIds = await remoteService.matchDesktopTracks(
          credentials,
          descriptors,
        );
        if (batchIds != null) {
          for (var i = 0; i < unresolvedSongs.length; i++) {
            final matchedId = batchIds[i];
            if (matchedId != null) {
              newlyMatched[unresolvedSongs[i]] = matchedId;
            }
          }
        } else {
          // Older desktop without /api/remote/library/tracks/match: resolve
          // the selected song and a bounded window of upcoming playlist tracks.
          final fallbackTargets = <Song>[];
          final addedIds = <String>{};
          void enqueue(Song song) {
            if (addedIds.add(song.id)) fallbackTargets.add(song);
          }
          if (selectedTrackId == null && canLookupOnDesktop(selected)) {
            enqueue(selected);
          }
          final windowStart = selectedPos >= 0 ? selectedPos + 1 : 0;
          for (var i = windowStart;
              i < items.length && fallbackTargets.length < 16;
              i++) {
            if (resolvedBySlot[i] == null && canLookupOnDesktop(items[i])) {
              enqueue(items[i]);
            }
          }
          for (final target in fallbackTargets) {
            final matchedId = await lookupSingle(target);
            if (matchedId != null) newlyMatched[target] = matchedId;
          }
        }
      }

      for (final entry in newlyMatched.entries) {
        final song = entry.key;
        final desktopId = entry.value;
        final slots = unresolvedSlotsBySongId[song.id];
        if (slots != null) {
          for (final slot in slots) {
            resolvedBySlot[slot] = desktopId;
          }
        }
        if (song.id == selected.id) {
          selectedTrackId ??= desktopId;
        }
        if (!song.isNetworkSource &&
            !song.isPending &&
            song.filePath?.isNotEmpty == true) {
          final canonicalId = phoneIdByPath[song.filePath!] ?? song.id;
          unawaited(
            LinkSongBindings.instance
                .bind(
                  canonicalId,
                  serverId: serverId,
                  remoteId: desktopId,
                  filePath: song.filePath,
                )
                .catchError((Object _) {}),
          );
        }
      }
      if (selectedTrackId == null && selectedPos >= 0) {
        selectedTrackId = resolvedBySlot[selectedPos];
      }
    }

    // Async library/credential reads cannot dispatch an obsolete selection
    // after the listener switches back to the phone or a different desktop.
    final latest = ref.read(lokalRemoteControllerProvider);
    if (!latest.controlsDesktop ||
        !latest.reachable ||
        latest.config?.origin != connection.config?.origin) {
      throw const LokalRemoteNetworkException(
        'The selected desktop changed during playback.',
      );
    }
    if (selectedTrackId == null) {
      throw const LokalRemoteProtocolException(
        'This recording has no unique, available copy on the selected desktop.',
      );
    }

    final trackIds = <String>[];
    final seen = <String>{};
    int? resolvedTrackIndex;
    for (var i = 0; i < resolvedBySlot.length; i++) {
      final id = resolvedBySlot[i];
      if (id == null) continue;
      if (preserveDuplicates) {
        if (i == playlistIndex && id == selectedTrackId) {
          resolvedTrackIndex = trackIds.length;
        }
        trackIds.add(id);
      } else if (seen.add(id)) {
        trackIds.add(id);
      }
    }
    if (preserveDuplicates) {
      if (resolvedTrackIndex == null) {
        final existing = trackIds.indexOf(selectedTrackId);
        if (existing >= 0) {
          resolvedTrackIndex = existing;
        } else {
          trackIds.insert(0, selectedTrackId);
          resolvedTrackIndex = 0;
        }
      }
    } else if (seen.add(selectedTrackId)) {
      trackIds.insert(0, selectedTrackId);
    }
    return DesktopLibrarySelection(
      trackId: selectedTrackId,
      trackIds: trackIds,
      trackIndex: resolvedTrackIndex,
    );
  }

  Song? _lastTrackedSong;
  int _lastTrackedPositionSeconds = 0;
  int _lastTrackedDurationSeconds = 0;

  /// Accumulated actual listen time for the current track (ignores seeks).
  int _accumulatedListenSeconds = 0;

  /// Expose accumulated listen seconds for lifecycle hooks (e.g. app pause).
  int get accumulatedListenSeconds => _accumulatedListenSeconds;

  @override
  PlayerState build() {
    _service = ref.watch(playerServiceProvider);
    _service.linkedDesktopAvailable = (song) =>
        ref.read(lokalSongAvailableProvider(song).future);

    // Sync initial state from service
    final initial = PlayerState(
      currentSong: _service.currentSongNotifier.value,
      isPlaying: _service.isPlayingNotifier.value,
      isBuffering: !_service.isCasting && _service.isBufferingNotifier.value,
      position: _service.positionNotifier.value,
      duration: _service.durationNotifier.value,
      bufferedPosition: _service.bufferedPositionNotifier.value,
      isShuffle: _service.isShuffleNotifier.value,
      shuffleMode: _service.shuffleModeNotifier.value,
      loopMode: _service.loopModeNotifier.value,
      playbackSpeed: _service.playbackSpeedNotifier.value,
      sleepTimerRemaining: _service.sleepTimerRemainingNotifier.value,
      queue: _service.queueNotifier.value,
      upNext: _service.upNextNotifier.value,
      autoplayUpNext: _service.autoplayQueueNotifier.value,
      playlist: _service.playlist,
      currentIndex: _service.currentIndexNotifier.value,
    );

    DateTime lastPositionSync = DateTime.now();
    const positionThrottle = Duration(milliseconds: 250);

    // Listen to ValueNotifiers and update state (except position/bufferedPosition)
    void syncState() {
      if (ref.read(lokalRemoteControllerProvider).controlsDesktop) return;
      final latestSong = _service.currentSongNotifier.value;
      final latestDurationSeconds = _service.durationNotifier.value.inSeconds;

      if (_lastTrackedSong != null && latestSong?.id != _lastTrackedSong!.id) {
        _handleTrackEnded(
          endedSong: _lastTrackedSong!,
          listenedSeconds: _accumulatedListenSeconds,
          trackDurationSeconds: _lastTrackedDurationSeconds,
        );
      }

      if (latestSong != null && latestSong.id != _lastTrackedSong?.id) {
        _handleTrackStarted(latestSong);
        _accumulatedListenSeconds = 0;
        _lastTrackedPositionSeconds = _service.positionNotifier.value.inSeconds;
      }

      final isSameTrack =
          latestSong != null && latestSong.id == _lastTrackedSong?.id;

      // Latch duration to highest value for the same track. During gapless
      // transitions the player may briefly reset duration to 0 before the
      // song notifier fires, which would wipe the stored value.
      if (!isSameTrack) {
        _lastTrackedDurationSeconds = latestDurationSeconds;
      } else if (latestDurationSeconds > _lastTrackedDurationSeconds) {
        _lastTrackedDurationSeconds = latestDurationSeconds;
      }

      _lastTrackedSong = latestSong;

      state = state.copyWith(
        currentSong: latestSong,
        isPlaying: _service.isPlayingNotifier.value,
        isBuffering: !_service.isCasting && _service.isBufferingNotifier.value,
        position: _service.positionNotifier.value,
        duration: _service.durationNotifier.value,
        bufferedPosition: _service.bufferedPositionNotifier.value,
        isShuffle: _service.isShuffleNotifier.value,
        shuffleMode: _service.shuffleModeNotifier.value,
        loopMode: _service.loopModeNotifier.value,
        playbackSpeed: _service.playbackSpeedNotifier.value,
        sleepTimerRemaining: _service.sleepTimerRemainingNotifier.value,
        queue: _service.queueNotifier.value,
        upNext: _service.upNextNotifier.value,
        autoplayUpNext: _service.autoplayQueueNotifier.value,
        playlist: _service.playlist,
        currentIndex: _service.currentIndexNotifier.value,
        clearSong: _service.currentSongNotifier.value == null,
        clearSleepTimer: _service.sleepTimerRemainingNotifier.value == null,
      );
    }

    void syncPosition() {
      if (ref.read(lokalRemoteControllerProvider).controlsDesktop) return;
      final latestPosition = _service.positionNotifier.value;
      final latestPositionSeconds = latestPosition.inSeconds;
      final latestSong = _service.currentSongNotifier.value;
      final latestDurationSeconds = _service.durationNotifier.value.inSeconds;

      final isSameTrack =
          latestSong != null && latestSong.id == _lastTrackedSong?.id;

      if (isSameTrack) {
        // Accumulate actual listen time: only count small position deltas
        // (≤ 3s) as real playback. Larger jumps indicate seeks.
        final delta = latestPositionSeconds - _lastTrackedPositionSeconds;
        if (delta > 0 && delta <= 3) {
          _accumulatedListenSeconds += delta;
        }

        final positionAdvanced =
            latestPositionSeconds > _lastTrackedPositionSeconds;
        if (positionAdvanced && !latestSong.isExternal) {
          unawaited(
            ref
                .read(lastFmScrobbleProvider.notifier)
                .onPlaybackProgress(
                  artist: latestSong.artist,
                  track: latestSong.title,
                  album: latestSong.album,
                  albumArtist: null,
                  listenedSeconds: _accumulatedListenSeconds,
                  trackDurationSeconds: latestDurationSeconds,
                ),
          );
        }
      }

      _lastTrackedPositionSeconds = latestPositionSeconds;

      final now = DateTime.now();
      if (now.difference(lastPositionSync) > positionThrottle) {
        lastPositionSync = now;
        state = state.copyWith(
          position: latestPosition,
          bufferedPosition: _service.bufferedPositionNotifier.value,
        );
      }
    }

    PlayerState desktopState(
      PlayerState current,
      LokalRemoteControllerState next,
    ) {
      final remote = next.snapshot;
      if (remote == null) {
        // The PC target takes ownership immediately, even if its first
        // state snapshot is still connecting. Never flash the last mobile
        // recording in either player during this handoff.
        return current.copyWith(
          clearSong: true,
          isPlaying: false,
          isBuffering: false,
          isShuffle: false,
          shuffleMode: ShuffleMode.off,
          loopMode: LoopMode.off,
          upNext: const [],
          autoplayUpNext: const [],
          position: Duration.zero,
          duration: Duration.zero,
          queue: const [],
          playlist: const [],
          currentIndex: -1,
        );
      }
      Song convert(LokalRemoteTrack track, {bool current = false}) =>
          songFromDesktopRemoteTrack(
            track,
            artworkPath: current ? next.remoteArtworkPath : null,
            artworkServerId: next.artworkServerId,
          );
      final desktopQueue = remote.queue.map(convert).toList(growable: false);
      final resolvedIndex = resolveDesktopQueueIndex(remote);
      final upcoming = resolvedIndex >= 0
          ? desktopQueue.sublist(resolvedIndex + 1)
          : desktopQueue;
      return current.copyWith(
        currentSong: remote.currentTrack == null
            ? null
            : convert(remote.currentTrack!, current: true),
        clearSong: remote.currentTrack == null,
        isPlaying: remote.isPlaying,
        isBuffering: false,
        position: Duration(milliseconds: (remote.progress * 1000).round()),
        duration: Duration(milliseconds: (remote.duration * 1000).round()),
        isShuffle: remote.shuffle,
        shuffleMode: remote.shuffle ? ShuffleMode.songs : ShuffleMode.off,
        loopMode: remote.repeat == 'one'
            ? LoopMode.one
            : remote.repeat == 'all'
            ? LoopMode.all
            : LoopMode.off,
        // Desktop reports the full active play order (already shuffled when
        // shuffle is on) plus currentIndex. Split it into playlist/currentIndex/
        // upNext just like local playback so Up Next shows only upcoming songs,
        // and keep manual `queue` empty so reaching the final track never falls
        // back to QueueList's manualOnly branch.
        queue: const [],
        upNext: upcoming,
        autoplayUpNext: const [],
        playlist: desktopQueue,
        currentIndex: resolvedIndex,
      );
    }

    ref.listen(lokalRemoteControllerProvider, (previous, next) {
      if (next.controlsDesktop) {
        state = desktopState(state, next);
      } else if (previous?.controlsDesktop == true) {
        syncState();
      }
    });

    // Add listeners
    _service.currentSongNotifier.addListener(syncState);
    _service.isPlayingNotifier.addListener(syncState);
    _service.isBufferingNotifier.addListener(syncState);
    _service.positionNotifier.addListener(syncPosition);
    _service.durationNotifier.addListener(syncState);
    _service.bufferedPositionNotifier.addListener(syncPosition);
    _service.isShuffleNotifier.addListener(syncState);
    _service.shuffleModeNotifier.addListener(syncState);
    _service.loopModeNotifier.addListener(syncState);
    _service.playbackSpeedNotifier.addListener(syncState);
    _service.sleepTimerRemainingNotifier.addListener(syncState);
    _service.queueNotifier.addListener(syncState);
    _service.upNextNotifier.addListener(syncState);
    _service.autoplayQueueNotifier.addListener(syncState);
    _service.currentIndexNotifier.addListener(syncState);

    // Cleanup listeners when provider is disposed
    ref.onDispose(() {
      _service.currentSongNotifier.removeListener(syncState);
      _service.isPlayingNotifier.removeListener(syncState);
      _service.isBufferingNotifier.removeListener(syncState);
      _service.positionNotifier.removeListener(syncPosition);
      _service.durationNotifier.removeListener(syncState);
      _service.bufferedPositionNotifier.removeListener(syncPosition);
      _service.isShuffleNotifier.removeListener(syncState);
      _service.shuffleModeNotifier.removeListener(syncState);
      _service.loopModeNotifier.removeListener(syncState);
      _service.playbackSpeedNotifier.removeListener(syncState);
      _service.sleepTimerRemainingNotifier.removeListener(syncState);
      _service.queueNotifier.removeListener(syncState);
      _service.upNextNotifier.removeListener(syncState);
      _service.autoplayQueueNotifier.removeListener(syncState);
      _service.currentIndexNotifier.removeListener(syncState);
    });

    final connection = ref.read(lokalRemoteControllerProvider);
    return connection.controlsDesktop
        ? desktopState(initial, connection)
        : initial;
  }

  void _handleTrackStarted(Song song) {
    if (song.isExternal) {
      return;
    }
    unawaited(
      ref
          .read(lastFmScrobbleProvider.notifier)
          .onTrackStarted(
            artist: song.artist,
            track: song.title,
            album: song.album,
            albumArtist: null,
            durationSeconds: song.duration.inSeconds,
          )
          .catchError((e) => devLog('[LastFm] onTrackStarted error: $e')),
    );
    unawaited(
      ref
          .read(listenBrainzScrobbleProvider.notifier)
          .onTrackStarted(
            artist: song.artist,
            track: song.title,
            album: song.album,
            albumArtist: null,
            durationSeconds: song.duration.inSeconds,
          )
          .catchError((e) => devLog('[ListenBrainz] onTrackStarted error: $e')),
    );
  }

  void _handleTrackEnded({
    required Song endedSong,
    required int listenedSeconds,
    required int trackDurationSeconds,
  }) {
    if (endedSong.isExternal) {
      return;
    }
    unawaited(
      ref
          .read(lastFmScrobbleProvider.notifier)
          .onTrackEnded(
            artist: endedSong.artist,
            track: endedSong.title,
            album: endedSong.album,
            albumArtist: null,
            listenedSeconds: listenedSeconds,
            trackDurationSeconds: trackDurationSeconds,
          )
          .catchError((e) => devLog('[LastFm] onTrackEnded error: $e')),
    );
    unawaited(
      ref
          .read(listenBrainzScrobbleProvider.notifier)
          .onTrackEnded(
            artist: endedSong.artist,
            track: endedSong.title,
            album: endedSong.album,
            albumArtist: null,
            listenedSeconds: listenedSeconds,
            trackDurationSeconds: trackDurationSeconds,
          )
          .catchError((e) => devLog('[ListenBrainz] onTrackEnded error: $e')),
    );
  }

  /// Play a song, optionally with a playlist context.
  Future<void> play(
    Song song, {
    List<Song>? playlist,
    int? playlistIndex,
    PlaybackContext? context,
  }) async {
    final desktop = _desktop;
    if (desktop != null) {
      final selection = await _resolveDesktopSelection(
        song,
        playlist: playlist,
        playlistIndex: playlistIndex,
      );
      await desktop.playLibrarySelection(selection);
      return;
    }
    await _service.play(
      song,
      playlist: playlist,
      playlistIndex: playlistIndex,
      context: context,
    );
  }

  /// Toggle play/pause.
  Future<void> togglePlayPause() async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.command('togglePlay', null);
      return;
    }
    await _service.togglePlayPause();
  }

  /// Pause playback.
  Future<void> pause() async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.pause();
      return;
    }
    await _service.pause();
  }

  /// Resume playback.
  Future<void> resume() async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.resume();
      return;
    }
    await _service.resume();
  }

  /// Seek to a position.
  Future<void> seek(Duration position) async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.seek(position);
      return;
    }
    await _service.seek(position);
  }

  /// Skip to next song.
  Future<void> next() async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.next();
      return;
    }
    await _service.next();
  }

  /// Skip to previous song.
  /// [allowRestart] true = button behavior (restart if >3s), false = swipe/slide (always previous track)
  Future<void> previous({bool allowRestart = true}) async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.previous();
      return;
    }
    await _service.previous(allowRestart: allowRestart);
  }

  Future<void> previousBySwipe() async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.previous();
      return;
    }
    await _service.previousBySwipe();
  }

  /// Toggle shuffle mode.
  Future<void> toggleShuffle() async {
    final desktop = _desktop;
    if (desktop != null) {
      final snapshot = ref.read(lokalRemoteControllerProvider).snapshot;
      await desktop.command('setShuffle', !(snapshot?.shuffle ?? false));
      return;
    }
    await _service.toggleShuffle();
  }

  Future<int> addToQueue(Song song) async {
    final desktop = _desktop;
    if (desktop != null) {
      final selection = await _resolveDesktopSelection(song);
      final insertIndex =
          ref.read(lokalRemoteControllerProvider).snapshot?.queue.length ??
          state.playlist.length;
      await desktop.queueDesktopTrack(selection.trackId);
      return insertIndex;
    }
    return _service.addToQueue(song);
  }

  Future<void> playFromQueueIndex(int index) async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.command('playQueueIndex', index);
      return;
    }
    await _service.playFromQueueIndex(index);
  }

  /// Plays any slot in the existing context without rebuilding the queue.
  Future<void> playFromPlaylistIndex(int index) async {
    final desktop = _desktop;
    if (desktop != null) {
      if (index < 0) return;
      await desktop.command('playQueueIndex', index);
      return;
    }
    await _service.playFromPlaylistIndex(index);
  }

  Future<void> playFromUpNextIndex(int index) async {
    final desktop = _desktop;
    if (desktop != null) {
      final target = _desktopCurrentIndex() + 1 + index;
      if (target < 0) return;
      await desktop.command('playQueueIndex', target);
      return;
    }
    await _service.playFromUpNextIndex(index);
  }

  Future<void> playFromAutoplayIndex(int index) async {
    await _service.playFromAutoplayIndex(index);
  }

  Future<void> clearQueue() async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.command('clearQueue', null);
      return;
    }
    await _service.clearQueue();
  }

  Future<void> removeFromQueue(int index) async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.removeFromQueue(index);
      return;
    }
    await _service.removeFromQueue(index);
  }

  Future<void> moveQueueItem(int oldIndex, int newIndex) async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.reorderQueue(oldIndex, newIndex);
      return;
    }
    await _service.moveQueueItem(oldIndex, newIndex);
  }

  Future<void> moveQueueItemToNext(int index) async {
    final desktop = _desktop;
    if (desktop != null) {
      final remoteIndex = _desktopCurrentIndex();
      await desktop.reorderQueue(index, remoteIndex + 1);
      return;
    }
    await _service.moveQueueItemToNext(index);
  }

  Future<void> moveUpNextItem(int oldIndex, int newIndex) async {
    final desktop = _desktop;
    if (desktop != null) {
      final base = _desktopCurrentIndex() + 1;
      await desktop.reorderQueue(base + oldIndex, base + newIndex);
      return;
    }
    await _service.moveUpNextItem(oldIndex, newIndex);
  }

  Future<void> clearAllUpcoming() async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.command('clearQueue', null);
      return;
    }
    await _service.clearAllUpcoming();
  }

  Future<void> removeFromUpNext(int upNextIndex) async {
    final desktop = _desktop;
    if (desktop != null) {
      final target = _desktopCurrentIndex() + 1 + upNextIndex;
      if (target < 0) return;
      await desktop.removeFromQueue(target);
      return;
    }
    await _service.removeFromUpNext(upNextIndex);
  }

  /// Toggle loop mode (quick cycle: off → all → one).
  void toggleLoopMode() {
    final desktop = _desktop;
    if (desktop != null) {
      final repeat = ref.read(lokalRemoteControllerProvider).snapshot?.repeat;
      unawaited(
        desktop.command(
          'setRepeat',
          repeat == 'all'
              ? 'one'
              : repeat == 'one'
              ? 'none'
              : 'all',
        ),
      );
      return;
    }
    unawaited(_service.toggleLoopMode());
  }

  /// Set a specific loop mode.
  Future<void> setLoopMode(LoopMode mode) async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.command(
        'setRepeat',
        mode == LoopMode.one
            ? 'one'
            : mode == LoopMode.all
            ? 'all'
            : 'none',
      );
      return;
    }
    await _service.setLoopMode(mode);
  }

  /// Set a specific shuffle mode.
  Future<void> setShuffleMode(ShuffleMode mode) async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.command('setShuffle', mode != ShuffleMode.off);
      return;
    }
    await _service.setShuffleMode(mode);
  }

  /// Set A-B repeat point A at current position.
  void setAbRepeatA() {
    _service.setAbRepeatA();
  }

  /// Set A-B repeat point B at current position.
  void setAbRepeatB() {
    _service.setAbRepeatB();
  }

  /// Clear A-B repeat.
  void clearAbRepeat() {
    _service.clearAbRepeat();
  }

  /// Set playback speed.
  Future<void> setPlaybackSpeed(double speed) async {
    await _service.setPlaybackSpeed(speed);
  }

  /// Cycle through playback speeds.
  Future<void> cyclePlaybackSpeed() async {
    await _service.cyclePlaybackSpeed();
  }

  /// Set a sleep timer.
  void setSleepTimer(Duration duration) {
    _service.setSleepTimer(duration);
  }

  /// Cancel the sleep timer.
  void cancelSleepTimer() {
    _service.cancelSleepTimer();
  }

  /// Set volume (0.0 to 1.0).
  Future<void> setVolume(double volume) async {
    final desktop = _desktop;
    if (desktop != null) {
      await desktop.setVolume(volume);
      return;
    }
    await _service.setVolume(volume);
  }

  /// Sync UI state with the actual engine playback state.
  void syncNow() {
    _service.syncNow();
  }
}

/// Main player state provider.
final playerProvider = NotifierProvider<PlayerNotifier, PlayerState>(
  PlayerNotifier.new,
);

// ============================================================================
// Convenience selectors for granular rebuilds
// ============================================================================

/// Current song selector.
///
/// Selects a structural tuple of identity and display fields instead of
/// watching all of `playerProvider`, so playback position ticks never trigger
/// rebuild cascades while in-place updates (such as album-art rewrites via
/// `syncAlbumArtPaths` or tag edits) still re-emit.
final currentSongProvider = Provider<Song?>((ref) {
  final key = ref.watch(
    playerProvider.select((state) {
      final song = state.currentSong;
      if (song == null) return null;
      return (
        song.id,
        song.albumArt,
        song.title,
        song.artist,
        song.album,
        song.filePath,
      );
    }),
  );
  if (key == null) return null;
  return ref.read(playerProvider).currentSong;
});

/// Is playing selector.
final isPlayingProvider = Provider<bool>((ref) {
  return ref.watch(playerProvider.select((state) => state.isPlaying));
});

final queueProvider = Provider<List<Song>>((ref) {
  return ref.watch(playerProvider.select((state) => state.queue));
});

final upNextProvider = Provider<List<Song>>((ref) {
  return ref.watch(playerProvider.select((state) => state.upNext));
});

/// Preview of Autoplay tracks beyond the explicit queue. Not part of the
/// reorderable manual queue until the first suggestion starts playing.
final autoplayUpNextProvider = Provider<List<Song>>((ref) {
  return ref.watch(playerProvider.select((state) => state.autoplayUpNext));
});

/// Position selector - updates frequently during playback.
final positionProvider = Provider<Duration>((ref) {
  return ref.watch(playerProvider.select((state) => state.position));
});

/// Duration selector.
final durationProvider = Provider<Duration>((ref) {
  return ref.watch(playerProvider.select((state) => state.duration));
});

/// Progress selector (0.0 to 1.0).
final progressProvider = Provider<double>((ref) {
  return ref.watch(playerProvider.select((state) => state.progress));
});

/// Shuffle mode selector.
final isShuffleProvider = Provider<bool>((ref) {
  return ref.watch(playerProvider.select((state) => state.isShuffle));
});

/// Loop mode selector.
final loopModeProvider = Provider<LoopMode>((ref) {
  return ref.watch(playerProvider.select((state) => state.loopMode));
});

/// Playback speed selector.
final playbackSpeedProvider = Provider<double>((ref) {
  return ref.watch(playerProvider.select((state) => state.playbackSpeed));
});

/// Shuffle mode selector (full enum).
final shuffleModeProvider = Provider<ShuffleMode>((ref) {
  return ref.watch(playerProvider.select((state) => state.shuffleMode));
});

/// Sleep timer remaining selector.
final sleepTimerRemainingProvider = Provider<Duration?>((ref) {
  return ref.watch(playerProvider.select((state) => state.sleepTimerRemaining));
});
