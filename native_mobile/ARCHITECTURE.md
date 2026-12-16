# Lokal Native 1.0.0 — Mobile Architecture & Validation Ledger

> **Status:** Side-by-side next-generation native rewrite (`feat/native-rust-mobile`, `native_mobile/`).
> The existing Flutter application on `main` (`lib/`, `android/`, `ios/`, `rust/`) remains untouched for parallel comparison and zero-regression rollout.

---

## 1. December 2026 Mobile Architecture Decision Record

For an audiophile, offline-first music player with real-time LAN device handoff, millisecond-accurate synced lyrics, large local SQLite libraries, and 120 Hz motion-heavy glass UI, we evaluated five December 2026 cross-platform and native mobile architectures:

| Architecture | Binary Footprint (ARM64 APK / iOS IPA) | UI & Motion Fidelity | Shared Core & Determinism | Audio & OS Integration | Verdict |
|---|---|---|---|---|---|
| **Shared Headless Rust Core + Native Jetpack Compose (Android) & Native SwiftUI (iOS)** | **~8–15 MB APK / ~4–8 MB IPA** | **100% OS-native** (Material 3 / Compose 120 Hz springs on Android; native SwiftUI glass/springs on iOS) | **Zero-GC Rust** SQLite WAL, LRC/TTML parser, Recap analytics, Lokal Link v2 UDP/HTTP client, Signal Path honesty verifier | Direct Media3 `ExoPlayer`/`MediaSessionService` on Android; direct `AVPlayer`/`AVAudioSession`/`MPNowPlayingInfoCenter` on iOS; clean path for future native Rust/Oboe/UAC2 integration | **Selected** |
| **Kotlin Multiplatform + Compose Multiplatform (KMP/CMP)** | ~25–40 MB APK / ~20–30 MB IPA | Native Android; Skiko-rendered canvas on iOS (non-native text/scroll/sheets) | Kotlin/Native GC on iOS; no Rust real-time audio ecosystem | Requires separate iOS wrappers anyway; loses SwiftUI native polish | Rejected |
| **Flutter Impeller + FRB (Current `main` Baseline)** | ~90 MB APK / ~35 MB IPA | Impeller custom renderer (non-native platform sheets/haptics/selection) | Good Rust core via FRB, but heavy plugin/channel/bridge surface | Media session, file access, and background audio mediated by third-party Dart plugins | Baseline (kept on `main` for side-by-side comparison) |
| **React Native New Architecture (Fabric + TurboModules)** | ~35–55 MB APK / ~20–30 MB IPA | Native views bridged via JSI, but JS-driven gesture/state scheduling | Hermes JS runtime & GC pauses on large libraries / 60 fps scrubbers | Extra C++/JSI glue for native audio and UDP LAN discovery | Rejected |
| **Skip (Swift-to-Kotlin Transpiler)** | ~12–20 MB | Native SwiftUI on iOS; Compose transpilation on Android | Commercial licensing & young ecosystem for complex FFI/audio | Extra abstraction layer over Android Media3 & NDK | Rejected |

### Key Technical Wins of the Selected Architecture
1. **Zero Dart / JS Runtime Overhead:** No VM startup, no garbage-collected bridge layer for library search, synced lyrics binary search, or UDP LAN discovery.
2. **Android 15 / 16 16 KB Page Alignment:** `liblokal_mobile_core.so` is compiled for `aarch64-linux-android` with `-C link-arg=-Wl,-z,max-page-size=16384` and packaged uncompressed (`useLegacyPackaging = false`).
3. **Zero-Codegen-Drift FFI Boundary:** Both platforms communicate with `lokal-mobile-core` through a minimal, versioned JSON command/query dispatch boundary:
   - **iOS (C ABI):** `lokal_core_init`, `lokal_core_dispatch`, `lokal_core_free_string`, `lokal_core_version` (`include/lokal_mobile_core.h` + `liblokal_mobile_core.a`).
   - **Android (JNI):** `LokalCoreBridge.nativeInit`, `LokalCoreBridge.nativeDispatch` (`liblokal_mobile_core.so`).
4. **Side-by-Side Installability:**
   - Android `applicationId = "com.lokal.music.native"` (does not overwrite Flutter Lokal).
   - iOS `CFBundleIdentifier = "app.lokal.mobile.native"` (does not overwrite Flutter Lokal).

---

## 2. Module Topology

