import 'package:flick/features/search/download_activity.dart';
import 'dart:async';

import 'package:flick/services/link/link_download_outbox.dart';

import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';

import 'package:flick/data/entities/song_entity.dart';
import 'package:flick/data/repositories/song_repository.dart';
import 'package:flick/features/discovery/discovery_models.dart';
import 'package:flick/services/catalogue_quality.dart';
import 'package:flick/models/song.dart';
import 'package:flick/core/utils/library_metadata_placeholders.dart';
import 'package:flick/services/atmos_diagnostics.dart';
import 'package:flick/services/lyrics_service.dart';
import 'package:flick/services/album_art_import_service.dart';
import 'package:flick/services/artwork_pixel_validation.dart';
import 'package:flick/services/music_folder_service.dart';
import 'package:flick/services/music_library_path.dart';
import 'package:flick/src/rust/api/metadata_editor.dart' as rust_metadata;
import 'library_download_artwork.dart';

/// A library folder, with where it is on disk when Android says.
class LibraryDownloadFolder {
  const LibraryDownloadFolder({
    required this.uri,
    required this.name,
    this.path,
  });

  final String uri;
  final String name;
  final String? path;
}

/// Destination metadata returned when Android writes a file through SAF or
/// MediaStore rather than direct POSIX I/O.
typedef ScopedStorageSavedFile = ({String uri, String name, String? path});

/// Where a song saved to the library went.
class LibraryDownloadResult {
  const LibraryDownloadResult({
    required this.path,
    required this.folderName,
    required this.fallback,
  });

  final String path;

  /// The library folder it is in.
  final String folderName;

  /// True when no library folder could be written to, so it went to Lokal's
  /// own Downloads folder (now part of the library).
  final bool fallback;
}

/// Saves a song found online (already downloaded and checked into the
/// playback cache by [OnlineSource.play]) to your library, as desktop's
/// "Save to library": copied into Artist/Album inside your
/// first writable library folder (else into Music/Lokal Downloads/Artist/Album,
/// which then becomes a library folder), tagged, given its cover and added
/// to the library straight away.
class LibraryDownloader {
  LibraryDownloader({
    Future<List<LibraryDownloadFolder>> Function()? folders,
    this.fallbackRoot,
    Future<void> Function(String path, String name)? registerFolder,
    Future<void> Function(SongEntity entity)? upsert,
    Future<bool> Function(String path, Song song, LyricsData? lyrics)? tag,
    Future<rust_metadata.TagReadResult> Function(String path)? readTags,
    Future<LyricsData?> Function(Song song)? lyricsLookup,
    Future<void> Function(String path, Song song, String artwork)? cover,
    Future<void> Function(List<String> paths)? indexMedia,
    Future<ScopedStorageSavedFile?> Function({
      required String folderTreeUri,
      required String sourcePath,
      required List<String> directories,
      required String fileName,
    })?
    copyViaSaf,
    Future<ScopedStorageSavedFile?> Function({
      required String sourcePath,
      required List<String> directories,
      required String fileName,
      required String rootDirectory,
    })?
    saveViaMediaStore,
    DateTime Function()? now,
  }) : _folders = folders ?? _savedFolders,
       _registerFolder = registerFolder ?? _register,
       _upsert = upsert ?? SongRepository().upsertSong,
       _tag = tag ?? _writeTags,
       _readTags = readTags ?? ((path) => rust_metadata.readTags(path: path)),
       _lyricsLookup = lyricsLookup ?? _getDownloadLyrics,
       _cover = cover ?? _applyCover,
       _indexMedia = indexMedia ?? MusicFolderService().indexMediaFiles,
       _copyViaSaf = copyViaSaf ?? _defaultCopyViaSaf,
       _saveViaMediaStore = saveViaMediaStore ?? _defaultSaveViaMediaStore,
       _now = now ?? DateTime.now;

  static const folderName = 'Lokal Downloads';
  static const _storageChannel = MethodChannel('com.mossapps.flick/storage');

