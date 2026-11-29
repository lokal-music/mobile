import '../../models/song.dart';
import 'library_song_identity.dart';

/// A concrete desktop-library selection. All IDs refer to recordings already
/// synced from the *active* paired desktop; no metadata-based fallback.
class DesktopLibrarySelection {
  const DesktopLibrarySelection({
    required this.trackId,
    required this.trackIds,
    this.trackIndex,
  });
  final String trackId;
  final List<String> trackIds;
  final int? trackIndex;
}

/// Resolves the paired desktop track ID for a single [song] using direct
/// desktop metadata, optional [boundDesktopId] (LinkSongBindings), and
/// [PreferredLibrarySongIndex] deduplication (including when an offline
/// collection view replaced [song.id] while preserving its local [filePath]).
String? desktopIdForSong({
  required Song song,
  required PreferredLibrarySongIndex index,
  required int desktopServerId,
  String? Function(Song song)? boundDesktopId,
  Map<String, String>? phoneIdByFilePath,
}) {
  if (song.sourceType == 'lokal' ||
      (song.sourceType == null && song.remoteId != null)) {
    // A downloaded/reorganized PC original retains its desktop ID even
    // after its local audio path and sourceType become phone-owned.
    if (song.remoteServerId != desktopServerId ||
        song.remoteId?.isNotEmpty != true ||
        song.filePath?.startsWith('ghost://') == true) {
      return null;
    }
    return song.remoteId;
  }
  final bound = boundDesktopId?.call(song);
  if (bound != null &&
      bound.isNotEmpty &&
      song.filePath?.startsWith('ghost://') != true) {
    return bound;
  }
  List<Song>? matched = index.desktopCopiesByPhoneId[song.id];
  if ((matched == null || matched.isEmpty) &&
      song.filePath?.isNotEmpty == true &&
      phoneIdByFilePath != null) {
    final canonicalPhoneId = phoneIdByFilePath[song.filePath!];
    if (canonicalPhoneId != null) {
      matched = index.desktopCopiesByPhoneId[canonicalPhoneId];
    }
  }
  final fromDesktop = (matched ?? const <Song>[]).where(
    (copy) =>
        copy.remoteServerId == desktopServerId &&
        copy.remoteId?.isNotEmpty == true &&
        copy.filePath?.startsWith('ghost://') != true,
  );
  if (fromDesktop.length != 1) return null;
  return fromDesktop.single.remoteId;
}

/// Use the *same* matching decisions that hide duplicated PC rows in Mobile.
/// A local-only track stays unsupported for remote playback, and two possible
/// desktop recordings are ambiguous (never silently pick the first).
DesktopLibrarySelection? desktopLibrarySelection({
  required Song selected,
  required List<Song>? playlist,
  required PreferredLibrarySongIndex index,
  required int desktopServerId,
  String? Function(Song song)? boundDesktopId,
  Map<String, String>? phoneIdByFilePath,
  int? playlistIndex,
}) {
  String? desktopId(Song song) => desktopIdForSong(
    song: song,
    index: index,
    desktopServerId: desktopServerId,
    boundDesktopId: boundDesktopId,
    phoneIdByFilePath: phoneIdByFilePath,
  );

  final trackId = desktopId(selected);
  if (trackId == null) return null;

  // A mixed local playlist may contain tracks absent from the desktop.
  // Preserve order for those with verified PC copies; never block a matched
  // selection because an unrelated phone-only entry happens to be nearby.
  final items = playlist ?? <Song>[selected];
  final preserveDuplicates =
      playlistIndex != null &&
      playlistIndex >= 0 &&
      playlistIndex < items.length;
  final trackIds = <String>[];
  final seen = <String>{};
  int? resolvedTrackIndex;
  for (var i = 0; i < items.length; i++) {
    final id = desktopId(items[i]);
    if (id == null) continue;
    if (preserveDuplicates) {
      if (i == playlistIndex && id == trackId) {
        resolvedTrackIndex = trackIds.length;
      }
      trackIds.add(id);
    } else if (seen.add(id)) {
      trackIds.add(id);
    }
  }
  if (preserveDuplicates) {
    if (resolvedTrackIndex == null) {
      final existing = trackIds.indexOf(trackId);
      if (existing >= 0) {
        resolvedTrackIndex = existing;
      } else {
        trackIds.insert(0, trackId);
        resolvedTrackIndex = 0;
      }
    }
  } else if (seen.add(trackId)) {
    trackIds.insert(0, trackId);
  }
  return DesktopLibrarySelection(
    trackId: trackId,
    trackIds: trackIds,
    trackIndex: resolvedTrackIndex,
  );
}

