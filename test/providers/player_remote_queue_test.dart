import 'dart:convert';

import 'package:flick/core/theme/lokal_theme.dart';
import 'package:flick/core/theme/lokal_tokens.dart';
import 'package:flick/features/queue/screens/queue_screen.dart';
import 'package:flick/models/lokal_remote_state.dart';
import 'package:flick/models/song.dart';
import 'package:flick/providers/lokal_remote_provider.dart';
import 'package:flick/providers/player_provider.dart';
import 'package:flick/providers/songs_provider.dart';
import 'package:flick/services/link/link_song_bindings.dart';
import 'package:flick/services/lokal_remote_credentials_store.dart';
import 'package:flick/services/lokal_remote_service.dart';
import 'package:flick/services/player_service.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';

final _credentials = LokalRemoteCredentials(
  origin: Uri.parse('http://desktop:3421'),
  desktopId: 'paired-desktop',
  remoteToken: 'test-token',
);

class _Credentials extends SecureLokalRemoteCredentialsStore {
  @override
  Future<LokalRemoteCredentials?> read() async => _credentials;
}

class _Phone extends Fake implements PlayerService {
  @override
  Future<bool> Function(Song)? linkedDesktopAvailable;
  @override
  bool get isCasting => false;
  @override
  final currentSongNotifier = ValueNotifier<Song?>(null);
  @override
  final isPlayingNotifier = ValueNotifier(false);
  @override
  final isBufferingNotifier = ValueNotifier(false);
  @override
  final positionNotifier = ValueNotifier(Duration.zero);
  @override
  final durationNotifier = ValueNotifier(Duration.zero);
  @override
  final bufferedPositionNotifier = ValueNotifier(Duration.zero);
  @override
  final isShuffleNotifier = ValueNotifier(false);
  @override
  final shuffleModeNotifier = ValueNotifier(ShuffleMode.off);
  @override
  final loopModeNotifier = ValueNotifier(LoopMode.off);
  @override
  final playbackSpeedNotifier = ValueNotifier(1.0);
  @override
  final sleepTimerRemainingNotifier = ValueNotifier<Duration?>(null);
  @override
  final queueNotifier = ValueNotifier(<Song>[]);
  @override
  final upNextNotifier = ValueNotifier(<Song>[]);
  @override
  final autoplayQueueNotifier = ValueNotifier(<Song>[]);
  @override
  final currentIndexNotifier = ValueNotifier(-1);
  @override
  List<Song> get playlist => const [];
}

class _Remote extends LokalRemoteController {
  _Remote({this.initialSnapshot});

  final LokalRemoteSnapshot? initialSnapshot;
  final commands = <(String, Object?)>[];

  @override
  LokalRemoteControllerState build() => LokalRemoteControllerState(
    config: LokalRemoteConfig.fromCredentials(_credentials),
    status: LokalRemoteConnectionStatus.connected,
    controlsDesktop: true,
    artworkServerId: 7,
    snapshot: initialSnapshot,
  );

  void publishSnapshot(LokalRemoteSnapshot snapshot) {
    state = state.copyWith(snapshot: snapshot);
  }

  @override
  Future<void> sendRawCommand(String action, [Object? value]) async {
    commands.add((action, value));
  }
}

class _Library extends SongsNotifier {
  _Library(this.songs);
  final List<Song> songs;

  @override
  Future<SongsState> build() async => SongsState(songs: songs);
}

// Exercise the real queue routing without starting the phone audio engine.
// Falling through to local addToQueue fails because _service is uninitialized.
class _Player extends PlayerNotifier {
  @override
  PlayerState build() => const PlayerState();
}

LokalRemoteTrack _remoteTrack(String id) => LokalRemoteTrack(
  id: id,
  title: 'Track $id',
  artist: 'Artist $id',
  album: 'Album',
  duration: 180,
);

