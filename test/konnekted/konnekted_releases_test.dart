import 'dart:async';
import 'dart:convert';

import 'package:flick/core/theme/lokal_theme.dart';
import 'package:flick/core/theme/lokal_tokens.dart';
import 'package:flick/features/discovery/discovery_artwork.dart';
import 'package:flick/features/discovery/discovery_http.dart';
import 'package:flick/features/discovery/lastfm_discovery.dart';
import 'package:flick/features/konnekted/discovery_snapshot_cache.dart';
import 'package:flick/features/konnekted/konnekted_data.dart';
import 'package:flick/features/konnekted/konnekted_discovery.dart';
import 'package:flick/features/konnekted/konnekted_discovery_view.dart';
import 'package:flick/features/konnekted/konnekted_home.dart';
import 'package:flick/features/konnekted/konnekted_releases.dart';
import 'package:flick/features/konnekted/library/artist_follow_store.dart';
import 'package:flick/features/konnekted/lokal_home_greeting.dart';
import 'package:flick/models/song.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';

class _NoDiskSnapshots extends DiscoverySnapshotCache {
  const _NoDiskSnapshots();
  @override
  Future<DiscoveryCached<LokalDiscovery>?> readLokal(
    String source,
    String account,
  ) async => null;
  @override
  Future<void> writeLokal(
    String source,
    String account,
    LokalDiscovery data,
  ) async {}
}

class _QuietArtwork extends DiscoveryArtworkResolver {
  _QuietArtwork()
    : super(DiscoveryHttp(MockClient((_) async => http.Response('{}', 200))));
  @override
  Future<String> resolve(DiscoveryArtworkRequest request) async => '';
}

