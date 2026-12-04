import 'dart:io';
import 'dart:ui' show ImageFilter;

import 'package:flutter/material.dart';
import 'package:flick/core/theme/lokal_tokens.dart';
import 'package:flick/models/song.dart';
import 'package:flick/widgets/lokal/lokal_logo.dart';

import '../share_template.dart';

/// One self-contained canvas for both preview and PNG export (360×450 logical,
/// exported at 3× to 1080×1350). No backdrop sampling, playback-dependent
/// palette, animated image, or legacy watermark.
class KonnektedShareCard extends StatelessWidget {
  const KonnektedShareCard({
    super.key,
    required this.song,
    required this.template,
    this.artwork,
    this.albumArtPath,
    this.color,
    this.lyric,
    this.lyricFontSize,
  });

  static const width = 360.0;
  static const height = 450.0;

  final Song song;
  final ShareTemplate template;
  final ImageProvider? artwork;
  final String? albumArtPath;
  final Color? color;
  final String? lyric;
  final double? lyricFontSize;

  ImageProvider? get _image =>
      artwork ?? (albumArtPath == null ? null : FileImage(File(albumArtPath!)));

  Widget _cover({double radius = 18}) => ClipRRect(
    borderRadius: BorderRadius.circular(radius),
    child: _image == null
        ? _placeholder()
        : Image(
            image: _image!,
            fit: BoxFit.cover,
            gaplessPlayback: true,
            filterQuality: FilterQuality.high,
            errorBuilder: (_, _, _) => _placeholder(),
          ),
  );