LokalRemoteSnapshot _queueSnapshot({
  required List<String> ids,
  required int currentIndex,
  String? currentTrackId,
  bool shuffle = false,
}) {
  final tracks = [for (final id in ids) _remoteTrack(id)];
  final resolvedId = currentTrackId ??
      (currentIndex >= 0 && currentIndex < ids.length ? ids[currentIndex] : null);
  return LokalRemoteSnapshot(
    connected: true,
    isPlaying: true,
    progress: 12,
    duration: 180,
    volume: 0.8,
    repeat: 'none',
    shuffle: shuffle,
    currentTrack: resolvedId == null ? null : _remoteTrack(resolvedId),
    updatedAt: 100,
    queue: tracks,
    currentIndex: currentIndex,
  );
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    LinkSongBindings.instance.resetForTesting();
  });

  const reference = Song(
    id: 'pending:playlist:saved',
    title: 'Shared recording',
    artist: 'Artist',
    album: 'Album',
    duration: Duration(seconds: 180),
    fileType: 'FLAC',
    sourcePackage: Song.pendingSourcePackage,
  );
  final local = Song(
    id: 'rescanned-phone-id',
    title: reference.title,
    artist: reference.artist,
    album: reference.album,
    duration: reference.duration,
    fileType: reference.fileType,
    filePath: '/music/shared.flac',
  );
  final pc = local.copyWith(
    id: 'desktop-row',
    filePath: 'lokal://7/pc-id',
    sourceType: 'lokal',
    remoteId: 'pc-id',
    remoteServerId: 7,
  );

  for (final synced in [true, false]) {
    test(
      'playlist add routes to desktop with synced library=$synced',
      () async {
        final remote = _Remote();
        var lookups = 0;
        final service = LokalRemoteService(
          client: MockClient((request) async {
            expect(synced, isFalse);
            expect(request.url.path, '/api/remote/library/tracks');
            expect(request.headers['x-remote-token'], 'test-token');
            lookups++;
            return http.Response(
              jsonEncode({
                'items': [
                  {
                    'id': 'pc-id',
                    'title': reference.title,
                    'artist': reference.artist,
                    'album': reference.album,
                    'duration': 180,
                  },
                ],
                'hasMore': false,
              }),
              200,
            );
          }),
        );
        final container = ProviderContainer(
          overrides: [
            playerProvider.overrideWith(_Player.new),
            songsProvider.overrideWith(() => _Library([local, if (synced) pc])),
            lokalRemoteControllerProvider.overrideWith(() => remote),
            lokalRemoteCredentialsStoreProvider.overrideWithValue(
              _Credentials(),
            ),
            lokalRemoteServiceProvider.overrideWithValue(service),
          ],
        );
        addTearDown(container.dispose);
        addTearDown(service.close);

        await container.read(playerProvider.notifier).addToQueue(reference);

        expect(remote.commands.single.$1, 'queueTracks');
        expect(remote.commands.single.$2, {
          'trackIds': ['pc-id'],
        });
        expect(lookups, synced ? 0 : 1);
      },
    );
  }

  test(
    'desktop remote splits queue into previous and upNext with shuffle off and on',
    () async {
      final phone = _Phone();
      final remote = _Remote(
        initialSnapshot: _queueSnapshot(
          ids: ['A', 'B', 'C', 'D', 'E'],
          currentIndex: 2,
          shuffle: false,
        ),
      );
      final container = ProviderContainer(
        overrides: [
          playerServiceProvider.overrideWithValue(phone),
          lokalRemoteControllerProvider.overrideWith(() => remote),
        ],
      );
      addTearDown(container.dispose);

      var state = container.read(playerProvider);
      expect(state.currentSong?.id, 'desktop:C');
      expect(state.currentIndex, 2);
      expect(state.playlist.map((s) => s.id), [
        'desktop:A',
        'desktop:B',
        'desktop:C',
        'desktop:D',
        'desktop:E',
      ]);
      expect(state.upNext.map((s) => s.id), ['desktop:D', 'desktop:E']);
      expect(state.queue, isEmpty);

      // Shuffle on: desktop sends shuffleQueue with current song at index 0.
      remote.publishSnapshot(
        _queueSnapshot(
          ids: ['C', 'E', 'A', 'D', 'B'],
          currentIndex: 0,
          shuffle: true,
        ),
      );
      state = container.read(playerProvider);
      expect(state.isShuffle, isTrue);
      expect(state.currentSong?.id, 'desktop:C');
      expect(state.currentIndex, 0);
      expect(state.upNext.map((s) => s.id), [
        'desktop:E',
        'desktop:A',
        'desktop:D',
        'desktop:B',
      ]);
      expect(state.queue, isEmpty);

      // Final track: upNext and queue are both empty (never falls back to whole queue).
      remote.publishSnapshot(
        _queueSnapshot(
          ids: ['C', 'E', 'A', 'D', 'B'],
          currentIndex: 4,
          shuffle: true,
        ),
      );
      state = container.read(playerProvider);
      expect(state.currentSong?.id, 'desktop:B');
      expect(state.currentIndex, 4);
      expect(state.upNext, isEmpty);
      expect(state.queue, isEmpty);

      // Stale currentIndex after reorder falls back to currentTrack.id.
      remote.publishSnapshot(
        _queueSnapshot(
          ids: ['C', 'A', 'D', 'E', 'B'],
          currentIndex: 0,
          currentTrackId: 'D',
          shuffle: true,
        ),
      );
      state = container.read(playerProvider);
      expect(state.currentIndex, 2);
      expect(state.upNext.map((s) => s.id), ['desktop:E', 'desktop:B']);
    },
  );

  test(
    'desktop remote queue actions translate upNext and previous indices to desktop slots',
    () async {
      final phone = _Phone();
      final remote = _Remote(
        initialSnapshot: _queueSnapshot(
          ids: ['A', 'B', 'C', 'D', 'E'],
          currentIndex: 2,
          shuffle: true,
        ),
      );
      final container = ProviderContainer(
        overrides: [
          playerServiceProvider.overrideWithValue(phone),
          lokalRemoteControllerProvider.overrideWith(() => remote),
        ],
      );
      addTearDown(container.dispose);

      final notifier = container.read(playerProvider.notifier);
      await notifier.playFromUpNextIndex(1); // E is at index 4
      await notifier.playFromPlaylistIndex(0); // A is at index 0
      await notifier.removeFromUpNext(0); // D is at index 3
      await notifier.moveUpNextItem(0, 1); // move D(3) -> E(4)
      await notifier.clearAllUpcoming();

      expect(
        [for (final c in remote.commands) [c.$1, c.$2]],
        [
          ['playQueueIndex', 4],
          ['playQueueIndex', 0],
          ['removeFromQueue', {'index': 3}],
          ['reorderQueue', {'from': 3, 'to': 4}],
          ['clearQueue', null],
        ],
      );
    },
  );

  testWidgets(
    'QueueList controlling desktop displays only upcoming tracks under Up Next and previous tracks under Previous',
    (tester) async {
      final phone = _Phone();
      final remote = _Remote(
        initialSnapshot: _queueSnapshot(
          ids: ['A', 'B', 'C', 'D', 'E'],
          currentIndex: 2,
          shuffle: false,
        ),
      );
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            playerServiceProvider.overrideWithValue(phone),
            lokalRemoteControllerProvider.overrideWith(() => remote),
          ],
          child: MaterialApp(
            theme: LokalTheme.build(LokalTokens.themes[LokalThemeId.dark]!),
            home: const Scaffold(body: QueueList()),
          ),
        ),
      );
      await tester.pumpAndSettle();

      // Now playing is C; Up Next shows ONLY D and E, never A, B, or a duplicate C.
      expect(find.text('Track C'), findsOneWidget);
      expect(find.text('Track D'), findsOneWidget);
      expect(find.text('Track E'), findsOneWidget);
      expect(find.text('Track A'), findsNothing);
      expect(find.text('Track B'), findsNothing);

      // Tapping E (2nd item in Up Next) jumps to desktop index 4.
      await tester.tap(find.text('Track E'));
      await tester.pump();
      expect(remote.commands.last, ('playQueueIndex', 4));

      // Expanding Previous in queue shows B and A; tapping A jumps to desktop index 0.
      await tester.tap(find.byKey(const ValueKey('queue-previous-toggle')));
      await tester.pumpAndSettle();
      expect(find.text('Track B'), findsOneWidget);
      expect(find.text('Track A'), findsOneWidget);
      await tester.tap(find.text('Track A'));
      await tester.pump();
      expect(remote.commands.last, ('playQueueIndex', 0));
    },
  );

  test(
    'selecting a song in a mobile playlist resolves all shared songs in exact visible order',
    () async {
      final phone = _Phone();
      final remote = _Remote();
      final song0 = Song(
        id: 'local-0',
        title: 'Track Zero',
        artist: 'Artist 0',
        album: 'Album',
        duration: const Duration(seconds: 200),
        fileType: 'FLAC',
        filePath: '/music/0.flac',
      );
      // Local file in library whose ID differs from offline-resolved playlist entry ID.
      final song1Library = Song(
        id: 'local-1',
        title: 'Track One',
        artist: 'Artist 1',
        album: 'Album',
        duration: const Duration(seconds: 210),
        fileType: 'FLAC',
        filePath: '/music/1.flac',
      );
      final song1DesktopRow = song1Library.copyWith(
        id: 'desktop-row-1',
        filePath: 'lokal://7/pc-1',
        sourceType: 'lokal',
        remoteId: 'pc-1',
        remoteServerId: 7,
      );
      // OfflineCollectionIndex.resolve keeps playlist's stored reference ID with local filePath.
      final song1InPlaylist = song1Library.copyWith(id: 'online-link:track-1');
      final song2 = Song(
        id: 'local-2',
        title: 'Track Two',
        artist: 'Artist 2',
        album: 'Album',
        duration: const Duration(seconds: 220),
        fileType: 'FLAC',
        filePath: '/music/2.flac',
      );
      await LinkSongBindings.instance.bind(
        song2.id,
        serverId: 7,
        remoteId: 'pc-2',
        filePath: song2.filePath,
      );
      final song3 = Song(
        id: 'local-3',
        title: 'Track Three',
        artist: 'Artist 3',
        album: 'Album',
        duration: const Duration(seconds: 230),
        fileType: 'FLAC',
        filePath: '/music/3.flac',
      );

      var batchCalls = 0;
      final service = LokalRemoteService(
        client: MockClient((request) async {
          expect(request.method, 'POST');
          expect(request.url.path, '/api/remote/library/tracks/match');
          batchCalls++;
          final body = jsonDecode(request.body) as Map<String, dynamic>;
          final tracks = body['tracks'] as List;
          // Only song0 and song3 needed desktop lookup; song1 (filePath dedup)
          // and song2 (LinkSongBindings) resolved locally.
          expect(tracks.map((t) => (t as Map)['title']).toList(), [
            'Track Zero',
            'Track Three',
          ]);
          return http.Response(
            jsonEncode({
              'trackIds': ['pc-0', 'pc-3'],
            }),
            200,
          );
        }),
      );

      final container = ProviderContainer(
        overrides: [
          playerServiceProvider.overrideWithValue(phone),
          songsProvider.overrideWith(
            () => _Library([song0, song1Library, song1DesktopRow, song2, song3]),
          ),
          lokalRemoteControllerProvider.overrideWith(() => remote),
          lokalRemoteCredentialsStoreProvider.overrideWithValue(_Credentials()),
          lokalRemoteServiceProvider.overrideWithValue(service),
        ],
      );
      addTearDown(container.dispose);
      addTearDown(service.close);

      final playlist = [song0, song1InPlaylist, song2, song3];
      await container
          .read(playerProvider.notifier)
          .play(song1InPlaylist, playlist: playlist, playlistIndex: 1);

      expect(batchCalls, 1);
      expect(remote.commands.single.$1, 'playLibraryTrack');
      expect(remote.commands.single.$2, {
        'trackId': 'pc-1',
        'trackIds': ['pc-0', 'pc-1', 'pc-2', 'pc-3'],
        'trackIndex': 1,
      });
    },
  );

  test(
    'selecting a song in a mobile playlist falls back cleanly on older desktops without batch match',
    () async {
      final phone = _Phone();
      final remote = _Remote();
      final s0 = Song(
        id: 'p0',
        title: 'First Song',
        artist: 'Singer',
        album: 'Record',
        duration: const Duration(seconds: 180),
        fileType: 'FLAC',
        filePath: '/music/p0.flac',
      );
      final s1 = Song(
        id: 'p1',
        title: 'Second Song',
        artist: 'Singer',
        album: 'Record',
        duration: const Duration(seconds: 190),
        fileType: 'FLAC',
        filePath: '/music/p1.flac',
      );
      final s2 = Song(
        id: 'p2',
        title: 'Third Song',
        artist: 'Singer',
        album: 'Record',
        duration: const Duration(seconds: 200),
        fileType: 'FLAC',
        filePath: '/music/p2.flac',
      );

      final service = LokalRemoteService(
        client: MockClient((request) async {
          if (request.url.path == '/api/remote/library/tracks/match') {
            return http.Response('Not Found', 404);
          }
          expect(request.url.path, '/api/remote/library/tracks');
          final q = request.url.queryParameters['q'];
          final map = {
            'First Song': {'id': 'pc-0', 'title': 'First Song', 'duration': 180},
            'Second Song': {'id': 'pc-1', 'title': 'Second Song', 'duration': 190},
            'Third Song': {'id': 'pc-2', 'title': 'Third Song', 'duration': 200},
          };
          final hit = map[q];
          return http.Response(
            jsonEncode({
              'items': [
                if (hit != null)
                  {...hit, 'artist': 'Singer', 'album': 'Record'},
              ],
              'hasMore': false,
            }),
            200,
          );
        }),
      );

      final container = ProviderContainer(
        overrides: [
          playerServiceProvider.overrideWithValue(phone),
          songsProvider.overrideWith(() => _Library([s0, s1, s2])),
          lokalRemoteControllerProvider.overrideWith(() => remote),
          lokalRemoteCredentialsStoreProvider.overrideWithValue(_Credentials()),
          lokalRemoteServiceProvider.overrideWithValue(service),
        ],
      );
      addTearDown(container.dispose);
      addTearDown(service.close);

      await container
          .read(playerProvider.notifier)
          .play(s0, playlist: [s0, s1, s2], playlistIndex: 0);

      expect(remote.commands.single.$1, 'playLibraryTrack');
      expect(remote.commands.single.$2, {
        'trackId': 'pc-0',
        'trackIds': ['pc-0', 'pc-1', 'pc-2'],
        'trackIndex': 0,
      });
    },
  );

  test(
    'selecting the second occurrence of a duplicated playlist song preserves exact trackIndex',
    () async {
      final phone = _Phone();
      final remote = _Remote();
      final a = Song(
        id: 'd-a',
        title: 'Alpha',
        artist: 'Artist',
        duration: const Duration(seconds: 180),
        fileType: 'FLAC',
        sourceType: 'lokal',
        filePath: 'lokal://7/pc-a',
        remoteId: 'pc-a',
        remoteServerId: 7,
      );
      final b = a.copyWith(
        id: 'd-b',
        title: 'Beta',
        filePath: 'lokal://7/pc-b',
        remoteId: 'pc-b',
      );
      final c = a.copyWith(
        id: 'd-c',
        title: 'Gamma',
        filePath: 'lokal://7/pc-c',
        remoteId: 'pc-c',
      );

      final container = ProviderContainer(
        overrides: [
          playerServiceProvider.overrideWithValue(phone),
          songsProvider.overrideWith(() => _Library([a, b, c])),
          lokalRemoteControllerProvider.overrideWith(() => remote),
          lokalRemoteCredentialsStoreProvider.overrideWithValue(_Credentials()),
        ],
      );
      addTearDown(container.dispose);

      await container
          .read(playerProvider.notifier)
          .play(a, playlist: [a, b, a, c], playlistIndex: 2);

      expect(remote.commands.single.$1, 'playLibraryTrack');
      expect(remote.commands.single.$2, {
        'trackId': 'pc-a',
        'trackIds': ['pc-a', 'pc-b', 'pc-a', 'pc-c'],
        'trackIndex': 2,
      });
    },
  );
}
