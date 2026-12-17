# Platform releases

The public download pages have permanent tags:

- [Android](https://github.com/lokal-music/mobile/releases/tag/android): latest signed stable APK, package metadata and checksums.
- [iOS](https://github.com/lokal-music/mobile/releases/tag/ios): latest audited IPA, AltStore/SideStore source, matching source code, crash symbols, licenses and qualification report. This is a normal GitHub Release (not a prerelease). Android retains the single GitHub **Latest** designation.

Successful publications update the existing release, move only that platform's tag to the package's source commit, and remove superseded assets after upload verification. Version and build numbers remain inside the packages and manifests. Android's updater reads those manifests, so a new version tag is unnecessary. Android version calculation reads the published manifest before incrementing the version and versionCode.

## One action for Android and iOS

From **Actions → Release Native Apps (Android + iOS) → Run workflow**, select `main`, choose `both`, `android` or `ios`, and choose a version bump. The versions advance independently. The default **publish** setting is off: this builds the selected platform(s) and leaves workflow artifacts for review. Turn **publish** on to update the permanent release pages after their existing validation gates pass. This workflow reuses the established platform release workflows; it does not duplicate build or publication logic.

For the routine next release, run **both** with **patch** and **publish** enabled. The equivalent CLI command is `gh workflow run native-release.yml --ref main -f platforms=both -f publish=true -f bump=patch`. Enter `android_version` or `ios_version` only when intentionally choosing a specific version. Android's default `full` flavor is the signed ARM64 sideload APK; `play` and `both` are available as alternatives. `replace_android_existing` is an explicit opt-in for rebuilding an already-published Android version. iOS native simulator acceptance remains optional by default and can be required with `ios_native_acceptance`.

Android publishes signed APK downloads, manifests and checksums to the GitHub [Android release](https://github.com/lokal-music/mobile/releases/tag/android); this is not a Google Play upload. iOS publishes an unsigned IPA, AltStore/SideStore source, matching source and audit assets to the GitHub [iOS release](https://github.com/lokal-music/mobile/releases/tag/ios); this is a sideload route, not an App Store or TestFlight submission. Store signing and installation are handled by the user's AltStore/SideStore account.

The original **Release Lokal Mobile** and **iPhone build and sideload package** manual workflows remain available for platform-specific runs. **Build Lokal Mobile Nightly (artifacts only)** produces Android preview artifacts without replacing the stable APK.

For iOS, publication still requires Flutter regression checks, the production app's first-launch probe, iPhone IPA compilation and independent IPA/source/symbol audit. The opt-in simulator acceptance compiles/runs both iOS 18.6 and 26.0 suites before publication (including background transfer and reset tests). The published `qualification.json` records whether native acceptance ran. No release claims physical-device installation/signing acceptance. Builds start only from a manual workflow dispatch; PR creation, merges and branch pushes do not start them. Runs with publication disabled produce artifacts only.

The IPA uploads as soon as device compilation finishes; validation continues in parallel. See the [iOS build schedule, caching and retry guide](IOS_BUILD_PERFORMANCE.md).

iOS has its own version progression. Select **bump** (`patch`, `minor`, `major`, default `patch`) or enter an exact **version** such as `1.1.0`. The calculation reads the published iOS manifest, independently of Android, and rejects reused or older published versions. The IPA's marketing version, release title and store-source version all use this value. The build number increases separately and remains greater than the published build number. For example, after `1.1.0`, patch produces `1.1.1`, minor produces `1.2.0`, and major produces `2.0.0`.

**Keep platform releases tidy** reconciles completed publications and can also be run manually. Its cleanup first validates both platforms' retained manifests and required asset sets, then preserves the current release assets while consolidating older entries. It removes only superseded mobile releases and unreferenced legacy `vX.Y.Z...` / `ios-sideload-beta-N-attemptN` tags. Draft releases, unrelated tag names, branches and the two platform tags are preserved. The workflow always executes `main` code and does not consume artifacts from its triggering run.

For a read-only preview with authenticated `gh`:

```sh
python3 tool/platform_releases.py consolidate --cleanup --dry-run
```

In-app release notes fetch the platform tag and verify the platform/version marker before displaying them. Older minor versions use their bundled fallback notes.

iOS update checks read the dedicated standard `ios` release. Update prompts open AltStore Classic or SideStore; installation happens in that store. See [store setup and updates](IOS_STORE_UPDATES.md).

To regenerate the store source and installation preamble for the already published IPA, run **Keep platform releases tidy** manually with **refresh_ios_store** enabled. This verifies the existing package's checksum, bundle identity and qualification source, preserves its binary and tag, and uploads only the source/checksum/release-note files. It can also repair an interrupted metadata upload without rebuilding the app.