  /// Optional destination override. Otherwise use Android's shared Music or
  /// the persistent app-owned Music directory on iPhone.
  final String? fallbackRoot;
  final Future<List<LibraryDownloadFolder>> Function() _folders;
  final Future<void> Function(String path, String name) _registerFolder;
  final Future<void> Function(SongEntity entity) _upsert;
  final Future<bool> Function(String path, Song song, LyricsData? lyrics) _tag;
  final Future<rust_metadata.TagReadResult> Function(String path) _readTags;
  final Future<LyricsData?> Function(Song song) _lyricsLookup;
  final Future<void> Function(String path, Song song, String artwork) _cover;
  final Future<void> Function(List<String> paths) _indexMedia;
  final Future<ScopedStorageSavedFile?> Function({
    required String folderTreeUri,
    required String sourcePath,
    required List<String> directories,
    required String fileName,
  })
  _copyViaSaf;
  final Future<ScopedStorageSavedFile?> Function({
    required String sourcePath,
    required List<String> directories,
    required String fileName,
    required String rootDirectory,
  })
  _saveViaMediaStore;
  final DateTime Function() _now;

  static Future<ScopedStorageSavedFile?> _defaultCopyViaSaf({
    required String folderTreeUri,
    required String sourcePath,
    required List<String> directories,
    required String fileName,
  }) async {
    if (defaultTargetPlatform != TargetPlatform.android) return null;
    if (Uri.tryParse(folderTreeUri)?.scheme != 'content') return null;
    try {
      final result = await _storageChannel.invokeMapMethod<String, dynamic>(
        'copyMusicToFolder',
        {
          'folderTreeUri': folderTreeUri,
          'sourcePath': sourcePath,
          'directorySegments': directories,
          'fileName': fileName,
        },
      );
      final uri = result?['uri'] as String?;
      final name = result?['name'] as String?;
      if (uri == null || uri.isEmpty || name == null || name.isEmpty) {
        return null;
      }
      final path = result?['path'] as String?;
      return (
        uri: uri,
        name: name,
        path: path != null && path.isNotEmpty ? path : null,
      );
    } on MissingPluginException {
      return null;
    } on PlatformException {
      return null;
    }
  }

  static Future<ScopedStorageSavedFile?> _defaultSaveViaMediaStore({
    required String sourcePath,
    required List<String> directories,
    required String fileName,
    required String rootDirectory,
  }) async {
    if (defaultTargetPlatform != TargetPlatform.android) return null;
    try {
      final result = await _storageChannel.invokeMapMethod<String, dynamic>(
        'saveMusicToMediaStore',
        {
          'sourcePath': sourcePath,
          'directorySegments': directories,
          'fileName': fileName,
          'rootDirectory': rootDirectory,
        },
      );
      final uri = result?['uri'] as String?;
      final name = result?['name'] as String?;
      if (uri == null || uri.isEmpty || name == null || name.isEmpty) {
        return null;
      }
      final path = result?['path'] as String?;
      return (
        uri: uri,
        name: name,
        path: path != null && path.isNotEmpty ? path : null,
      );
    } on MissingPluginException {
      return null;
    } on PlatformException {
      return null;
    }
  }

  static Future<List<LibraryDownloadFolder>> _savedFolders() async {
    final service = MusicFolderService();
    return [
      for (final folder in await service.getSavedFolders())
        LibraryDownloadFolder(
          uri: folder.uri,
          name: folder.displayName,
          path: (await service.resolveStorageInfo(folder.uri)).fsPath,
        ),
    ];
  }

  static Future<void> _register(String path, String name) =>
      MusicFolderService().addLocalFolder(path, name);

  /// The saved file must carry usable lyrics, not just its cover and names.
  /// Online lookup is best-effort and bounded; a provider outage never blocks
  /// the audio download. Prefer the cached file's lyrics when they are better.
  static Future<LyricsData?> _getDownloadLyrics(Song song) async {
    return LyricsService()
        .loadLyricsForSong(song, fetchOnline: true)
        .timeout(const Duration(seconds: 14), onTimeout: () => null);
  }

  static String? portableLyrics(LyricsData? data) {
    if (data == null || data.lines.isEmpty) return null;
    final content = data.isSynchronized
        ? LyricsService().buildLrcContent(
            lines: [
              for (final line in data.lines)
                LyricsLine(
                  timestamp: line.timestamp,
                  text: line.text,
                  translation: line.translation,
                ),
            ],
          )
        : data.lines
              .map((l) => l.text)
              .where((s) => s.trim().isNotEmpty)
              .join('\n');
    return content.trim().isEmpty ? null : content;
  }

