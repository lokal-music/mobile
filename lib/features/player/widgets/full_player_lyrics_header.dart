import 'package:flick/features/player/widgets/immersive_lyrics_stage.dart';
import 'package:flick/features/player/widgets/lyrics_file_export.dart';
import 'package:flick/features/player/widgets/lyrics_save_button.dart';
import 'package:flick/features/player/widgets/lyrics_source_button.dart';
import 'package:flick/features/player/widgets/lyrics_subline_buttons.dart';
import 'package:flick/models/song.dart';
import 'package:flick/services/lyrics_service.dart';
import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';

/// Header row for the full player's inline lyrics panel.
///
/// Keeps the "Lyrics" label on a single line and compacts/scrolls the trailing
/// action toolbar on narrow mobile widths so the title is never squeezed into
/// vertical character wrapping.
class FullPlayerLyricsHeader extends StatelessWidget {
  const FullPlayerLyricsHeader({
    super.key,
    required this.song,
    required this.lyrics,
    required this.selectedSource,
    required this.lyricsService,
    required this.lyricsLoading,
    required this.savingLyricsFile,
    required this.onSaveOriginal,
    required this.onSaveWithTranslation,
    required this.onToggleImmersiveLyrics,
    required this.onSourceSelected,
    required this.onRefreshSource,
    required this.onSublineChanged,
    required this.onSearchOnline,
    this.fontFamily,
  });

  static const double compactWidthThreshold = 400;

  final Song song;
  final LyricsData? lyrics;
  final String selectedSource;
  final LyricsService lyricsService;
  final bool lyricsLoading;
  final bool savingLyricsFile;
  final VoidCallback? onSaveOriginal;
  final VoidCallback? onSaveWithTranslation;
  final VoidCallback? onToggleImmersiveLyrics;
  final ValueChanged<String> onSourceSelected;
  final VoidCallback onRefreshSource;
  final ValueChanged<LyricsData?> onSublineChanged;
  final VoidCallback onSearchOnline;
  final String? fontFamily;

  @override
  Widget build(BuildContext context) {
    final data = lyrics;
    return LayoutBuilder(
      builder: (context, constraints) {
        final compactHeader = constraints.maxWidth < compactWidthThreshold;
        return Row(
          children: [
            Text(
              'Lyrics',
              maxLines: 1,
              softWrap: false,
              style: TextStyle(
                fontFamily: fontFamily,
                fontSize: 13,
                letterSpacing: 0.6,
                color: Colors.white.withValues(alpha: 0.6),
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: Align(
                alignment: Alignment.centerRight,
                child: SingleChildScrollView(
                  scrollDirection: Axis.horizontal,
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      if (data != null &&
                          hasUsableLyrics(data) &&
                          onSaveOriginal != null)
                        LyricsSaveButton(
                          key: const ValueKey('save-current-lyrics-file'),
                          saving: savingLyricsFile,
                          iconColor: Theme.of(
                            context,
                          ).colorScheme.onSurfaceVariant,
                          onSaveOriginal: onSaveOriginal!,
                          onSaveWithTranslation: onSaveWithTranslation,
                        ),
                      if (hasImmersiveLyrics(data) &&
                          onToggleImmersiveLyrics != null)
                        IconButton(
                          tooltip: 'Space — immersive lyrics',
                          visualDensity: VisualDensity.compact,
                          constraints: const BoxConstraints(
                            minWidth: 40,
                            minHeight: 40,
                          ),
                          icon: const Icon(
                            LucideIcons.expand,
                            color: Colors.white70,
                            size: 19,
                          ),
                          onPressed: onToggleImmersiveLyrics,
                        ),
                      LyricsSourceButton(
                        iconOnly: compactHeader,
                        selected: selectedSource,
                        lyrics: data,
                        song: song,
                        lyricsService: lyricsService,
                        busy: lyricsLoading,
                        onSelected: onSourceSelected,
                        onRefresh: onRefreshSource,
                      ),
                      if (data != null)
                        LyricsSublineButtons(
                          lyrics: data,
                          onChanged: onSublineChanged,
                        ),
                      IconButton(
                        tooltip: 'Search online',
                        visualDensity: VisualDensity.compact,
                        constraints: const BoxConstraints(
                          minWidth: 40,
                          minHeight: 40,
                        ),
                        icon: const Icon(
                          LucideIcons.search,
                          size: 20,
                          color: Colors.white70,
                        ),
                        onPressed: onSearchOnline,
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}
