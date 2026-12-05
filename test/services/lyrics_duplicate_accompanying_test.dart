import 'package:flick/services/lyrics_flac_vorbis_reader.dart';
import 'package:flick/services/lyrics_service.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  final service = LyricsService();

  test(
    'mergeSupportingVocals deduplicates accompanying vocals across sidecar, embedded, and desktop sources',
    () {
      // Sidecar .elrc (centisecond rounding: 12340ms)
      final sidecar = LyricsData(
        isSynchronized: true,
        rawContent: '',
        source: 'song.elrc',
        lines: [
          LyricsLine(
            timestamp: const Duration(milliseconds: 10000),
            text: 'Lead line',
            backgroundText: '(Oh yeah)',
            backgroundWords: const [
              LyricsWord(
                start: Duration(milliseconds: 12340),
                end: Duration(milliseconds: 13200),
                text: '(Oh yeah)',
              ),
            ],
          ),
        ],
      );
      // Embedded LOKAL_LYRICS (millisecond precision: 12345ms)
      final embedded = LyricsData(
        isSynchronized: true,
        rawContent: '',
        source: 'embedded:lokal',
        lines: [
          LyricsLine(
            timestamp: const Duration(milliseconds: 10000),
            text: 'Lead line',
            backgroundText: '(Oh yeah)',
            backgroundWords: const [
              LyricsWord(
                start: Duration(milliseconds: 12345),
                end: Duration(milliseconds: 13205),
                text: '(Oh yeah)',
              ),
            ],
          ),
        ],
      );
      // Desktop payload (slightly different rounding / casing: 12350ms, no parens)
      final desktop = LyricsData(
        isSynchronized: true,
        rawContent: '',
        source: 'desktop',
        lines: [
          LyricsLine(
            timestamp: const Duration(milliseconds: 10000),
            text: 'Lead line',
            backgroundText: 'oh yeah',
            backgroundWords: const [
              LyricsWord(
                start: Duration(milliseconds: 12350),
                end: Duration(milliseconds: 13210),
                text: 'oh yeah',
              ),
            ],
          ),
        ],
      );

      final merged = LyricsService.mergeSupportingVocals(sidecar, [
        embedded,
        sidecar,
        desktop,
      ]);

      expect(merged, isNotNull);
      expect(merged!.lines, hasLength(1));
      expect(merged.lines.single.backgroundText, '(Oh yeah)');
      expect(merged.lines.single.backgroundWords, hasLength(1));
    },
  );

  test(
    'mergeSupportingVocals upgrades untimed backing vocal in place instead of duplicating',
    () {
      final preferred = LyricsData(
        isSynchronized: true,
        rawContent: '',
        source: 'song.lrc',
        lines: [
          LyricsLine(
            timestamp: const Duration(milliseconds: 10000),
            text: 'Lead line',
            backgroundText: '(Oh yeah)',
          ),
        ],
      );
      final timed = LyricsData(
        isSynchronized: true,
        rawContent: '',
        source: 'embedded:lokal',
        lines: [
          LyricsLine(
            timestamp: const Duration(milliseconds: 10000),
            text: 'Lead line',
            backgroundText: '(Oh yeah)',
            backgroundWords: const [
              LyricsWord(
                start: Duration(milliseconds: 11800),
                end: Duration(milliseconds: 12600),
                text: '(Oh yeah)',
              ),
            ],
          ),
        ],
      );

      final merged = LyricsService.mergeSupportingVocals(preferred, [timed]);

      expect(merged, isNotNull);
      expect(merged!.lines.single.backgroundText, '(Oh yeah)');
      expect(merged.lines.single.backgroundWords, hasLength(1));
      expect(
        merged.lines.single.backgroundWords!.single.start,
        const Duration(milliseconds: 11800),
      );
    },
  );

  test(
    'inline or trailing bracket timestamps do not duplicate lines while leading chorus stamps still expand',
    () {
      const raw = '''
[00:10.00]Hello [00:10.50]world [00:11.00]
[00:20.00][01:20.00]Chorus line
[00:30.00][00:30.00]Duplicate leading stamp
''';
      final parsed = service.parseLyricsText(raw);

      expect(parsed.isSynchronized, isTrue);
      expect(parsed.lines.map((l) => l.text).toList(), [
        'Hello world',
        'Chorus line',
        'Duplicate leading stamp',
        'Chorus line',
      ]);
      expect(parsed.lines.map((l) => l.timestamp).toList(), [
        const Duration(seconds: 10),
        const Duration(seconds: 20),
        const Duration(seconds: 30),
        const Duration(minutes: 1, seconds: 20),
      ]);
    },
  );

  test(
    'duplicate [bg:] rows with minor timestamp precision differences are not repeated',
    () {
      const raw = '''
[00:10.00]Lead line
[bg:<00:11.00>(oh yeah)<00:11.80>]
[bg: <00:11.005>(oh yeah)<00:11.805>]
[bg:<00:11.01>(Oh yeah)<00:11.81>]
''';
      final parsed = service.parseLyricsText(raw);

      expect(parsed.lines, hasLength(1));
      expect(parsed.lines.single.backgroundText, '(oh yeah)');
      expect(parsed.lines.single.backgroundWords, hasLength(1));
    },
  );

  test(
    'TTML x-bg span skips nested x-roman and x-translation instead of tripling text',
    () {
      const ttml = '''
<?xml version="1.0" encoding="UTF-8"?>
<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
  <body>
    <div>
      <p begin="10.0s" end="14.0s">
        <span begin="10.0s" end="11.5s">Lead line</span>
        <span ttm:role="x-bg">
          <span begin="11.6s" end="13.0s">(oh yeah)</span>
          <span ttm:role="x-roman">(oh yeah)</span>
          <span ttm:role="x-translation">(oh yeah)</span>
        </span>
      </p>
    </div>
  </body>
</tt>
''';
      final parsed = service.parseLyricsText(ttml);

      expect(parsed.lines, hasLength(1));
      expect(parsed.lines.single.text, 'Lead line');
      expect(parsed.lines.single.backgroundText, '(oh yeah)');
      expect(parsed.lines.single.backgroundWords, hasLength(1));
    },
  );

  test(
    'FlacVorbisLyricsReader.selectWithBacking deduplicates [bg:] rows across multiple Vorbis tags',
    () {
      const tag1 =
          '[00:10.00]Lead line\n[bg:<00:11.00>(oh yeah)<00:11.80>]';
      const tag2 =
          '[00:10.00]Lead line\n[bg: <00:11.005>(oh yeah)<00:11.805>]';
      const tag3 =
          '[00:10.00]Lead line\n[bg:<00:11.01>(Oh yeah)<00:11.81>]';

      final selected = FlacVorbisLyricsReader.selectWithBacking([
        tag1,
        tag2,
        tag3,
      ]);

      expect(selected, isNotNull);
      expect(FlacVorbisLyricsReader.backgroundCount(selected), 1);
    },
  );
}
