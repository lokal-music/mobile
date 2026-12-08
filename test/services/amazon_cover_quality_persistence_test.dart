import 'dart:io';
import 'dart:typed_data';

import 'package:flick/features/search/library_download_artwork.dart';
import 'package:flick/services/album_art_service.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:image/image.dart' as img;
import 'package:path/path.dart' as p;

Uint8List _jpegBytes(int size) {
  final image = img.Image(width: size, height: size);
  img.fill(image, color: img.ColorRgb8(42, 120, 210));
  return Uint8List.fromList(img.encodeJpg(image, quality: 90));
}

void main() {
  test(
    'readLibraryDownloadArtworkInfo upgrades Amazon thumbnail URL to full-res candidate',
    () async {
      final small = _jpegBytes(160);
      final large = _jpegBytes(1000);
      final requested = <String>[];
      final client = MockClient.streaming((request, _) async {
        final url = request.url.toString();
        requested.add(url);
        final body = url.contains('._AC_UX160_.') ? small : large;
        return http.StreamedResponse(
          Stream.value(body),
          200,
          headers: {'content-type': 'image/jpeg'},
        );
      });

      final result = await readLibraryDownloadArtworkInfo(
        'https://m.media-amazon.com/images/I/cover123._AC_UX160_.jpg',
        client: client,
      );

      expect(result, isNotNull);
      expect(result!.shortSide, 1000);
      expect(
        requested,
        ['https://m.media-amazon.com/images/I/cover123.jpg'],
      );
    },
  );

  test(
    'readLibraryDownloadArtworkInfo falls back when upgraded Amazon URL returns a tiny placeholder',
    () async {
      final placeholder = _jpegBytes(64);
      final fallback = _jpegBytes(500);
      final requested = <String>[];
      final client = MockClient.streaming((request, _) async {
        final url = request.url.toString();
        requested.add(url);
        final body = url.contains('._AC_SL500_.') ? fallback : placeholder;
        return http.StreamedResponse(
          Stream.value(body),
          200,
          headers: {'content-type': 'image/jpeg'},
        );
      });

      final result = await readLibraryDownloadArtworkInfo(
        'https://m.media-amazon.com/images/I/cover123._AC_SL500_.jpg',
        client: client,
      );

      expect(result, isNotNull);
      expect(result!.shortSide, 500);
      expect(requested, [
        'https://m.media-amazon.com/images/I/cover123.jpg',
        'https://m.media-amazon.com/images/I/cover123._AC_SL500_.jpg',
      ]);
    },
  );

  test(
    'AlbumArtService protects override and repair artwork paths and caches authoritative updates',
    () async {
      final root = await Directory.systemTemp.createTemp('lokal_art_guard_');
      addTearDown(() => root.delete(recursive: true));

      final overrideFile = File(
        p.join(root.path, 'album_art_overrides', 'abc123.cover'),
      );
      await overrideFile.parent.create(recursive: true);
      await overrideFile.writeAsBytes(_jpegBytes(800));

      final repairFile = File(
        p.join(root.path, 'album_art_repairs', 'def456.cover'),
      );
      await repairFile.parent.create(recursive: true);
      await repairFile.writeAsBytes(_jpegBytes(1000));

      final embeddedFile = File(
        p.join(root.path, 'artwork', 'embedded-artwork:0123456789abcdef'),
      );
      await embeddedFile.parent.create(recursive: true);
      await embeddedFile.writeAsBytes(_jpegBytes(160));

      expect(AlbumArtService.isProtectedArtworkPath(overrideFile.path), isTrue);
      expect(AlbumArtService.isProtectedArtworkPath(repairFile.path), isTrue);
      expect(
        AlbumArtService.isProtectedArtworkPath(embeddedFile.path),
        isFalse,
      );
      expect(
        AlbumArtService.isProtectedArtworkPath(
          p.join(root.path, 'album_art_overrides', 'missing.cover'),
        ),
        isFalse,
      );

      const audioPath = '/music/Artist/Album/Track.flac';
      AlbumArtService.instance.rememberAuthoritativeArtworkPath(
        audioPath,
        overrideFile.path,
      );
      expect(
        AlbumArtService.instance.cachedArtworkPathFor(audioPath),
        overrideFile.path,
      );
    },
  );
}