  Widget _placeholder() => Builder(
    builder: (context) => DecoratedBox(
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: [context.lokal.surface3, context.lokal.surface2],
        ),
      ),
      child: Center(
        child: Icon(
          Icons.music_note_rounded,
          size: 56,
          color: context.lokal.muted.withValues(alpha: .7),
        ),
      ),
    ),
  );

  Widget _brandMark({
    required Color accent,
    required Color foreground,
    double iconSize = 20,
    double fontSize = 10.5,
  }) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      SizedBox.square(
        dimension: iconSize,
        child: ClipOval(
          child: Stack(
            fit: StackFit.expand,
            children: [
              Image.asset(LokalLogo.asset),
              Image.asset(
                LokalLogo.stickerAsset,
                color: accent,
                colorBlendMode: BlendMode.srcIn,
              ),
            ],
          ),
        ),
      ),
      const SizedBox(width: 7),
      Text(
        'LOKAL',
        style: TextStyle(
          color: foreground,
          fontSize: fontSize,
          letterSpacing: 2.2,
          fontWeight: FontWeight.w800,
          height: 1,
        ),
      ),
    ],
  );

  String? get _formatBadge {
    final ft = song.fileType.trim().toUpperCase();
    if (ft.isEmpty || ft == 'STREAM') return null;
    return ft;
  }

  String? get _albumLabel {
    final album = song.album?.trim();
    if (album == null || album.isEmpty) return null;
    return album;
  }

  @override
  Widget build(BuildContext context) {
    final tokens = context.lokal;
    final rawAccent = color ?? tokens.accent;
    final hsl = HSLColor.fromColor(rawAccent);
    final vibrantAccent = hsl
        .withSaturation((hsl.saturation + .18).clamp(.45, .92))
        .withLightness(hsl.lightness.clamp(.52, .68))
        .toColor();
    final deepBase = hsl
        .withSaturation(hsl.saturation.clamp(.28, .65))
        .withLightness(.10)
        .toColor();
    final midTone = hsl
        .withSaturation(hsl.saturation.clamp(.35, .72))
        .withLightness(.22)
        .toColor();

    return MediaQuery.withNoTextScaling(
      child: AspectRatio(
        aspectRatio: width / height,
        child: DefaultTextStyle(
          style: const TextStyle(
            fontFamily: 'GoogleSansFlex',
            color: Colors.white,
            fontSize: 16,
            height: 1.25,
            decoration: TextDecoration.none,
          ),
          child: switch (template) {
            ShareTemplate.albumArt => _buildAlbumArtCard(
              tokens: tokens,
              vibrantAccent: vibrantAccent,
              deepBase: deepBase,
            ),
            ShareTemplate.lyric => _buildLyricCard(
              tokens: tokens,
              vibrantAccent: vibrantAccent,
              deepBase: deepBase,
              midTone: midTone,
            ),
            ShareTemplate.solidColor => _buildSolidColorCard(
              tokens: tokens,
              vibrantAccent: vibrantAccent,
              deepBase: deepBase,
              midTone: midTone,
            ),
            ShareTemplate.minimal => _buildMinimalCard(
              tokens: tokens,
              vibrantAccent: vibrantAccent,
            ),
          },
        ),
      ),
    );
  }

  /// Full-bleed editorial poster: crisp artwork up top, cinematic bottom scrim,
  /// floating brand pill, and bold display typography.
  Widget _buildAlbumArtCard({
    required LokalTokens tokens,
    required Color vibrantAccent,
    required Color deepBase,
  }) {
    final badge = _formatBadge;
    final album = _albumLabel;
    return Stack(
      fit: StackFit.expand,
      children: [
        ColoredBox(color: deepBase),
        if (_image != null)
          _cover(radius: 0)
        else
          DecoratedBox(
            decoration: BoxDecoration(
              gradient: LinearGradient(
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
                colors: [vibrantAccent.withValues(alpha: .42), deepBase],
              ),
            ),
          ),
        // Subtle top vignette for brand pill legibility without darkening the art.
        DecoratedBox(
          decoration: BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              stops: const [0.0, 0.24, 0.52, 0.78, 1.0],
              colors: [
                Colors.black.withValues(alpha: .46),
                Colors.transparent,
                deepBase.withValues(alpha: .10),
                deepBase.withValues(alpha: .84),
                deepBase.withValues(alpha: .97),
              ],
            ),
          ),
        ),
        Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 10,
                      vertical: 6,
                    ),
                    decoration: BoxDecoration(
                      color: Colors.black.withValues(alpha: .42),
                      borderRadius: BorderRadius.circular(999),
                      border: Border.all(
                        color: Colors.white.withValues(alpha: .16),
                      ),
                    ),
                    child: _brandMark(
                      accent: tokens.accent,
                      foreground: Colors.white,
                      iconSize: 18,
                      fontSize: 10,
                    ),
                  ),
                  if (badge != null)
                    Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 9,
                        vertical: 5,
                      ),
                      decoration: BoxDecoration(
                        color: Colors.black.withValues(alpha: .42),
                        borderRadius: BorderRadius.circular(999),
                        border: Border.all(
                          color: Colors.white.withValues(alpha: .16),
                        ),
                      ),
                      child: Text(
                        badge,
                        style: TextStyle(
                          fontFamily: 'DMMono',
                          color: Colors.white.withValues(alpha: .9),
                          fontSize: 9.5,
                          letterSpacing: 1.1,
                          fontWeight: FontWeight.w500,
                          height: 1,
                        ),
                      ),
                    ),
                ],
              ),
              const Spacer(),
              Container(
                width: 28,
                height: 3,
                margin: const EdgeInsets.only(bottom: 12),
                decoration: BoxDecoration(
                  color: vibrantAccent,
                  borderRadius: BorderRadius.circular(2),
                ),
              ),
              Text(
                song.title,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 27,
                  fontWeight: FontWeight.w800,
                  letterSpacing: -0.6,
                  height: 1.12,
                ),
              ),
              const SizedBox(height: 6),
              Text(
                song.artist,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  color: Colors.white.withValues(alpha: .82),
                  fontSize: 15,
                  fontWeight: FontWeight.w600,
                  height: 1.25,
                ),
              ),
              if (album != null) ...[
                const SizedBox(height: 12),
                Text(
                  album.toUpperCase(),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    fontFamily: 'DMMono',
                    color: Colors.white.withValues(alpha: .58),
                    fontSize: 10,
                    letterSpacing: 1.3,
                    height: 1.2,
                  ),
                ),
              ],
            ],
          ),
        ),
      ],
    );
  }

  /// Editorial lyric card: framed track header with miniature artwork,
  /// lush ambient color glow, accent-barred lyric quote, and clean footer.
  Widget _buildLyricCard({
    required LokalTokens tokens,
    required Color vibrantAccent,
    required Color deepBase,
    required Color midTone,
  }) {
    final album = _albumLabel;
    final hasLyric = lyric?.trim().isNotEmpty == true;
    final displayLyric = hasLyric ? lyric!.trim() : '♪';

    return Stack(
      fit: StackFit.expand,
      children: [
        ColoredBox(color: deepBase),
        if (_image != null)
          ImageFiltered(
            imageFilter: ImageFilter.blur(
              sigmaX: 36,
              sigmaY: 36,
              tileMode: TileMode.clamp,
            ),
            child: Transform.scale(scale: 1.15, child: _cover(radius: 0)),
          ),
        // Ambient radial light bloom + deep tonal gradient for crisp contrast.
        DecoratedBox(
          decoration: BoxDecoration(
            gradient: RadialGradient(
              center: const Alignment(-0.7, -0.75),
              radius: 1.35,
              colors: [
                vibrantAccent.withValues(alpha: .32),
                Colors.transparent,
              ],
            ),
          ),
        ),
        DecoratedBox(
          decoration: BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              colors: [
                midTone.withValues(alpha: .52),
                deepBase.withValues(alpha: .82),
                deepBase.withValues(alpha: .94),
              ],
            ),
          ),
        ),
        Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              // Track header: miniature framed artwork + title & artist.
              Row(
                children: [
                  Container(
                    width: 46,
                    height: 46,
                    decoration: BoxDecoration(
                      borderRadius: BorderRadius.circular(11),
                      border: Border.all(
                        color: Colors.white.withValues(alpha: .22),
                      ),
                      boxShadow: [
                        BoxShadow(
                          color: Colors.black.withValues(alpha: .35),
                          blurRadius: 12,
                          offset: const Offset(0, 5),
                        ),
                      ],
                    ),
                    child: _cover(radius: 10),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          song.title,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            color: Colors.white,
                            fontSize: 15,
                            fontWeight: FontWeight.w800,
                            letterSpacing: -0.2,
                            height: 1.2,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          song.artist,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(
                            color: Colors.white.withValues(alpha: .72),
                            fontSize: 12.5,
                            fontWeight: FontWeight.w500,
                            height: 1.2,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 18),
              // Center stage lyric block with subtle accent quote bar.
              Expanded(
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: 8),
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.center,
                    children: [
                      Container(
                        width: 3.5,
                        height: 84,
                        decoration: BoxDecoration(
                          gradient: LinearGradient(
                            begin: Alignment.topCenter,
                            end: Alignment.bottomCenter,
                            colors: [
                              vibrantAccent,
                              vibrantAccent.withValues(alpha: .25),
                            ],
                          ),
                          borderRadius: BorderRadius.circular(2),
                        ),
                      ),
                      const SizedBox(width: 14),
                      Expanded(
                        child: LayoutBuilder(
                          builder: (context, bounds) => Align(
                            alignment: Alignment.centerLeft,
                            child: FittedBox(
                              fit: BoxFit.scaleDown,
                              alignment: Alignment.centerLeft,
                              child: SizedBox(
                                width: bounds.maxWidth,
                                child: Text(
                                  displayLyric,
                                  maxLines: 8,
                                  overflow: TextOverflow.ellipsis,
                                  style: TextStyle(
                                    color: Colors.white,
                                    fontSize: lyricFontSize ?? 28,
                                    height: 1.22,
                                    letterSpacing: -0.4,
                                    fontWeight: FontWeight.w800,
                                  ),
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: 14),
              Container(
                height: 1,
                color: Colors.white.withValues(alpha: .14),
              ),
              const SizedBox(height: 14),
              Row(
                children: [
                  _brandMark(
                    accent: tokens.accent,
                    foreground: Colors.white.withValues(alpha: .92),
                    iconSize: 18,
                    fontSize: 10,
                  ),
                  const SizedBox(width: 12),
                  if (album != null)
                    Expanded(
                      child: Text(
                        album.toUpperCase(),
                        textAlign: TextAlign.right,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          fontFamily: 'DMMono',
                          color: Colors.white.withValues(alpha: .54),
                          fontSize: 9.5,
                          letterSpacing: 1.1,
                        ),
                      ),
                    ),
                ],
              ),
            ],
          ),
        ),
      ],
    );
  }

  /// Luminous color-matched card: vibrant radial glow, elevated hero artwork
  /// with specular rim, and clean metadata footer.
  Widget _buildSolidColorCard({
    required LokalTokens tokens,
    required Color vibrantAccent,
    required Color deepBase,
    required Color midTone,
  }) {
    final album = _albumLabel;
    final badge = _formatBadge;

    return Stack(
      fit: StackFit.expand,
      children: [
        DecoratedBox(
          decoration: BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
              colors: [midTone, deepBase],
            ),
          ),
        ),
        DecoratedBox(
          decoration: BoxDecoration(
            gradient: RadialGradient(
              center: const Alignment(0.0, -0.35),
              radius: 1.05,
              colors: [
                vibrantAccent.withValues(alpha: .42),
                Colors.transparent,
              ],
            ),
          ),
        ),
        Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  _brandMark(
                    accent: tokens.accent,
                    foreground: Colors.white.withValues(alpha: .94),
                    iconSize: 20,
                    fontSize: 10.5,
                  ),
                  if (badge != null)
                    Text(
                      badge,
                      style: TextStyle(
                        fontFamily: 'DMMono',
                        color: Colors.white.withValues(alpha: .65),
                        fontSize: 10,
                        letterSpacing: 1.2,
                      ),
                    ),
                ],
              ),
              const Spacer(),
              Center(
                child: Container(
                  width: 220,
                  height: 220,
                  decoration: BoxDecoration(
                    borderRadius: BorderRadius.circular(20),
                    border: Border.all(
                      color: Colors.white.withValues(alpha: .20),
                      width: 1,
                    ),
                    boxShadow: [
                      BoxShadow(
                        color: Colors.black.withValues(alpha: .48),
                        blurRadius: 34,
                        spreadRadius: -4,
                        offset: const Offset(0, 18),
                      ),
                    ],
                  ),
                  child: _cover(radius: 19),
                ),
              ),
              const Spacer(),
              Text(
                song.title,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 21,
                  fontWeight: FontWeight.w800,
                  letterSpacing: -0.4,
                  height: 1.15,
                ),
              ),
              const SizedBox(height: 5),
              Text(
                album != null ? '${song.artist} · $album' : song.artist,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  color: Colors.white.withValues(alpha: .74),
                  fontSize: 13.5,
                  fontWeight: FontWeight.w500,
                  height: 1.25,
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }

  /// Gallery-print minimalist card: clean studio canvas, subtle inset frame,
  /// crisp artwork shadow, and Swiss typographic hierarchy.
  Widget _buildMinimalCard({
    required LokalTokens tokens,
    required Color vibrantAccent,
  }) {
    final isLight = tokens.isLight;
    final canvas = isLight ? const Color(0xFFF6F5F1) : const Color(0xFF101116);
    final foreground = isLight ? const Color(0xFF121318) : Colors.white;
    final muted = foreground.withValues(alpha: .62);
    final border = foreground.withValues(alpha: isLight ? .12 : .10);
    final album = _albumLabel;
    final badge = _formatBadge;

    return Stack(
      fit: StackFit.expand,
      children: [
        ColoredBox(color: canvas),
        Padding(
          padding: const EdgeInsets.all(14),
          child: DecoratedBox(
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(18),
              border: Border.all(color: border),
            ),
            child: Padding(
              padding: const EdgeInsets.all(18),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      _brandMark(
                        accent: tokens.accent,
                        foreground: foreground,
                        iconSize: 18,
                        fontSize: 10,
                      ),
                      if (badge != null)
                        Container(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 7,
                            vertical: 3,
                          ),
                          decoration: BoxDecoration(
                            borderRadius: BorderRadius.circular(6),
                            border: Border.all(color: border),
                          ),
                          child: Text(
                            badge,
                            style: TextStyle(
                              fontFamily: 'DMMono',
                              color: muted,
                              fontSize: 9,
                              letterSpacing: 1,
                            ),
                          ),
                        ),
                    ],
                  ),
                  const Spacer(),
                  Center(
                    child: Container(
                      width: 208,
                      height: 208,
                      decoration: BoxDecoration(
                        borderRadius: BorderRadius.circular(14),
                        border: Border.all(color: border),
                        boxShadow: [
                          BoxShadow(
                            color: Colors.black.withValues(
                              alpha: isLight ? .14 : .45,
                            ),
                            blurRadius: 24,
                            spreadRadius: -4,
                            offset: const Offset(0, 12),
                          ),
                        ],
                      ),
                      child: _cover(radius: 13),
                    ),
                  ),
                  const Spacer(),
                  Container(
                    width: 20,
                    height: 2.5,
                    margin: const EdgeInsets.only(bottom: 10),
                    decoration: BoxDecoration(
                      color: vibrantAccent,
                      borderRadius: BorderRadius.circular(2),
                    ),
                  ),
                  Text(
                    song.title,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: foreground,
                      fontSize: 20,
                      fontWeight: FontWeight.w800,
                      letterSpacing: -0.4,
                      height: 1.15,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    song.artist,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: muted,
                      fontSize: 13.5,
                      fontWeight: FontWeight.w500,
                      height: 1.25,
                    ),
                  ),
                  if (album != null) ...[
                    const SizedBox(height: 8),
                    Text(
                      album.toUpperCase(),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontFamily: 'DMMono',
                        color: foreground.withValues(alpha: .46),
                        fontSize: 9.5,
                        letterSpacing: 1.1,
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ),
        ),
      ],
    );
  }
}