Song _song(String id, String artist, String title) => Song(
  id: id,
  title: title,
  artist: artist,
  duration: const Duration(minutes: 3),
  fileType: 'FLAC',
);

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  setUpAll(() async {
    await (FontLoader(LokalTheme.sans)
          ..addFont(rootBundle.load('assets/fonts/DMSans-Regular.ttf')))
        .load();
  });

  setUp(() {
    SharedPreferences.setMockInitialValues({});
  });

  group('latestReleases & LokalArtistRelease', () {
    test(
      'sorts newest first, drops future/undated releases, deduplicates, and caps at limit',
      () {
        final now = DateTime.utc(2026, 12, 6, 12);
        final items = latestReleases([
          const LokalArtistRelease(
            title: 'Future Album',
            artist: 'Daft Punk',
            releaseDate: '2026-12-20',
          ),
          const LokalArtistRelease(
            title: 'Undated Album',
            artist: 'Daft Punk',
            releaseDate: '',
          ),
          const LokalArtistRelease(
            title: 'Older Single',
            artist: 'Daft Punk',
            releaseDate: '2025-05-01',
            releaseType: 'single',
          ),
          const LokalArtistRelease(
            title: 'Fresh EP',
            artist: 'Estelle',
            releaseDate: '2026-12-03',
            releaseType: 'ep',
            rank: 1,
          ),
          const LokalArtistRelease(
            title: 'Fresh EP',
            artist: 'Estelle',
            releaseDate: '2026-12-03',
            releaseType: 'ep',
            rank: 2,
          ),
          const LokalArtistRelease(
            title: 'Same Day First',
            artist: 'Estelle',
            releaseDate: '2026-12-03',
            releaseType: 'album',
            rank: 0,
          ),
        ], now: now);

        expect(items.map((r) => r.title).toList(), [
          'Same Day First',
          'Fresh EP',
          'Older Single',
        ]);
        expect(items[0].isNew(now: now), isTrue);
        expect(items[2].isNew(now: now), isFalse);
      },
    );

    test('isNew only matches full YYYY-MM-DD dates within 7 days', () {
      final now = DateTime.utc(2026, 12, 6, 12);
      expect(
        const LokalArtistRelease(
          title: 'Just Dropped',
          artist: 'A',
          releaseDate: '2026-12-01',
        ).isNew(now: now),
        isTrue,
      );
      expect(
        const LokalArtistRelease(
          title: 'Week Old',
          artist: 'A',
          releaseDate: '2026-11-28',
        ).isNew(now: now),
        isFalse,
      );
      expect(
        const LokalArtistRelease(
          title: 'Year Only',
          artist: 'A',
          releaseDate: '2026',
          year: 2026,
        ).isNew(now: now),
        isFalse,
      );
    });

    test('fetchDeezerArtistReleases selects exact artist match with highest fans', () async {
      final client = MockClient((request) async {
        if (request.url.path == '/search/artist') {
          return http.Response(
            jsonEncode({
              'data': [
                {'id': 10, 'name': 'Estelle Tribute', 'nb_fan': 999999},
                {'id': 20, 'name': 'Estelle', 'nb_fan': 500},
                {'id': 30, 'name': 'Estelle', 'nb_fan': 50000},
              ],
            }),
            200,
          );
        }
        if (request.url.path == '/artist/30/albums') {
          return http.Response(
            jsonEncode({
              'data': [
                {
                  'id': 101,
                  'title': 'Stay Alta',
                  'release_date': '2026-12-01',
                  'record_type': 'album',
                  'cover_xl': 'https://cdn.example/cover.jpg',
                },
                {
                  'id': 102,
                  'title': 'Bad Date',
                  'release_date': '2026',
                  'record_type': 'single',
                },
              ],
            }),
            200,
          );
        }
        return http.Response('{}', 404);
      });

      final releases = await fetchDeezerArtistReleases('Estelle', client: client);
      expect(releases, hasLength(1));
      expect(releases.single.title, 'Stay Alta');
      expect(releases.single.artist, 'Estelle');
      expect(releases.single.releaseDate, '2026-12-01');
      expect(releases.single.releaseType, 'album');
      expect(releases.single.artworkUrl, 'https://cdn.example/cover.jpg');
    });
  });

  group('KonnektedReleasesNotifier', () {
    test('checks artists, persists snapshot, and preserves snapshot when offline', () async {
      var shouldFail = false;
      final container = ProviderContainer(
        overrides: [
          konnektedArtistReleasesLoaderProvider.overrideWithValue((artist) async {
            if (shouldFail) throw StateError('offline');
            return [
              LokalArtistRelease(
                title: '$artist Latest',
                artist: artist,
                releaseDate: '2026-12-04',
                releaseType: 'single',
              ),
            ];
          }),
        ],
      );
      addTearDown(container.dispose);

      final notifier = container.read(konnektedReleasesProvider.notifier);
      await notifier.check(
        ['Estelle', 'Daft Punk'],
        now: DateTime.utc(2026, 12, 6),
      );
      final afterFirst = container.read(konnektedReleasesProvider);
      expect(afterFirst.items, hasLength(2));
      expect(afterFirst.checkedArtists, 2);
      expect(afterFirst.failures, 0);
      expect(afterFirst.isChecking, isFalse);

      // Offline failure keeps the saved snapshot.
      shouldFail = true;
      await notifier.check(
        ['Estelle', 'Daft Punk'],
        now: DateTime.utc(2026, 12, 6, 1),
      );
      final afterOffline = container.read(konnektedReleasesProvider);
      expect(afterOffline.items, hasLength(2));
      expect(afterOffline.failures, 2);
      expect(afterOffline.isChecking, isFalse);

      // Restoring in a fresh container loads persisted releases.
      final restoredContainer = ProviderContainer();
      addTearDown(restoredContainer.dispose);
      await restoredContainer
          .read(konnektedReleasesProvider.notifier)
          .loadSaved();
      expect(
        restoredContainer.read(konnektedReleasesProvider).items,
        hasLength(2),
      );
    });
  });

  group('Discovery Releases UI & pull-to-refresh', () {
    testWidgets(
      'Discovery header has centered pill with Releases tab and no refresh button',
      (tester) async {
        tester.view
          ..physicalSize = const Size(412, 915)
          ..devicePixelRatio = 1;
        addTearDown(tester.view.reset);

        final followStore = ArtistFollowStore();
        await followStore.load();
        await followStore.setFollowed('Estelle', true);

        await tester.pumpWidget(
          ProviderScope(
            overrides: [
              discoveryLocalArtworkProvider.overrideWithValue(
                DiscoveryLocalArtwork.empty,
              ),
              discoveryArtworkResolverProvider.overrideWithValue(
                _QuietArtwork(),
              ),
              konnektedDiscoverySnapshotCacheProvider.overrideWithValue(
                const _NoDiskSnapshots(),
              ),
              konnektedLibraryProvider.overrideWithValue(
                AsyncData([
                  _song('1', 'Estelle', 'American Boy'),
                  _song('2', 'Daft Punk', 'One More Time'),
                ]),
              ),
              konnektedListenBrainzAccountProvider.overrideWith(
                (ref) async => null,
              ),
              konnektedArtistReleasesLoaderProvider.overrideWithValue(
                (artist) async => [
                  LokalArtistRelease(
                    title: 'Brand New Single',
                    artist: artist,
                    releaseDate: DateTime.now()
                        .toUtc()
                        .subtract(const Duration(days: 1))
                        .toIso8601String()
                        .substring(0, 10),
                    releaseType: 'single',
                  ),
                  LokalArtistRelease(
                    title: 'Classic Album',
                    artist: artist,
                    releaseDate: '2024-03-10',
                    releaseType: 'album',
                  ),
                ],
              ),
            ],
            child: MaterialApp(
              theme: LokalTheme.build(LokalTokens.resolve(LokalThemeId.dark)),
              home: Scaffold(
                body: SingleChildScrollView(
                  child: KonnektedDiscoveryView(
                    onNavigate: (_) {},
                    onPlay: (_, _) {},
                    followStore: followStore,
                  ),
                ),
              ),
            ),
          ),
        );
        await tester.pumpAndSettle();

        // Refresh IconButton is removed from Discovery header.
        expect(find.byIcon(Icons.refresh_rounded), findsNothing);
        expect(find.bySemanticsLabel('Releases'), findsOneWidget);

        // Switch to Releases tab.
        await tester.tap(find.bySemanticsLabel('Releases'));
        await tester.pumpAndSettle();

        expect(find.text('New from your artists'), findsOneWidget);
        expect(find.text('Followed artists'), findsOneWidget);
        expect(find.text('Check for releases'), findsWidgets);

        // Run a check and verify releases + NEW badge + type filter.
        await tester.tap(find.text('Check for releases').first);
        await tester.pumpAndSettle();

        expect(find.text('Brand New Single'), findsOneWidget);
        expect(find.text('Classic Album'), findsOneWidget);
        expect(find.text('NEW'), findsOneWidget);

        // Filter to Albums only.
        await tester.tap(find.text('Albums'));
        await tester.pumpAndSettle();
        expect(find.text('Classic Album'), findsOneWidget);
        expect(find.text('Brand New Single'), findsNothing);

        // Unfollowing Estelle immediately removes her releases.
        await followStore.setFollowed('Estelle', false);
        await tester.pumpAndSettle();
        expect(find.text('Classic Album'), findsNothing);
        expect(
          find.text('Follow artists to see their new releases here.'),
          findsOneWidget,
        );
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets('Pull-to-refresh on Home Discovery refreshes active provider', (
      tester,
    ) async {
      tester.view
        ..physicalSize = const Size(412, 915)
        ..devicePixelRatio = 1;
      addTearDown(tester.view.reset);

      var refreshCount = 0;
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            discoveryLocalArtworkProvider.overrideWithValue(
              DiscoveryLocalArtwork.empty,
            ),
            discoveryArtworkResolverProvider.overrideWithValue(_QuietArtwork()),
            konnektedDiscoverySnapshotCacheProvider.overrideWithValue(
              const _NoDiskSnapshots(),
            ),
            konnektedLibraryProvider.overrideWithValue(
              AsyncData([_song('1', 'Estelle', 'American Boy')]),
            ),
            konnektedFavoritesProvider.overrideWithValue(const AsyncData([])),
            konnektedRecentSongsProvider.overrideWith(
              (ref) => Stream.value([]),
            ),
            konnektedGreetingProvider.overrideWith(
              (ref) => Stream.value(
                const LokalHomeMessages('Good morning', 'Hello.'),
              ),
            ),
            konnektedListenBrainzAccountProvider.overrideWith(
              (ref) async => (username: 'me', token: 'tok'),
            ),
            konnektedListenBrainzLoadProvider.overrideWithValue(({
              required String username,
              String? token,
              int page = 0,
              bool force = false,
            }) async {
              if (force) refreshCount++;
              return const LokalDiscovery(
                account: 'me',
                page: 0,
                freshFinds: [
                  LokalDiscoveryTrack(title: 'American Boy', artist: 'Estelle'),
                ],
              );
            }),
          ],
          child: MaterialApp(
            theme: LokalTheme.build(LokalTokens.resolve(LokalThemeId.dark)),
            home: Scaffold(
              body: KonnektedHome(onNavigate: (_) {}, onPlay: (_, _) {}),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      await tester.tap(find.bySemanticsLabel('Discovery'));
      await tester.pumpAndSettle();
      expect(find.text('Fresh Finds'), findsOneWidget);
      expect(refreshCount, 0);

      // Pull down to refresh on Discovery.
      await tester.fling(
        find.byType(CustomScrollView),
        const Offset(0, 320),
        1000,
      );
      await tester.pumpAndSettle();
      expect(refreshCount, 1);
      expect(tester.takeException(), isNull);
    });
  });
}