  static Future<bool> _writeTags(
    String path,
    Song song,
    LyricsData? lyrics,
  ) async {
    try {
      final result = await rust_metadata.writeTags(
        path: path,
        fields: tagFieldsForDownload(song, lyrics),
      );
      return result.success;
    } catch (_) {
      return false;
    }
  }

  static String? _text(String? value) =>
      value?.trim().isNotEmpty == true ? value!.trim() : null;
  static int? _positive(int? value) =>
      value != null && value > 0 ? value : null;
  static String? _album(String? value) {
    final text = _text(value);
    return isUnknownLibraryAlbum(text) ? null : text;
  }
  static String? _albumArtist(String? value) {
    final text = _text(value);
    return isUnknownLibraryArtist(text) ? null : text;
  }

  /// Null fields preserve existing embedded tags in the native writer.
  @visibleForTesting
  static rust_metadata.TagEditFields tagFieldsForDownload(
    Song song,
    LyricsData? lyrics,
  ) {
    final ios = defaultTargetPlatform == TargetPlatform.iOS;
    return rust_metadata.TagEditFields(
      title: song.title,
      artist: song.artist,
      album: ios ? _album(song.album) : song.album,
      albumArtist: ios ? _albumArtist(song.albumArtist) : null,
      trackNumber: ios ? _positive(song.trackNumber) : null,
      discNumber: ios ? _positive(song.discNumber) : null,
      genre: ios ? _text(song.genre) : null,
      year: ios ? _positive(song.year) : null,
      lyrics: portableLyrics(lyrics),
    );
  }

  static Future<void> _applyCover(String path, Song song, String location) async {
    final bytes = await readLibraryDownloadArtwork(location);
    if (bytes == null) {
      throw const AlbumArtImportException('The download cover is unavailable.');
    }
    await AlbumArtImportService.instance.applyImageBytesToSong(
      song: _withPath(song, path),
      bytes: bytes,
    );
  }

  static Song _withPath(Song song, String path) => Song(
    id: song.id,
    title: song.title,
    artist: song.artist,
    album: song.album,
    duration: song.duration,
    fileType: song.fileType,
    filePath: path,
    folderUri: song.folderUri,
  );

  static int? _preparedBitrateKbps(Song song) {
    final match = RegExp(
      r'(\d+(?:\.\d+)?)\s*(?:kbps|kb/s|kbit/s)',
      caseSensitive: false,
    ).firstMatch(song.resolution ?? '');
    final value = double.tryParse(match?.group(1) ?? '');
    if (value == null || !value.isFinite || value <= 0) return null;
    return value.round();
  }

  /// A file name for [song]: "Artist - Title.ext", without characters file
  /// systems refuse.
  static String fileName(Song song, String extension) {
    final base = '${song.artist} - ${song.title}'
        .replaceAll(RegExp(r'[\\/:*?"<>|\x00-\x1f]'), ' ')
        .replaceAll(RegExp(r'\s+'), ' ')
        .replaceAll(RegExp(r'^[\s.]+|[\s.]+$'), '');
    final name = RegExp(r'[\p{L}\p{N}]', unicode: true).hasMatch(base)
        ? base
        : 'Song';
    return '${name.length > 120 ? name.substring(0, 120).trim() : name}'
        '$extension';
  }

  static bool _inside(String child, String parent) =>
      p.equals(child, parent) || p.isWithin(parent, child);

  /// Maps an Android shared Music path (`/storage/emulated/0/Music/...` or
  /// `/sdcard/Music/...`) to MediaStore `RELATIVE_PATH` subdirectories under
  /// `Music/`, or null if [fsPath] is not under shared Music storage.
  static List<String>? _mediaStoreSubdirectoriesForPath(
    String? fsPath,
    List<String> directories,
  ) {
    if (fsPath == null || fsPath.isEmpty) return null;
    final normalized = fsPath.replaceAll('\\', '/').replaceFirst(RegExp(r'/+$'), '');
    final match = RegExp(
      r'^/(?:storage/emulated/\d+|sdcard)/Music(?:/(.*))?$',
    ).firstMatch(normalized);
    if (match == null) return null;
    final rest = match.group(1);
    final prefix = (rest == null || rest.isEmpty)
        ? const <String>[]
        : rest.split('/').where((s) => s.isNotEmpty).toList();
    return [...prefix, ...directories];
  }

