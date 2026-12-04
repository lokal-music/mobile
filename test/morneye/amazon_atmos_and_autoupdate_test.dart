import 'package:flick/features/morneye/morneye_playback_quality.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  const amazonOptions = [
    {'id': 'best', 'kind': 'lossless'},
    {'id': 'opus', 'kind': 'lossy'},
    {'id': 'eac3', 'kind': 'spatial'},
    {'id': 'ac4', 'kind': 'spatial'},
  ];

  test('selectAmazonSpatialPlaybackTier routes iOS and E-AC-3-only Android to eac3', () {
    // iPhone (jocSupported=true, ac4Supported=false) automatically selects eac3.
    expect(
      selectAmazonSpatialPlaybackTier(
        requestedTier: 'ac4',
        options: amazonOptions,
        ac4Supported: false,
        jocSupported: true,
      ),
      'eac3',
    );
    // Android device with AC-4 decoder keeps ac4.
    expect(
      selectAmazonSpatialPlaybackTier(
        requestedTier: 'ac4',
        options: amazonOptions,
        ac4Supported: true,
        jocSupported: true,
      ),
      'ac4',
    );
    // Explicit eac3 preference stays eac3 when JOC is supported.
    expect(
      selectAmazonSpatialPlaybackTier(
        requestedTier: 'eac3',
        options: amazonOptions,
        ac4Supported: true,
        jocSupported: true,
      ),
      'eac3',
    );
    // Neither decoder supported keeps ac4 (never falls back to stereo).
    expect(
      selectAmazonSpatialPlaybackTier(
        requestedTier: 'ac4',
        options: amazonOptions,
        ac4Supported: false,
        jocSupported: false,
      ),
      'ac4',
    );
  });
}