```text
native_mobile/
├── ARCHITECTURE.md                  # This ADR & validation ledger
├── crates/lokal-mobile-core/        # Shared headless Rust 2024 core (cdylib + staticlib + rlib)
│   ├── include/lokal_mobile_core.h  # C ABI header for Swift bridging
│   └── src/
│       ├── lib.rs                   # Core instance & JSON command dispatcher
│       ├── db.rs                    # SQLite WAL library, search, playlists, play history, mixes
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

## 3. Lokal Link v2 Protocol & Morneye-Style Handoff

`lokal-mobile-core/src/link_client.rs` implements the **Lokal Link v2** LAN protocol (opt-in, strictly local network):

- **UDP LAN Discovery (`0.0.0.0:47832`):**
  Listens for JSON beacons with `proto == "lokal-link-v2"`, containing `{ id, name, platform, version, host, port, playing, title, artist, position_ms, duration_ms, pin_required }`. Automatically prunes stale devices after 15 seconds.
- **Desktop Remote HTTP API (default port `47831`, optional 6-digit PIN via `X-Lokal-Pin` header & `pin` query param):**
  - `GET /api/info`, `GET /api/state`, `GET /api/devices`, `GET /api/queue`, `GET /api/lyrics`, `GET /api/library?q=...`
  - `POST /api/devices/register`
  - `POST /api/command` (`toggle`, `play`, `pause`, `next`, `previous`, `seek`, `volume`, `toggle_shuffle`, `cycle_repeat`, `toggle_like`, `queue_jump`, `queue_remove`, `queue_move`, `queue_clear`, `play_track_id`, `set_speed`, `set_eq_enabled`, `select_output`)
- **Seamless Multi-Device Handoff:**
  - **Play on This Phone (`POST /api/handoff/pull`):** Desktop pauses and returns the active track metadata, exact `position_ms`, HTTP `stream_url`, `artwork_url`, and full `queue`. Android Media3 / iOS `AVPlayer` seeks to the exact millisecond and resumes seamlessly.
  - **Send to Desktop (`POST /api/handoff/push`):** Sends `{ track_id, title, artist, position_ms, play }` back to Desktop so playback resumes seamlessly on the desktop output.

---

## 4. Honest Audio Signal Path Policy

Per repository engineering rules (`AGENTS.md`):
- **Never describe OS-mixed or DSP-processed audio as bit-perfect.**
- On Android (`Media3 ExoPlayer` -> Android AudioFlinger OS Mixer) and iOS (`AVPlayer` -> CoreAudio `AVAudioSession` Mixer), `SignalPathVerdict` **always** sets `is_bit_perfect = false` and explicitly displays the honest pipeline (e.g., `Android Media3 → OS Mixer (Resampled / Non-Bit-Perfect)` or `iOS AVFoundation → CoreAudio Mixer (Non-Bit-Perfect)`), along with any active DSP stages (10-band EQ, playback speed adjustment).
- USB UAC2 exclusive DAC transport is **not** mocked in `Lokal Native 1.0.0`. Direct USB DAC passthrough requires dedicated real-hardware validation and is tracked separately from Media3/AVFoundation playback.

---

## 5. Honest Feature & Hardware Validation Ledger

Source reuse or clean compilation is **not** proof of on-device hardware validation.

| Component / Feature | Host Unit Tests (`cargo test`) | Cross-Compile / Build Verified | On-Device Hardware Validated | Notes |
|---|---|---|---|---|
| Rust SQLite WAL library, search, likes, playlists, mixes | Yes | Yes (Linux, Android arm64, iOS arm64 CI) | Pending physical device QA | Uses bundled SQLite 3 with WAL |
| Honest Signal Path & Quality Tier engine | Yes (asserts OS-mixed/DSP never bit-perfect) | Yes | N/A (pure deterministic logic) | Enforces non-bit-perfect honesty |
| Lyrics LRC / Enhanced LRC / TTML parser & binary search | Yes | Yes | Pending device QA | Live network fetch is strictly opt-in |
| 10-Band EQ presets & Listening Recap analytics | Yes | Yes | Pending device QA | Computed directly from `play_history` |
| Lokal Link v2 UDP discovery, Remote API & Handoff JSON | Yes (beacon & handoff payload tests) | Yes | Pending LAN desktop+phone test | Opt-in local network only |
| Android Native App (Kotlin / Compose / Media3 / JNI) | Rust core tests + APK packaging check | Yes (`assembleRelease` ARM64, 16 KB aligned `.so`) | Pending physical Android phone test | Side-by-side `com.lokal.music.native` |
| iOS Native App (Swift / SwiftUI / AVFoundation / C-FFI) | Rust core C-FFI tests | Yes (`macos-15` Xcode 26 CI `iphoneos` Release IPA) | Pending physical iPhone test | Unsigned sideload IPA `app.lokal.mobile.native` |
| USB UAC2 Exclusive Hardware DAC Transport | Not implemented in Native 1.0.0 (never mocked) | N/A | Not validated | Existing Rust UAC2 engine remains on `main` |

---

## 6. Licensing & Attribution

- **License:** GPL-3.0 (matching the repository license).
- **Privacy & Security:** All online lyrics providers and LAN Lokal Link discovery/control features are strictly opt-in. Zero credentials, signing keys, account tokens, or local SDK paths are committed to version control.
