import 'dart:io';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flick/widgets/lokal/lokal_toast.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_cache_manager/flutter_cache_manager.dart';
import 'package:path_provider/path_provider.dart';
import 'package:share_plus/share_plus.dart' show XFile;
import 'package:flick/services/share_service.dart';
import 'package:flick/core/theme/lokal_tokens.dart';
import 'package:flick/l10n/l10n.dart';
import 'package:flick/models/song.dart';
import 'package:flick/services/album_art_service.dart';
import 'package:flick/services/color_extraction_service.dart';
import 'package:flick/services/gallery_save_service.dart';
import 'package:flick/services/lyrics_service.dart';
import 'package:flick/services/player_service.dart';
import 'package:flick/widgets/lokal/lokal_logo.dart';

import 'share_cards/konnekted_share_card.dart';
import 'share_template.dart';

class ShareBottomSheet extends StatefulWidget {
  const ShareBottomSheet({
    super.key,
    required this.song,
    this.initialLyricLines,
  });

  final Song song;

  /// Optional pre-loaded lyric lines (used by tests or callers that already
  /// resolved the track's lyrics). When null, lyrics are loaded via
  /// [LyricsService].
  final List<String>? initialLyricLines;

  @override
  State<ShareBottomSheet> createState() => _ShareBottomSheetState();
}

class _ShareBottomSheetState extends State<ShareBottomSheet> {
  static const int _maxSelectedLyricLines = 4;

  final _cardKey = GlobalKey();
  ShareTemplate _template = ShareTemplate.albumArt;
  ImageProvider? _artwork;
  Color? _color;
  bool _preparing = true;
  bool _busy = false;
  bool _saving = false;
  bool _autoFit = true;
  bool _lyricsLoading = true;
  bool _preparationStarted = false;
  double _lyricSize = 28;
  String? _error;

  List<String> _lyricLines = const [];
  final Set<int> _selectedLineIndices = <int>{};

  String get _selectedLyricText {
    if (_lyricLines.isEmpty || _selectedLineIndices.isEmpty) return '';
    final ordered = _selectedLineIndices.toList()..sort();
    return ordered
        .where((i) => i >= 0 && i < _lyricLines.length)
        .map((i) => _lyricLines[i])
        .join('\n');
  }

  @override
  void initState() {
    super.initState();
    if (widget.initialLyricLines != null) {
      final cleaned = widget.initialLyricLines!
          .map((line) => line.trim())
          .where((line) => line.isNotEmpty)
          .toList(growable: false);
      _lyricLines = cleaned;
      if (cleaned.isNotEmpty) {
        _selectedLineIndices.add(0);
      }
      _lyricsLoading = false;
    } else {
      _loadLyric();
    }
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    // precacheImage reads inherited image configuration (including MediaQuery).
    // Start after dependencies are available, once for this mounted preview.
    if (!_preparationStarted) {
      _preparationStarted = true;
      _prepare();
    }
  }

  Future<void> _prepare() async {
    ImageProvider? image;
    Color? color;
    try {
      final song = widget.song;
      String? path = song.albumArt;
      if (path != null &&
          (path.startsWith('https://') || path.startsWith('http://'))) {
        path = (await DefaultCacheManager().getSingleFile(path)).path;
      } else if (song.filePath?.isNotEmpty == true) {
        path = await AlbumArtService.instance.resolveArtworkPath(
          existingPath: path,
          audioSourcePath: song.filePath!,
        );
      }
      if (path != null && await File(path).exists()) {
        final file = File(path);
        if (await file.length() <= 32 * 1024 * 1024) {
          image = MemoryImage(await file.readAsBytes());
          if (!mounted) return;
          var decoded = true;
          await precacheImage(
            image,
            context,
            onError: (_, _) => decoded = false,
          );
          if (!decoded) image = null;
          color = await ColorExtractionService().extractDominantColor(path);
        }
      }
    } catch (_) {
      // A missing or corrupt cover still produces a complete branded card.
    }
    if (!mounted) return;
    // Export waits for the same assets the preview uses, including branding.
    await Future.wait([
      precacheImage(const AssetImage(LokalLogo.asset), context),
      precacheImage(const AssetImage(LokalLogo.stickerAsset), context),
    ]);
    if (mounted) {
      setState(() {
        _artwork = image;
        _color = color;
        _preparing = false;
      });
    }
  }