/// Resolve shared recordings, including saved playlist metadata, when the
/// phone has no desktop Song row. Query candidates come from the paired
/// desktop's existing /api/remote/library/tracks endpoint. Only the same
/// recording-level match used for library deduplication may authorize an ID.
String? matchedDesktopIdFromCandidates({
  required Song selected,
  required List<Map<String, dynamic>> candidates,
  required int desktopServerId,
}) {
  if (selected.sourceType != null ||
      selected.filePath?.startsWith('ghost://') == true ||
      selected.duration <= Duration.zero)
    return null;

  final remoteSongs = <Song>[];
  final seen = <String>{};
  for (final row in candidates) {
    final id = row['id']?.toString();
    final seconds = row['duration'];
    if (id == null ||
        id.isEmpty ||
        !seen.add(id) ||
        seconds is! num ||
        !seconds.isFinite ||
        seconds <= 0)
      continue;
    remoteSongs.add(
      Song(
        id: 'desktop-candidate:$id',
        title: row['title']?.toString() ?? '',
        artist: row['artist']?.toString() ?? '',
        album: row['album']?.toString(),
        albumArtist: row['album_artist']?.toString(),
        duration: Duration(milliseconds: (seconds * 1000).round()),
        fileType: row['fileType']?.toString() ?? 'unknown',
        filePath: 'lokal://$desktopServerId/${Uri.encodeComponent(id)}',
        sourceType: 'lokal',
        remoteId: id,
        remoteServerId: desktopServerId,
      ),
    );
  }
  final indexed = preferredLibrarySongIndex(
    remoteSongs,
    recordingReferences: [selected],
  );
  final copies = indexed.desktopCopiesByPhoneId[selected.id] ?? const <Song>[];
  // Zero matches and multiple matching desktop recordings are both unsafe.
  return copies.length == 1 ? copies.single.remoteId : null;
}

/// The UI can drive a target without claiming it is the local native engine.
abstract interface class RemotePlaybackTarget {
  String get outputName;
  Future<void> play(Song song, {List<Song>? queue});
  Future<void> pause();
  Future<void> resume();
  Future<void> seek(Duration position);
  Future<void> next();
  Future<void> previous();
  Future<void> setVolume(double value);
  Future<void> removeFromQueue(int index);
  Future<void> reorderQueue(int from, int to);
}

class DesktopPlaybackTarget implements RemotePlaybackTarget {
  DesktopPlaybackTarget({required this.outputName, required this.command});
  @override
  final String outputName;
  final Future<void> Function(String, Object?) command;
  Map<String, dynamic> _track(Song song) => {
    'id': song.sourceType == 'lokal' ? song.remoteId : song.id,
    'title': song.title,
    'artist': song.artist,
    'album': song.album ?? '',
    'duration': song.duration.inMilliseconds / 1000,
  };
  @override
  Future<void> play(Song song, {List<Song>? queue}) {
    final songs = queue ?? [song],
        index = (queue ?? [song]).indexWhere((entry) => entry.id == song.id);
    return command('handoff', {
      'queue': songs.map(_track).toList(),
      'index': index < 0 ? 0 : index,
      'positionMs': 0,
    });
  }

  /// Play actual desktop library files, not file paths from the phone and not
  /// an unconstrained album/title metadata match.
  Future<void> playLibrarySelection(DesktopLibrarySelection selection) =>
      command('playLibraryTrack', {
        'trackId': selection.trackId,
        'trackIds': selection.trackIds,
        if (selection.trackIndex != null) 'trackIndex': selection.trackIndex,
      });

  Future<void> queueDesktopTrack(String trackId) => command('queueTracks', {
    'trackIds': [trackId],
  });

  @override
  Future<void> pause() => command('pause', null);
  @override
  Future<void> resume() => command('play', null);
  @override
  Future<void> seek(Duration position) =>
      command('seek', position.inMilliseconds / 1000);
  @override
  Future<void> next() => command('next', null);
  @override
  Future<void> previous() => command('prev', null);
  @override
  Future<void> setVolume(double value) => command('volume', value);
  @override
  Future<void> removeFromQueue(int index) =>
      command('removeFromQueue', {'index': index});
  @override
  Future<void> reorderQueue(int from, int to) =>
      command('reorderQueue', {'from': from, 'to': to});
  Future<void> addToQueue(Song song) =>
      command('queueFromMetadata', {'track': _track(song)});
}