  /// Derives the real `Lokal Downloads` root from a MediaStore-returned file
  /// path (e.g. `/storage/emulated/150/Music/Lokal Downloads/Artist/Album/x`
  /// in Samsung Secure Folder -> `/storage/emulated/150/Music/Lokal Downloads`).
  static String _deriveFallbackRoot(
    String? savedPath,
    int nestedDirectoryCount,
    String defaultRoot,
  ) {
    if (savedPath == null ||
        savedPath.isEmpty ||
        savedPath.startsWith('content://')) {
      return defaultRoot;
    }
    var current = p.dirname(savedPath);
    for (var i = 0; i < nestedDirectoryCount; i++) {
      final parent = p.dirname(current);
      if (parent == current) return defaultRoot;
      current = parent;
    }
    if (p.basename(current) != folderName) return defaultRoot;
    return current;
  }

  /// Copies [prepared] into the library. [artwork] is the cover to give it.
  Future<LibraryDownloadResult> save(Song prepared, {String? artwork}) =>
      DownloadActivity.instance.run(
        title: prepared.title,
        artist: prepared.artist,
        task: () async {
          DownloadActivity.instance.status('Saving');
          final result = await _save(prepared, artwork: artwork);
          DownloadActivity.instance.saved(result.path);
          return result;
        },
      );