  Future<void> _loadLyric() async {
    try {
      final service = LyricsService();
      final data = await service.loadLyricsForSong(widget.song);
      if (!mounted) return;
      if (data != null && data.lines.isNotEmpty) {
        final player = PlayerService();
        final activeRawIndex =
            player.currentSongNotifier.value?.id == widget.song.id &&
                data.isSynchronized
            ? service.findCurrentLineIndex(data, player.positionNotifier.value)
            : -1;

        final cleaned = <String>[];
        var initialSelection = 0;
        for (var i = 0; i < data.lines.length; i++) {
          final text = data.lines[i].text.trim();
          if (text.isEmpty) continue;
          if (i == activeRawIndex) {
            initialSelection = cleaned.length;
          }
          cleaned.add(text);
        }

        setState(() {
          _lyricLines = cleaned;
          _selectedLineIndices.clear();
          if (cleaned.isNotEmpty) {
            _selectedLineIndices.add(initialSelection);
          }
        });
      }
    } catch (_) {
      // Lyrics may be unavailable for this track.
    } finally {
      if (mounted) setState(() => _lyricsLoading = false);
    }
  }

  void _toggleLyricLine(int index) {
    if (_busy) return;
    setState(() {
      if (_selectedLineIndices.contains(index)) {
        if (_selectedLineIndices.length > 1) {
          _selectedLineIndices.remove(index);
        }
      } else if (_selectedLineIndices.length < _maxSelectedLyricLines) {
        _selectedLineIndices.add(index);
      } else {
        // Keep selection crisp: replace the earliest selected line when at cap.
        final sorted = _selectedLineIndices.toList()..sort();
        _selectedLineIndices
          ..remove(sorted.first)
          ..add(index);
      }
    });
  }

