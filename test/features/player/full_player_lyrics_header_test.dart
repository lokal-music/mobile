import 'package:flick/core/theme/lokal_theme.dart';
import 'package:flick/core/theme/lokal_tokens.dart';
import 'package:flick/features/player/widgets/full_player_lyrics_header.dart';
import 'package:flick/features/player/widgets/lyrics_source_button.dart';
import 'package:flick/models/song.dart';
import 'package:flick/services/lyrics_service.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

const _syllableLyrics = LyricsData(
  lines: [
    LyricsLine(
      timestamp: Duration(seconds: 10),
      text: 'Tu amor es un periodico de ayer',
      words: [
        LyricsWord(
          start: Duration(seconds: 10),
          end: Duration(seconds: 11),
          text: 'Tu',
        ),
        LyricsWord(
          start: Duration(seconds: 11),
          end: Duration(seconds: 12),
          text: 'amor',
        ),
      ],
    ),
  ],
  isSynchronized: true,
  rawContent: '[00:10.00]Tu amor es un periodico de ayer',
  source: 'lyricsplus',
);

const _song = Song(
  id: 'lyrics-header-fixture',
  fileType: 'FLAC',
  title: 'Periodico de Ayer',
  artist: 'Hector Lavoe',
  duration: Duration(minutes: 6, seconds: 51),
);

void main() {
  Widget buildHeader({required double width}) {
    return MaterialApp(
      theme: LokalTheme.build(LokalTokens.resolve(LokalThemeId.dark)),
      home: Scaffold(
        body: Center(
          child: SizedBox(
            width: width,
            child: FullPlayerLyricsHeader(
              song: _song,
              lyrics: _syllableLyrics,
              selectedSource: 'auto',
              lyricsService: LyricsService(),
              lyricsLoading: false,
              savingLyricsFile: false,
              onSaveOriginal: () {},
              onSaveWithTranslation: null,
              onToggleImmersiveLyrics: () {},
              onSourceSelected: (_) {},
              onRefreshSource: () {},
              onSublineChanged: (_) {},
              onSearchOnline: () {},
            ),
          ),
        ),
      ),
    );
  }

  testWidgets(
    'keeps Lyrics label on a single line without overflow on mobile widths',
    (tester) async {
      for (final width in [310.0, 340.0, 360.0, 390.0]) {
        await tester.pumpWidget(buildHeader(width: width));
        await tester.pump();

        expect(tester.takeException(), isNull);

        final titleFinder = find.text('Lyrics');
        expect(titleFinder, findsOneWidget);
        final titleSize = tester.getSize(titleFinder);
        // Single-line 13pt text should never wrap vertically into 4 lines.
        expect(titleSize.height, lessThan(26));
        expect(titleSize.width, greaterThan(30));

        final sourceButton = tester.widget<LyricsSourceButton>(
          find.byType(LyricsSourceButton),
        );
        expect(sourceButton.iconOnly, isTrue);
        expect(find.byKey(const ValueKey('save-current-lyrics-file')), findsOneWidget);
      }
    },
  );

  testWidgets('shows timing label on wider screens', (tester) async {
    await tester.pumpWidget(buildHeader(width: 440));
    await tester.pump();

    expect(tester.takeException(), isNull);
    final sourceButton = tester.widget<LyricsSourceButton>(
      find.byType(LyricsSourceButton),
    );
    expect(sourceButton.iconOnly, isFalse);
    expect(find.text('Syllable'), findsOneWidget);
    expect(tester.getSize(find.text('Lyrics')).height, lessThan(26));
  });
}
