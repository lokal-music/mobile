import 'package:flutter_test/flutter_test.dart';
import 'package:flick/models/song.dart';
import 'package:flick/features/discovery/lastfm_discovery.dart';
import 'package:flick/services/online_radio_recommendations.dart';

Song sample(String title, String artist, {String id = 'local'}) => Song(
  id: id,
  title: title,
  artist: artist,
  duration: const Duration(minutes: 3),
  fileType: 'FLAC',
  filePath: '/music/song.flac',
);

LokalDiscoveryTrack candidate(String title, String artist) =>
    LokalDiscoveryTrack(title: title, artist: artist);

void main() {
  test('catalogue audio/video duplicates are one recommendation', () {
    final result = pickOnlineRadio(
      seed: sample('Seed', 'Artist'),
      existing: [sample('Already played', 'Other', id: 'played')],
      candidates: [
        candidate('Seed (Official Audio)', 'Artist'),
        candidate('Seed (Official Lyric Video)', 'Artist'),
        candidate('Seed (Official Visualizer)', 'Artist'),
        candidate('Already played', 'Other'),
        candidate('Fresh (Official Video)', 'New artist'),
        candidate('Fresh (Lyric Video)', 'New artist'),
        candidate('Fresh', 'New artist'),
        candidate('Fresh (Live)', 'New artist'),
      ],
    );
    expect(result.map((track) => track.title),
        ['Fresh (Official Video)', 'Fresh (Live)']);
  });

  test('other artists capped at two, seed artist capped at four', () {
    final result = pickOnlineRadio(
      seed: sample('Seed', 'Artist'),
      existing: const [],
      candidates: [
        for (var i = 0; i < 8; i++) candidate('Another $i', 'Artist'),
        for (var i = 0; i < 7; i++) candidate('Other $i', 'New artist'),
        candidate('Different', 'Third artist'),
      ],
      count: 20,
    );
    expect(result.where((track) => track.artist == 'Artist'), hasLength(4));
    expect(result.where((track) => track.artist == 'New artist'), hasLength(2));
    expect(result.last.artist, 'Third artist');
  });

  test('per-artist cap groups featured credits under the lead artist', () {
    final result = pickOnlineRadio(
      seed: sample('Seed', 'Seed Artist'),
      existing: const [],
      candidates: [
        candidate('One', 'Guest Artist'),
        candidate('Two', 'Guest Artist feat. Someone'),
        candidate('Three', 'Guest Artist, Another'),
        candidate('Four', 'Different Artist'),
      ],
      count: 10,
    );
    expect(result.map((track) => track.title), ['One', 'Two', 'Four']);
  });

  test('does not suggest the same recording from another provider', () {
    final result = pickOnlineRadio(
      seed: sample('Seed', 'Artist'),
      existing: [sample('Song', 'Artist 2', id: 'offline-file')],
      candidates: [
        candidate('Song (Official Audio)', 'Artist 2'),
        candidate('Song (Official Lyric Video)', 'Artist 2'),
        candidate('New', 'Artist 3'),
      ],
    );
    expect(result.single.title, 'New');
  });

  test('featured-artist credit spellings are one recording', () {
    // The seed is a local file credited to both artists; YouTube Music radio
    // returns the same song with the guest in the title instead.
    final result = pickOnlineRadio(
      seed: sample('Mr. Carter', 'Lil Wayne, JAŸ-Z'),
      existing: [sample('I Deserve', 'Smino, NOS.', id: 'queued')],
      candidates: [
        candidate('Mr. Carter (feat. JAŸ-Z)', 'Lil Wayne'),
        candidate('I Deserve (feat. NOS.)', 'Smino'),
        candidate('Shiva (with JID & EARTHGANG)', 'Spillage Village'),
        candidate('Shiva', 'Spillage Village, JID, EARTHGANG'),
        candidate('Next', 'Other'),
      ],
    );
    expect(result.map((track) => track.title),
        ['Shiva (with JID & EARTHGANG)', 'Next']);
  });

  test('live and remix versions stay distinct recordings', () {
    final result = pickOnlineRadio(
      seed: sample('Song', 'Artist'),
      existing: const [],
      candidates: [
        candidate('Song (feat. Guest)', 'Artist'),
        candidate('Song (Live)', 'Artist'),
        candidate('Song (Official Live Video)', 'Artist'),
        candidate('Song (Guest Remix)', 'Artist'),
      ],
    );
    expect(result.map((track) => track.title),
        ['Song (Live)', 'Song (Official Live Video)', 'Song (Guest Remix)']);
  });
}