  Future<Uint8List> _captureCard() async {
    // Paint the selected, fully decoded card. No arbitrary delay and no
    // capture key on an offscreen item in a lazy template carousel.
    await WidgetsBinding.instance.endOfFrame;
    if (!mounted) throw StateError('Share preview closed.');
    final boundary = _cardKey.currentContext?.findRenderObject();
    if (boundary is! RenderRepaintBoundary) {
      throw StateError('Card is unavailable.');
    }
    final image = await boundary.toImage(pixelRatio: 3);
    try {
      final data = await image.toByteData(format: ui.ImageByteFormat.png);
      if (data == null) throw StateError('Card could not be encoded.');
      return data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes);
    } finally {
      image.dispose();
    }
  }

  Future<void> _export({required bool save}) async {
    if (_busy ||
        _preparing ||
        (_template == ShareTemplate.lyric && _lyricsLoading)) {
      return;
    }
    setState(() {
      _busy = true;
      _saving = save;
      _error = null;
    });
    try {
      final bytes = await _captureCard();
      if (!mounted) return;
      if (save) {
        await GallerySaveService().saveImage(
          bytes: bytes,
          fileName: 'lokal_card_${DateTime.now().millisecondsSinceEpoch}',
        );
        if (mounted) {
          LokalToast.fromSnackBar(
            context,
            SnackBar(content: Text(l10n.savedToGallery)),
          );
        }
      } else {
        final cache = await getTemporaryDirectory();
        final directory = await Directory(
          '${cache.path}/share_cards',
        ).create(recursive: true);
        final output = await directory.createTemp('card-');
        final file = await File(
          '${output.path}/lokal-card.png',
        ).writeAsBytes(bytes, flush: true);
        if (!mounted) return;
        await shareWithContext(
          context,
          files: [XFile(file.path, mimeType: 'image/png')],
          text: '${widget.song.title} — ${widget.song.artist}\nLokal',
        );
      }
    } catch (error) {
      if (mounted) {
        setState(
          () => _error = error is GallerySaveException
              ? error.message
              : l10n.shareFailed(error),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final t = context.lokal;
    final media = MediaQuery.of(context);
    final availableHeight = math.max(
      260.0,
      media.size.height - media.viewInsets.bottom - media.padding.top - 16,
    );
    final isLyric = _template == ShareTemplate.lyric;
    final previewHeight = (media.size.height * (isLyric ? .33 : .40)).clamp(
      170.0,
      330.0,
    );
    final actionDisabled =
        _busy || _preparing || (isLyric && _lyricsLoading);

    return Padding(
      padding: EdgeInsets.only(bottom: media.viewInsets.bottom),
      child: Material(
        color: t.surface,
        borderRadius: const BorderRadius.vertical(top: Radius.circular(28)),
        clipBehavior: Clip.antiAlias,
        child: ConstrainedBox(
          constraints: BoxConstraints(maxHeight: availableHeight),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              // Pinned top handle & header (never clips or scrolls away).
              Padding(
                padding: const EdgeInsets.fromLTRB(20, 12, 12, 8),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Center(
                      child: Container(
                        width: 36,
                        height: 4,
                        decoration: BoxDecoration(
                          color: t.muted.withValues(alpha: .38),
                          borderRadius: BorderRadius.circular(2),
                        ),
                      ),
                    ),
                    const SizedBox(height: 12),
                    Row(
                      children: [
                        Container(
                          width: 34,
                          height: 34,
                          decoration: BoxDecoration(
                            color: t.accentSoft,
                            borderRadius: BorderRadius.circular(10),
                          ),
                          child: Icon(
                            Icons.style_rounded,
                            color: t.accent,
                            size: 18,
                          ),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Text(
                                lokalText('Share as card'),
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: TextStyle(
                                  color: t.text,
                                  fontSize: 18,
                                  fontWeight: FontWeight.w700,
                                  height: 1.2,
                                ),
                              ),
                              const SizedBox(height: 2),
                              Text(
                                '${widget.song.title} · ${widget.song.artist}',
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: TextStyle(
                                  color: t.muted,
                                  fontSize: 12.5,
                                  height: 1.2,
                                ),
                              ),
                            ],
                          ),
                        ),
                        IconButton(
                          tooltip: l10n.close,
                          onPressed: () => Navigator.of(context).pop(),
                          icon: Icon(Icons.close_rounded, color: t.muted),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
              Divider(height: 1, color: t.border),
              // Scrollable preview + template selector + lyric line picker.
              Flexible(
                child: SingleChildScrollView(
                  padding: const EdgeInsets.fromLTRB(20, 16, 20, 12),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      // The canvas always lays out at 360x450. Preview scaling
                      // and outer frame shadow live outside the capture
                      // boundary, so exported PNGs are always 1080x1350.
                      Center(
                        child: SizedBox(
                          height: previewHeight,
                          child: FittedBox(
                            fit: BoxFit.contain,
                            child: Container(
                              decoration: BoxDecoration(
                                borderRadius: BorderRadius.circular(20),
                                boxShadow: [
                                  BoxShadow(
                                    color: Colors.black.withValues(alpha: .34),
                                    blurRadius: 28,
                                    spreadRadius: -4,
                                    offset: const Offset(0, 14),
                                  ),
                                ],
                              ),
                              child: ClipRRect(
                                borderRadius: BorderRadius.circular(20),
                                child: RepaintBoundary(
                                  key: _cardKey,
                                  child: SizedBox(
                                    width: KonnektedShareCard.width,
                                    height: KonnektedShareCard.height,
                                    child: KonnektedShareCard(
                                      song: widget.song,
                                      template: _template,
                                      artwork: _artwork,
                                      color: _color,
                                      lyric: _selectedLyricText,
                                      lyricFontSize: _autoFit
                                          ? null
                                          : _lyricSize,
                                    ),
                                  ),
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
                      const SizedBox(height: 16),
                      Wrap(
                        spacing: 8,
                        runSpacing: 8,
                        alignment: WrapAlignment.center,
                        children: [
                          for (final template in ShareTemplate.values)
                            ChoiceChip(
                              avatar: Icon(
                                template.icon,
                                size: 16,
                                color: _template == template
                                    ? t.accent
                                    : t.muted,
                              ),
                              label: Text(template.label(context.l10n)),
                              selected: _template == template,
                              onSelected: _busy
                                  ? null
                                  : (_) => setState(() => _template = template),
                              selectedColor: t.accentSoft,
                              backgroundColor: t.surface2,
                              side: BorderSide(
                                color: _template == template
                                    ? t.accent.withValues(alpha: .45)
                                    : t.border,
                              ),
                              labelStyle: TextStyle(
                                color: _template == template
                                    ? t.accent
                                    : t.text,
                                fontWeight: _template == template
                                    ? FontWeight.w600
                                    : FontWeight.w500,
                              ),
                            ),
                        ],
                      ),
                      if (isLyric) ...[
                        const SizedBox(height: 14),
                        _buildLyricPicker(t),
                      ],
                      if (_preparing || (isLyric && _lyricsLoading)) ...[
                        const SizedBox(height: 12),
                        const LinearProgressIndicator(),
                      ],
                      if (_error != null) ...[
                        const SizedBox(height: 12),
                        Semantics(
                          liveRegion: true,
                          child: Text(
                            _error!,
                            style: TextStyle(
                              color: Theme.of(context).colorScheme.error,
                              fontSize: 13,
                            ),
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
              ),
              // Pinned bottom action bar.
              Divider(height: 1, color: t.border),
              SafeArea(
                top: false,
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(20, 12, 20, 16),
                  child: Row(
                    children: [
                      Expanded(
                        child: OutlinedButton.icon(
                          onPressed: actionDisabled
                              ? null
                              : () => _export(save: true),
                          style: OutlinedButton.styleFrom(
                            padding: const EdgeInsets.symmetric(vertical: 13),
                            side: BorderSide(color: t.border),
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(14),
                            ),
                          ),
                          icon: _busy && _saving
                              ? const _Progress()
                              : const Icon(Icons.download_rounded, size: 19),
                          label: Text(l10n.save),
                        ),
                      ),
                      const SizedBox(width: 12),
                      Expanded(
                        child: FilledButton.icon(
                          onPressed: actionDisabled
                              ? null
                              : () => _export(save: false),
                          style: FilledButton.styleFrom(
                            backgroundColor: t.accent,
                            foregroundColor: t.bg,
                            padding: const EdgeInsets.symmetric(vertical: 13),
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(14),
                            ),
                          ),
                          icon: _busy && !_saving
                              ? const _Progress()
                              : const Icon(Icons.ios_share_rounded, size: 19),
                          label: Text(l10n.share),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildLyricPicker(LokalTokens t) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            Expanded(
              child: Text(
                lokalText('Select lyric lines'),
                style: TextStyle(
                  color: t.text,
                  fontSize: 13.5,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
            if (_lyricLines.isNotEmpty)
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                decoration: BoxDecoration(
                  color: t.accentSoft,
                  borderRadius: BorderRadius.circular(999),
                ),
                child: Text(
                  '${_selectedLineIndices.length}/$_maxSelectedLyricLines',
                  style: TextStyle(
                    color: t.accent,
                    fontSize: 11.5,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
          ],
        ),
        const SizedBox(height: 8),
        if (_lyricsLoading)
          Container(
            padding: const EdgeInsets.symmetric(vertical: 18, horizontal: 14),
            decoration: BoxDecoration(
              color: t.surface2,
              borderRadius: BorderRadius.circular(14),
              border: Border.all(color: t.border),
            ),
            child: Text(
              lokalText('Loading lyrics…'),
              textAlign: TextAlign.center,
              style: TextStyle(color: t.muted, fontSize: 13),
            ),
          )
        else if (_lyricLines.isEmpty)
          Container(
            padding: const EdgeInsets.symmetric(vertical: 18, horizontal: 14),
            decoration: BoxDecoration(
              color: t.surface2,
              borderRadius: BorderRadius.circular(14),
              border: Border.all(color: t.border),
            ),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                Icon(Icons.lyrics_outlined, size: 18, color: t.muted),
                const SizedBox(width: 8),
                Flexible(
                  child: Text(
                    lokalText('No lyrics available for this song'),
                    style: TextStyle(color: t.muted, fontSize: 13),
                  ),
                ),
              ],
            ),
          )
        else ...[
          Container(
            constraints: const BoxConstraints(maxHeight: 168),
            decoration: BoxDecoration(
              color: t.surface2,
              borderRadius: BorderRadius.circular(14),
              border: Border.all(color: t.border),
            ),
            child: ListView.separated(
              shrinkWrap: true,
              padding: const EdgeInsets.all(6),
              itemCount: _lyricLines.length,
              separatorBuilder: (_, _) => const SizedBox(height: 4),
              itemBuilder: (context, index) {
                final selected = _selectedLineIndices.contains(index);
                return Material(
                  color: selected ? t.accentSoft : Colors.transparent,
                  borderRadius: BorderRadius.circular(10),
                  child: InkWell(
                    borderRadius: BorderRadius.circular(10),
                    onTap: _busy ? null : () => _toggleLyricLine(index),
                    child: Padding(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 12,
                        vertical: 9,
                      ),
                      child: Row(
                        children: [
                          Icon(
                            selected
                                ? Icons.check_circle_rounded
                                : Icons.radio_button_unchecked_rounded,
                            size: 18,
                            color: selected ? t.accent : t.muted,
                          ),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Text(
                              _lyricLines[index],
                              style: TextStyle(
                                color: selected ? t.text : t.muted,
                                fontSize: 13.5,
                                fontWeight: selected
                                    ? FontWeight.w600
                                    : FontWeight.w400,
                                height: 1.25,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                );
              },
            ),
          ),
          const SizedBox(height: 8),
          Wrap(
            alignment: WrapAlignment.center,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: 8,
            children: [
              IconButton(
                tooltip: l10n.textSize,
                onPressed: _busy
                    ? null
                    : () => setState(() {
                        _autoFit = false;
                        _lyricSize = (_lyricSize - 2).clamp(16, 40).toDouble();
                      }),
                icon: const Icon(Icons.text_decrease_rounded),
              ),
              FilterChip(
                label: Text(l10n.auto),
                selected: _autoFit,
                onSelected: _busy
                    ? null
                    : (value) => setState(() => _autoFit = value),
              ),
              IconButton(
                tooltip: l10n.textSize,
                onPressed: _busy
                    ? null
                    : () => setState(() {
                        _autoFit = false;
                        _lyricSize = (_lyricSize + 2).clamp(16, 40).toDouble();
                      }),
                icon: const Icon(Icons.text_increase_rounded),
              ),
            ],
          ),
        ],
      ],
    );
  }
}

class _Progress extends StatelessWidget {
  const _Progress();
  @override
  Widget build(BuildContext context) => const SizedBox.square(
    dimension: 18,
    child: CircularProgressIndicator(strokeWidth: 2),
  );
}
