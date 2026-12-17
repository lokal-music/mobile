# Lokal Native 2.0.2 — Mobile Architecture & Validation Ledger

> **Status:** Side-by-side next-generation native rewrite (`feat/native-rust-mobile`, `native_mobile/`).
> The existing Flutter application on `main` (`lib/`, `android/`, `ios/`, `rust/`) remains untouched for parallel comparison and zero-regression rollout.

---

## 1. December 2026 Mobile Architecture Decision Record

For an audiophile, offline-first music player with real-time LAN device handoff, millisecond-accurate synced lyrics, large local SQLite libraries, Smart Continuous Shuffle, and 120 Hz Spatial Obsidian + Liquid Glass UI, we evaluated five December 2026 cross-platform and native mobile architectures:

| Architecture | Binary Footprint (ARM64 APK / iOS IPA) | UI & Motion Fidelity | Shared Core & Determinism | Audio & OS Integration | Verdict |
|---|---|---|---|---|---|
| **Shared Headless Rust Core + Native Jetpack Compose (Android) & Native SwiftUI (iOS)** | **~8–15 MB APK / ~4–8 MB IPA** | **100% OS-native** (Material 3 / Compose 120 Hz springs on Android; native SwiftUI glass/springs on iOS) | **Zero-GC Rust** SQLite WAL, Continuous Weighted Smart Shuffle, LRC/TTML parser, Recap analytics, Lokal Link v2 UDP/HTTP client, Signal Path honesty verifier | Direct Media3 `ExoPlayer`/`MediaSessionService` on Android; direct `AVPlayer`/`AVAudioSession`/`MPNowPlayingInfoCenter` on iOS; clean path for future native Rust/Oboe/UAC2 integration | **Selected** |
| **Kotlin Multiplatform + Compose Multiplatform (KMP/CMP)** | ~25–40 MB APK / ~20–30 MB IPA | Native Android; Skiko-rendered canvas on iOS (non-native text/scroll/sheets) | Kotlin/Native GC on iOS; no Rust real-time audio ecosystem | Requires separate iOS wrappers anyway; loses SwiftUI native polish | Rejected |
| **Flutter Impeller + FRB (Current `main` Baseline)** | ~90 MB APK / ~35 MB IPA | Impeller custom renderer (non-native platform sheets/haptics/selection) | Good Rust core via FRB, but heavy plugin/channel/bridge surface | Media session, file access, and background audio mediated by third-party Dart plugins | Baseline (kept on `main` for side-by-side comparison) |
| **React Native New Architecture (Fabric + TurboModules)** | ~35–55 MB APK / ~20–30 MB IPA | Native views bridged via JSI, but JS-driven gesture/state scheduling | Hermes JS runtime & GC pauses on large libraries / 60 fps scrubbers | Extra C++/JSI glue for native audio and UDP LAN discovery | Rejected |
| **Skip (Swift-to-Kotlin Transpiler)** | ~12–20 MB | Native SwiftUI on iOS; Compose transpilation on Android | Commercial licensing & young ecosystem for complex FFI/audio | Extra abstraction layer over Android Media3 & NDK | Rejected |

---

## 2. Lokal Native 1.1.1 feature baseline

1. **Full-Player Cover Framing & Edge-to-Edge Continuous Blurred Backdrop (`NowPlayingSheet.kt` / `NowPlayingSheet.swift`):**
   - **Continuous edge-to-edge blurred artwork backdrop** (`FullBleedBlurredBackdrop` / `FullBleedBlurredBackdropView`): overscaled `1.24×` Gaussian-blurred album art spans the full viewport width and height so the background melts seamlessly from the cover (never squeezed into a centered rectangle/circle).
   - **Balanced Normal (Framed) Cover Mode**: replaces hardcoded `286.dp`/`274pt` boxes with responsive viewport geometry (`14.dp`/`14pt` tight side margins) and `ContentScale.Fit` / `.scaledToFit()` so 100% of the album cover is visible with zero wide side voids.
   - **Un-cropped Immersive Full-Width Cover Mode** (tap cover or switch from the `...` menu): displays the complete `1:1` album art edge-to-edge without over-zooming, with a smooth bottom vertical alpha dissolve into the continuous blurred backdrop.
