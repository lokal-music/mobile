# Lokal Native side-by-side releases

The Native release workflow is `.github/workflows/native-mobile-release.yml` on
the `feat/native-rust-mobile` source branch. It builds the separate Kotlin /
Jetpack Compose Android app and SwiftUI iOS app; it does not build the Flutter
app.

## Publish a version

1. Keep the shared Rust version in
   `crates/lokal-mobile-core/Cargo.toml` aligned with Android `versionName` /
   `versionCode` in `android/app/build.gradle.kts` and iOS `MARKETING_VERSION` /
   `CURRENT_PROJECT_VERSION` in `ios/LokalNative.xcodeproj/project.pbxproj`.
   The workflow checks that the platform values agree before building.
2. Commit the Native source/version changes on `feat/native-rust-mobile`.
   Pushing to that branch runs tests and artifact builds only.
3. Push a new, unused `native-vMAJOR.MINOR.PATCH` tag at the intended commit.
   The workflow publishes only after the Rust tests and both platform builds
   succeed. Never move or reuse a versioned tag that has already been released.

The publisher updates the existing prerelease at the rolling `native` tag with
the Android ARM64 APK, unsigned iOS IPA and SHA-256 sums. It verifies those
assets before moving the rolling tag and then removes superseded Native assets.
The versioned `native-v*` source tag remains available for provenance.

The branch-only workflow is not registered on the repository's default branch,
so its manual-dispatch form may not appear in the Actions UI. The version-tag
push above is the supported self-service release route and provides a
versioned source reference. A manual dispatch, when available, does not create
a `native-v*` tag; leave **publish_release** off for artifact-only builds or
enable it to update the rolling prerelease.

Android builds use the Native application identity and can use the configured
permanent signing key; if it is absent, CI falls back to its preview key. This
is not a Google Play upload. The iOS IPA is explicitly unsigned and must be
signed outside this workflow before installation; this is not an App Store or
TestFlight submission.
