import 'dart:convert';

import 'package:flick/features/discovery/discovery_models.dart';
import 'package:flick/features/morneye/morneye_catalogue_metadata.dart';
import 'package:flick/features/morneye/morneye_packages.dart';
import 'package:flick/features/search/library_download.dart';
import 'package:flick/models/song.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

void main() {
  test('MorneyeTrack extracts nested album, albumArtist, year, and genre', () {
    final track = MorneyeTrack.of({
      'id': 'B012345678',
      'name': 'Periodico de Ayer',
      'artists': ['Hector Lavoe'],
      'album': {
        'id': 'B0ALBUM001',
        'title': 'De Ti Depende',
        'albumArtist': 'Hector Lavoe',
        'releaseDate': '1976-01-01',
        'genres': ['Salsa', 'Latin'],
      },
      'trackNumber': 2,
      'discNumber': 1,
    }, 'a-amazon0001');

    expect(track.album, 'De Ti Depende');
    expect(track.albumId, 'B0ALBUM001');
    expect(track.albumArtist, 'Hector Lavoe');
    expect(track.year, 1976);
    expect(track.genre, 'Salsa');
    expect(track.trackNumber, 2);
    expect(track.discNumber, 1);
  });

  test(
    'morneyeMergeTrackMetadata never overwrites resolved fields with placeholders or blanks',
    () {
      final merged = morneyeMergeTrackMetadata(
        {
          'id': 'B012345678',
          'album': 'Real Album',
          'album_name': 'Real Album',
          'album_artist': 'Main Artist',
          'year': 2024,
          'track_number': 5,
        },
        {
          'album': 'Unknown Album',
          'album_name': '',
          'album_artist': '   ',
          'year': 0,
          'track_number': null,
          'genre': 'Electronic',
        },
      );

      expect(merged['album'], 'Real Album');
      expect(merged['album_name'], 'Real Album');
      expect(merged['album_artist'], 'Main Artist');
      expect(merged['year'], 2024);
      expect(merged['track_number'], 5);
      expect(merged['genre'], 'Electronic');
    },
  );

  test(
    'MorneyeCatalogueMetadata backfills missing Amazon album, year, track and genre',
    () async {
      final client = MockClient((request) async {
        return http.Response(
          jsonEncode({
            'results': [
              {
                'wrapperType': 'track',
                'trackName': 'Periodico de Ayer',
                'artistName': 'Hector Lavoe',
                'collectionName': 'De Ti Depende',
                'collectionArtistName': 'Hector Lavoe',
                'releaseDate': '1976-01-01T08:00:00Z',
                'trackNumber': 2,
                'discNumber': 1,
                'trackCount': 8,
                'primaryGenreName': 'Salsa y Tropical',
                'trackTimeMillis': 411000,
              },
            ],
          }),
          200,
          headers: {'content-type': 'application/json'},
        );
      });

      final enriched = await MorneyeCatalogueMetadata.enrichSearchResults(
        [
          {
            'id': 'B0TEST0001',
            'name': 'Periodico de Ayer',
            'artists': 'Hector Lavoe',
            'duration_ms': 411000,
          },
        ],
        needsEnrichment: (t) =>
            morneyeAlbumName(t) == null || morneyeYear(t) == null,
        merge: morneyeFillMissingTrackMetadata,
        client: client,
      );

      expect(enriched.single['album'], 'De Ti Depende');
      expect(enriched.single['album_artist'], 'Hector Lavoe');
      expect(enriched.single['year'], 1976);
      expect(enriched.single['track_number'], 2);
      expect(enriched.single['genre'], 'Salsa y Tropical');

      final miss = await MorneyeCatalogueMetadata.lookupTrack(
        title: 'Completely Different Song',
        artist: 'Someone Else',
        durationMs: 200000,
        client: client,
      );
      expect(miss, isNull);
    },
  );

  test('DiscoveryTrack.withResolvedMetadata fills missing fields only', () {
    const original = DiscoveryTrack(
      id: 'B012345678',
      title: 'Track',
      artist: 'Artist',
      source: DiscoverySource.morneye,
      album: 'Existing Album',
    );
    final updated = original.withResolvedMetadata(
      album: 'Other Album',
      albumArtist: 'Album Owner',
      trackNumber: 3,
      discNumber: 1,
      year: 2025,
      genre: 'Rock',
    );
    expect(updated.album, 'Existing Album');
    expect(updated.albumArtist, 'Album Owner');
    expect(updated.trackNumber, 3);
    expect(updated.discNumber, 1);
    expect(updated.year, 2025);
    expect(updated.genre, 'Rock');
  });

  test('LibraryDownloader.tagFieldsForDownload preserves metadata on Android', () {
    debugDefaultTargetPlatformOverride = TargetPlatform.android;
    addTearDown(() => debugDefaultTargetPlatformOverride = null);
    final fields = LibraryDownloader.tagFieldsForDownload(
      const Song(
        id: 'android-song',
        title: 'Track',
        artist: 'Artist',
        album: 'De Ti Depende',
        albumArtist: 'Hector Lavoe',
        trackNumber: 2,
        discNumber: 1,
        genre: 'Salsa',
        year: 1976,
        duration: Duration(minutes: 6, seconds: 51),
        fileType: 'FLAC',
      ),
      null,
    );
    expect(fields.album, 'De Ti Depende');
    expect(fields.albumArtist, 'Hector Lavoe');
    expect(fields.trackNumber, 2);
    expect(fields.discNumber, 1);
    expect(fields.genre, 'Salsa');
    expect(fields.year, 1976);
  });
}