  Future<LibraryDownloadResult> _save(Song prepared, {String? artwork}) async {
    if (prepared.atmosEncoded) {
      AtmosDiagnostics.record('library_save_start', {
        'codec': prepared.fileType.toUpperCase() == 'AC-4' ? 'ac4' : 'eac3_joc',
        'stage': 'copy',
      });
    }
    final source = prepared.filePath;
    if (source == null || !File(source).existsSync()) {
      throw const DiscoveryException('The downloaded song is gone. Try again.');
    }
    final extension = p.extension(source).toLowerCase();
    // Mark saved Atmos files in the filename as well as the DB. A later
    // filesystem scan may replace the codec field with the MP4 container
    // extension; the suffix keeps the original Dolby codec identifiable.
    final savedExtension = prepared.atmosEncoded
        ? (prepared.fileType.toUpperCase() == 'AC-4'
              ? '.ac4.atmos$extension'
              : '.atmos$extension')
        : extension;
    final folders = await _folders();
    final directories = MusicLibraryPath.directories(
      artist: prepared.artist,
      album: prepared.album,
      albumArtist: prepared.albumArtist,
    );
    final baseFileName = fileName(prepared, savedExtension);

    var targets =
        <
          ({
            String? dir,
            String? root,
            String uri,
            String name,
            List<String> directories,
            List<String>? mediaStoreDirectories,
            bool fallback,
          })
        >[
          for (final folder in folders)
            if ((folder.path != null && folder.path!.isNotEmpty) ||
                Uri.tryParse(folder.uri)?.scheme == 'content')
              (
                dir: folder.path != null && folder.path!.isNotEmpty
                    ? p.joinAll([folder.path!, ...directories])
                    : null,
                root: folder.path != null && folder.path!.isNotEmpty
                    ? folder.path!
                    : null,
                uri: folder.uri,
                name: folder.name,
                directories: directories,
                mediaStoreDirectories: _mediaStoreSubdirectoriesForPath(
                  folder.path,
                  directories,
                ),
                fallback: false,
              ),
        ];
    final root =
        fallbackRoot ??
        (defaultTargetPlatform == TargetPlatform.iOS
            ? p.join((await getApplicationDocumentsDirectory()).path, 'Music')
            : '/storage/emulated/0/Music');
    final fallbackDir = p.join(root, folderName);
    final covering = folders
        .where((f) => f.path != null && _inside(fallbackDir, f.path!))
        .firstOrNull;
    final coveringSubdirs = covering?.path != null
        ? p
              .split(p.relative(fallbackDir, from: covering!.path!))
              .where((s) => s.isNotEmpty && s != '.')
              .toList()
        : const <String>[folderName];
    targets = [
      ...targets,
      (
        dir: p.joinAll([fallbackDir, ...directories]),
        root: covering?.path ?? fallbackDir,
        uri: covering?.uri ?? fallbackDir,
        name: covering?.name ?? folderName,
        directories: [...coveringSubdirs, ...directories],
        mediaStoreDirectories:
            fallbackRoot == null &&
                defaultTargetPlatform == TargetPlatform.android
            ? [folderName, ...directories]
            : _mediaStoreSubdirectoriesForPath(fallbackDir, directories),
        fallback: covering == null,
      ),
    ];

    Directory? stageDir;
    File? stagedFile;
    FileStat? stagedStat;
    LyricsData? stagedLyrics;
    var stagedTagged = false;

    Future<void> ensureStaged() async {
      if (stagedFile != null) return;
      stageDir = await Directory.systemTemp.createTemp('lokal_download_stage_');
      final stagedPath = p.join(stageDir!.path, 'staged$savedExtension');
      stagedFile = await File(source).copy(stagedPath);
      if (!prepared.atmosEncoded) {
        try {
          stagedLyrics = await _lyricsLookup(prepared);
        } catch (_) {
          // Lyrics failure must not prevent the download being saved.
        }
        stagedTagged = await _tag(stagedFile!.path, prepared, stagedLyrics);
      }
      stagedStat = await stagedFile!.stat();
    }

    try {
      for (final target in targets) {
        File? directCopy;
        if (target.dir != null) {
          try {
            final dir = Directory(target.dir!);
            await dir.create(recursive: true);
            var path = p.join(dir.path, baseFileName);
            for (var n = 2; File(path).existsSync(); n++) {
              path = p.join(
                dir.path,
                fileName(prepared, ' ($n)$savedExtension'),
              );
            }
            directCopy = await File(source).copy(path);
          } on FileSystemException {
            directCopy = null;
          }
        }

        if (directCopy != null) {
          final copy = directCopy;
          if (target.fallback) await _registerFolder(target.root!, folderName);
          // Rust tag editors may rewrite the MP4 audio sample description;
          // preserve AC-4/E-AC-3 JOC bitstream metadata byte for byte.
          LyricsData? lyrics;
          if (!prepared.atmosEncoded) {
            try {
              lyrics = await _lyricsLookup(prepared);
            } catch (_) {
              // Lyrics failure must not prevent the download being saved.
            }
          }
          final tagged = prepared.atmosEncoded
              ? false
              : await _tag(copy.path, prepared, lyrics);
          // The portable embedded tag stores plain/line LRC so other players do
          // not display "<word time>" markup. Preserve actual per-word timings
          // in a companion enhanced-LRC file that Lokal reads before the tag.
          if (!prepared.atmosEncoded &&
              lyrics?.isSynchronized == true &&
              lyrics!.lines.any((line) => line.words?.isNotEmpty == true)) {
            final enhanced = LyricsService().buildLrcContent(
              lines: lyrics.lines,
              song: prepared,
              length: prepared.duration,
            );
            try {
              await File(
                p.setExtension(copy.path, '.elrc'),
              ).writeAsString(enhanced);
            } catch (_) {
              // The audio and its embedded portable lyric are still valid.
            }
          }
          final stat = await copy.stat();
          return await _finalizeSavedSong(
            prepared: prepared,
            artwork: artwork,
            extension: extension,
            savedPath: copy.path,
            contentUri: null,
            folderUri: target.uri,
            folderName: target.name,
            relativeFolderPath: p
                .relative(target.dir!, from: target.root!)
                .replaceFirst(RegExp(r'^\.$'), ''),
            fallback: target.fallback,
            tagged: tagged,
            stat: stat,
          );
        }

        // Scoped storage (Android 10–16, including Samsung OneUI) denies raw
        // POSIX writes without MANAGE_EXTERNAL_STORAGE even when READ_MEDIA_AUDIO
        // and/or SAF folder access are granted. Stage & tag in app cache, then
        // stream through SAF or MediaStore.Audio.Media.
        final isSafTree = Uri.tryParse(target.uri)?.scheme == 'content';
        final canUseMediaStore = target.mediaStoreDirectories != null;
        if (!isSafTree && !canUseMediaStore) continue;

        await ensureStaged();

        ScopedStorageSavedFile? saved;
        var savedViaSaf = false;
        if (isSafTree) {
          saved = await _copyViaSaf(
            folderTreeUri: target.uri,
            sourcePath: stagedFile!.path,
            directories: target.directories,
            fileName: baseFileName,
          );
          savedViaSaf = saved != null;
        }
        if (saved == null && canUseMediaStore) {
          saved = await _saveViaMediaStore(
            sourcePath: stagedFile!.path,
            directories: target.mediaStoreDirectories!,
            fileName: baseFileName,
            rootDirectory: 'Music',
          );
        }
        if (saved == null) continue;

        if (savedViaSaf &&
            !prepared.atmosEncoded &&
            stagedLyrics?.isSynchronized == true &&
            stagedLyrics!.lines.any((line) => line.words?.isNotEmpty == true)) {
          final enhanced = LyricsService().buildLrcContent(
            lines: stagedLyrics!.lines,
            song: prepared,
            length: prepared.duration,
          );
          try {
            final elrcName = p.setExtension(saved.name, '.elrc');
            final elrcTemp = File(p.join(stageDir!.path, elrcName));
            await elrcTemp.writeAsString(enhanced);
            await _copyViaSaf(
              folderTreeUri: target.uri,
              sourcePath: elrcTemp.path,
              directories: target.directories,
              fileName: elrcName,
            );
          } catch (_) {
            // The audio and its embedded portable lyric are still valid.
          }
        }

        final savedPath = (saved.path != null && saved.path!.isNotEmpty)
            ? saved.path!
            : saved.uri;
        final registeredRoot = target.fallback
            ? _deriveFallbackRoot(
                saved.path,
                directories.length,
                target.root ?? fallbackDir,
              )
            : (target.root ?? target.uri);
        final effectiveFolderUri = target.fallback
            ? registeredRoot
            : target.uri;
        if (target.fallback) {
          await _registerFolder(registeredRoot, folderName);
        }

        var stat = stagedStat!;
        if (!savedPath.startsWith('content://')) {
          try {
            final diskStat = await File(savedPath).stat();
            if (diskStat.type != FileSystemEntityType.notFound &&
                diskStat.size > 0) {
              stat = diskStat;
            }
          } on FileSystemException {
            // Retain staged file stat when FUSE delays visibility.
          }
        }

        final relativeFolderPath = target.dir != null && target.root != null
            ? p
                  .relative(target.dir!, from: target.root!)
                  .replaceFirst(RegExp(r'^\.$'), '')
            : target.directories.join('/');

        return await _finalizeSavedSong(
          prepared: prepared,
          artwork: artwork,
          extension: extension,
          savedPath: savedPath,
          contentUri: saved.uri,
          folderUri: effectiveFolderUri,
          folderName: target.name,
          relativeFolderPath: relativeFolderPath,
          fallback: target.fallback,
          tagged: stagedTagged,
          stat: stat,
        );
      }
      throw const DiscoveryException(
        'Lokal couldn’t write to your music folders or to Music.',
      );
    } finally {
      if (stageDir != null) {
        try {
          await stageDir!.delete(recursive: true);
        } catch (_) {
          // Temp directory cleanup is best-effort.
        }
      }
    }
  }