2. **Continuous Weighted Smart Shuffle (`src/shuffle.rs` + `lib/services/fewer_repeats_shuffle.dart`):**
   - Fixes the ~180-song stuck-subset repeat bug caused by rigid hard-coded recency bucket walls (`rank >= 100`, `rank >= 20`).
   - Uses **Efraimidis-Spirakis exponential-race weighted sampling** (`k = -ln(U) / w`) seeded with OS/time + counter `SplitMix64` entropy.
   - Adaptive cooldown scales to library size (`min(recent.len(), round(n * 0.35).clamp(1, 60))`), smooth quadratic cooldown penalty (`0.04 + 0.36 * (rank / cooldown)^2`), neutral weight `1.0` outside cooldown, and gentle `1.22` freshness boost for unplayed tracks.
   - **O(N) Artist De-Clumping** pass breaks consecutive identical artists via 14-slot local lookahead.
   - **In-memory `session_recent_ids`** merged ahead of SQLite `play_history` ensures tracks skipped in `< 3s` immediately enter cooldown, and Repeat-All wrap-around triggers a fresh cycle reshuffle.
3. **Lokal Link v2 Cross-Repo Wire Alignment (`src/link_client.rs`):**
   - `POST /api/command` sends `"cmd"` (matching Desktop 1.1.0 `#[serde(tag = "cmd", rename_all = "snake_case")]`) alongside `"command"` and `"action"`.
   - `POST /api/devices/register` sends both `"device_id"` and `"id"`.
   - `POST /api/handoff/pull` seamlessly parses both Desktop 1.1.0 flat payloads (`track_id`, `was_playing`, `quality`, `duration_secs` queue items) and nested `{ "track": { ... } }` payloads.
4. **Complete 2026 Spatial Obsidian + Liquid Glass UI/UX Rework (Android Jetpack Compose & iOS SwiftUI):**
   - Crisp solid obsidian content cards (`#0A0A0F` / `#13131B`) with 1px top-edge light catch; frosted Liquid Glass strictly reserved for floating chrome (pill navigation dock, mini-player capsule, floating pills).
   - Full-featured Library with 2-column visual Albums grid + Album/Artist/Playlist Detail Sheets, 3-mode Now Playing stage (`Cover · Lyrics · Up Next`), interactive 10-Band Visual EQ sheet, Speed & Sleep Timer pickers, Morneye Handoff deck, and Visual Listening Recap with ranked Top Artist bars and 24-hour clock.

## Lokal Native 2.0.2 Android UI additions

- **Local Home cover flow** groups the existing local library by album and adds a perspective carousel with album selection, one-tap play, continue, and Smart Shuffle actions.
- **Personal Mixes** use the existing Native mixes in a two-column cover collage; “On repeat, lately” and “Close to your heart” surface recent and liked tracks.
- **Directional tab motion** brings the existing Home, Library, Devices, and Recap destinations in from the direction selected.
- **Native playback, library state, and transport behavior remain unchanged.** The Home presents only data and actions already available in the Native app; Flow and Discovery modes are not fabricated.
- These UI changes are Android-only. The shared version metadata is aligned across the Native release workflow; no iOS UI changes are included.

---

## 3. Module Topology

```text
native_mobile/
├── ARCHITECTURE.md                  # This ADR & validation ledger
├── crates/lokal-mobile-core/        # Shared headless Rust 2024 core (cdylib + staticlib + rlib)
│   ├── include/lokal_mobile_core.h  # C ABI header for Swift bridging
│   └── src/
│       ├── lib.rs                   # Core instance & JSON command dispatcher
│       ├── db.rs                    # SQLite WAL library, search, playlists, play history, mixes
│       ├── shuffle.rs               # Continuous Weighted Smart Shuffle + O(N) artist de-clumping
│       ├── quality.rs               # Honest quality tier classifier & SignalPathVerdict
│       ├── lyrics.rs                # LRC / Enhanced LRC / TTML parser, SQLite cache, opt-in fetch
│       ├── eq.rs                    # 10-band EQ frequency map & preset library
│       ├── recap.rs                 # Listening Recap analytics (top artists/tracks/24h clock)
│       ├── link_client.rs           # Lokal Link v2 UDP discovery (47832), Remote HTTP API & Handoff
│       ├── ffi.rs                   # Safe extern "C" ABI for iOS
│       └── jni_bridge.rs            # Android JNI bridge (cfg(target_os = "android"))
├── android/                         # 100% Native Kotlin + Jetpack Compose + Material 3 + Media3
└── ios/                             # 100% Native Swift + SwiftUI + AVFoundation + MediaPlayer
```

