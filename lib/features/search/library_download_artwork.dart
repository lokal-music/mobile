import 'dart:io';
import 'dart:typed_data';

import 'package:http/http.dart' as http;

import 'package:flick/features/discovery/discovery_http.dart';
import 'package:flick/features/player/widgets/player_artwork_quality.dart';
import 'package:flick/services/artwork_pixel_validation.dart';

/// A prepared online song can carry a validated cache file rather than a URL.
/// Re-read and normalize it before import; never persist its temporary path.
///
/// For HTTPS URLs, tries upgraded same-image CDN candidates from
/// [PlayerArtworkQuality.candidates] and selects the highest-resolution
/// decoded image, falling back to the original URL if an upgraded variant is
/// unavailable or smaller.
Future<ValidatedArtwork?> readLibraryDownloadArtworkInfo(
  String location, {
  http.Client? client,
}) async {
  final uri = Uri.tryParse(location);
  if (uri == null) return null;
  try {
    if (uri.scheme == 'https') {
      final transport = client ?? http.Client();
      ValidatedArtwork? best;
      final deadline = DateTime.now().add(const Duration(seconds: 15));
      try {
        for (final candidate in PlayerArtworkQuality.candidates(location)) {
          final remaining = deadline.difference(DateTime.now());
          if (remaining <= Duration.zero) break;
          final candidateUri = Uri.tryParse(candidate);
          if (candidateUri == null || candidateUri.scheme != 'https') continue;
          try {
            final body = BytesBuilder(copy: false);
            await DiscoveryHttp(transport).transfer(
              candidateUri,
              headers: const {'Accept': 'image/*'},
              maxBytes: artworkMaxBytes,
              deadline: remaining,
              followArtworkRedirects: true,
              onChunk: body.add,
            );
            final validated = await validateArtworkBytes(
              body.takeBytes(),
              ensureJpeg: true,
            );
            if (validated == null) continue;
            if (best == null ||
                validated.shortSide > best.shortSide ||
                (validated.shortSide == best.shortSide &&
                    validated.width * validated.height >
                        best.width * best.height)) {
              best = validated;
            }
            if (validated.shortSide >= 1000) break;
          } catch (_) {
            // A failed upgraded variant must not discard a valid fallback.
          }
        }
      } finally {
        if (client == null) transport.close();
      }
      return best;
    } else if (uri.scheme.isEmpty || uri.scheme == 'file') {
      final file = uri.scheme == 'file' ? File.fromUri(uri) : File(location);
      if (!await file.exists() || await file.length() > artworkMaxBytes) {
        return null;
      }
      final bytes = await file.readAsBytes();
      return await validateArtworkBytes(bytes, ensureJpeg: true);
    }
    return null;
  } catch (_) {
    return null;
  }
}

Future<Uint8List?> readLibraryDownloadArtwork(
  String location, {
  http.Client? client,
}) async => (await readLibraryDownloadArtworkInfo(location, client: client))?.bytes;