  Future<LibraryDownloadResult> _finalizeSavedSong({
    required Song prepared,
    required String? artwork,
    required String extension,
    required String savedPath,
    required String? contentUri,
    required String folderUri,
    required String folderName,
    required String relativeFolderPath,
    required bool fallback,
    required bool tagged,
    required FileStat stat,
  }) async {
    final now = _now();
    final ios = defaultTargetPlatform == TargetPlatform.iOS;
    rust_metadata.TagReadResult? embedded;
    if (ios) {
      // Android's MediaStore indexes the saved file's tags. On iPhone we
      // must populate these ourselves; a completed sparse row otherwise
      // keeps a correctly tagged album looking like unrelated singles.
      try {
        embedded = await _readTags(savedPath);
      } catch (_) {
        /* Retry through background metadata. */
      }
    }
    await _upsert(
      SongEntity()
        ..filePath = savedPath
        ..mediaStoreUri = contentUri
        ..title = prepared.title
        ..artist = prepared.artist
        ..album = ios
            ? _album(prepared.album) ?? _album(embedded?.album)
            : prepared.album
        ..albumArtist = ios
            ? _albumArtist(prepared.albumArtist) ??
                  _albumArtist(embedded?.albumArtist)
            : null
        ..trackNumber = ios
            ? _positive(prepared.trackNumber) ??
                  _positive(embedded?.trackNumber)
            : null
        ..discNumber = ios
            ? _positive(prepared.discNumber) ?? _positive(embedded?.discNumber)
            : null
        ..genre = ios ? _text(prepared.genre) ?? _text(embedded?.genre) : null
        ..year = ios ? _positive(prepared.year) ?? _positive(embedded?.year) : null
        ..durationMs = prepared.duration.inMilliseconds
        ..fileType = prepared.atmosEncoded
            ? (prepared.fileType.toUpperCase() == 'AC-4'
                  ? 'AC-4'
                  : 'E-AC-3 JOC')
            : ios
            ? verifiedAudioCodec(prepared.fileType) ??
                  extension.replaceFirst('.', '').toUpperCase()
            : extension.replaceFirst('.', '').toUpperCase()
        ..fileSize = stat.size
        ..bitrate = ios ? _preparedBitrateKbps(prepared) : null
        ..sampleRate = prepared.sampleRate
        ..bitDepth = prepared.bitDepth
        ..dateAdded = now
        ..lastModified = stat.modified
        ..folderUri = folderUri
        ..relativeFolderPath = relativeFolderPath
        ..metadataComplete = !ios || embedded != null
        // Untagged: keep these names over the file's when rescanned.
        ..hasLocalEdits = !tagged,
    );
    // For JOC, do not embed artwork by rewriting the downloaded MP4.
    // Try explicit metadata first, then the prepared song's cached image.
    // Import copies that image to durable artwork storage before Android
    // indexes the file; iOS receives its persistent artwork path as well.
    if (!prepared.atmosEncoded) {
      final images = <String>{
        if (artwork?.trim().isNotEmpty == true) artwork!.trim(),
        if (prepared.albumArt?.trim().isNotEmpty == true)
          prepared.albumArt!.trim(),
      };
      if (identical(_cover, _applyCover) && images.length > 1) {
        ValidatedArtwork? best;
        for (final image in images) {
          final info = await readLibraryDownloadArtworkInfo(image);
          if (info == null) continue;
          if (best == null ||
              info.shortSide > best.shortSide ||
              (info.shortSide == best.shortSide &&
                  info.width * info.height > best.width * best.height)) {
            best = info;
          }
          if (info.shortSide >= 1000) break;
        }
        if (best != null) {
          try {
            await AlbumArtImportService.instance.applyImageBytesToSong(
              song: _withPath(prepared, savedPath).copyWith(folderUri: folderUri),
              bytes: best.bytes,
            );
          } catch (_) {
            // A failed cover write must not discard a saved download.
          }
        }
      } else {
        for (final image in images) {
          try {
            await _cover(
              savedPath,
              _withPath(prepared, savedPath).copyWith(folderUri: folderUri),
              image,
            );
            break;
          } catch (_) {
            // A failed remote cover must not discard a valid cached one.
          }
        }
      }
    }
    if (!savedPath.startsWith('content://')) {
      await _indexMedia([savedPath]);
    }
    unawaited(LinkDownloadOutbox.enqueue(savedPath));
    if (prepared.atmosEncoded) {
      AtmosDiagnostics.record('library_save_complete', {
        'codec': prepared.fileType.toUpperCase() == 'AC-4' ? 'ac4' : 'eac3_joc',
        'outcome': 'saved',
        'reason': fallback ? 'fallback_folder' : 'chosen_folder',
      });
    }
    return LibraryDownloadResult(
      path: savedPath,
      folderName: folderName,
      fallback: fallback,
    );
  }
}