---

## 4. Honest Audio Signal Path Policy

Per repository engineering rules (`AGENTS.md`):
- **Never describe OS-mixed or DSP-processed audio as bit-perfect.**
- On Android (`Media3 ExoPlayer` -> Android AudioFlinger OS Mixer) and iOS (`AVPlayer` -> CoreAudio `AVAudioSession` Mixer), `SignalPathVerdict` **always** sets `is_bit_perfect = false` and explicitly displays the honest pipeline (e.g., `Android Media3 → OS Mixer (Resampled / Non-Bit-Perfect)` or `iOS AVFoundation → CoreAudio Mixer (Non-Bit-Perfect)`), along with any active DSP stages (10-band EQ, playback speed adjustment).
- USB UAC2 exclusive DAC transport is **not** mocked in `Lokal Native 1.1.0`. Direct USB DAC passthrough requires dedicated real-hardware validation and is tracked separately from Media3/AVFoundation playback.

---

## 5. Honest Feature & Hardware Validation Ledger

Source reuse or clean compilation is **not** proof of on-device hardware validation.

| Component / Feature | Host Unit Tests (`cargo test`) | Cross-Compile / Build Verified | On-Device Hardware Validated | Notes |
|---|---|---|---|---|
| Rust SQLite WAL library, search, likes, playlists, mixes | Yes | Yes (Linux, Android arm64, iOS arm64 CI) | Pending physical device QA | Uses bundled SQLite 3 with WAL |
| Continuous Weighted Smart Shuffle + Artist De-Clumping | Yes (180-song statistical + pin tests) | Yes | Pending physical device QA | Also upgraded in Flutter `fewer_repeats_shuffle.dart` |
| Honest Signal Path & Quality Tier engine | Yes (asserts OS-mixed/DSP never bit-perfect) | Yes | N/A (pure deterministic logic) | Enforces non-bit-perfect honesty |
| Lyrics LRC / Enhanced LRC / TTML parser & binary search | Yes | Yes | Pending device QA | Live network fetch is strictly opt-in |
| 10-Band EQ presets & Listening Recap analytics | Yes | Yes | Pending device QA | Computed directly from `play_history` |
| Lokal Link v2 UDP discovery, Desktop 1.1.0 wire & Handoff | Yes (Desktop 1.1.0 flat + nested tests) | Yes | Pending LAN desktop+phone test | Opt-in local network only |
| Android Native App (Kotlin / Compose / Media3 / JNI) | Rust core tests + APK packaging check | Yes (`assembleRelease` ARM64, 16 KB aligned `.so`) | Pending physical Android phone test | Side-by-side `com.lokal.music.native` |
| iOS Native App (Swift / SwiftUI / AVFoundation / C-FFI) | Rust core C-FFI tests | Yes (`macos-15` Xcode 26 CI `iphoneos` Release IPA) | Pending physical iPhone test | Unsigned sideload IPA `app.lokal.mobile.native` |
| USB UAC2 Exclusive Hardware DAC Transport | Not implemented in Native 1.1.0 (never mocked) | N/A | Not validated | Existing Rust UAC2 engine remains on `main` |

---

## 6. Licensing & Attribution

- **License:** GPL-3.0 (matching the repository license).
- **Privacy & Security:** All online lyrics providers and LAN Lokal Link discovery/control features are strictly opt-in. Zero credentials, signing keys, account tokens, or local SDK paths are committed to version control.
