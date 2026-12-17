# Lokal Native 1.1.1 (Web Preview)

Interactive web implementation of **Lokal Native 1.1.1** — the flagship Spatial Obsidian + Liquid Glass music player from `lokal-music/mobile` (originally built with a shared Rust Core, Jetpack Compose on Android, and SwiftUI on iOS).

## Features
- **Spatial Obsidian + Liquid Glass UI**: Solid dark obsidian cards, floating Liquid Glass pill navigation dock, docked mini-player capsule with live progress edge, and 5 Accent Themes (`Acid Lime`, `Electric Violet`, `Cyber Cyan`, `Rose Gold`, `OLED Pure`).
- **Editorial Home & Fast Library**: Adaptive ambient hero banner, Personal Mixes, Recently Played shelf, instant search, 2–4 column visual Albums grid, Album/Artist/Playlist detail sheets, and local audio file import (`FLAC`, `WAV`, `MP3`, `M4A`, `AAC`, `OGG`).
- **Flagship Full-Screen Now Playing**: Continuous edge-to-edge Gaussian-blurred artwork backdrop, Framed vs. Un-cropped Full-Width Cover mode with bottom alpha dissolve, 3-mode switcher (`Cover · Lyrics · Up Next`), karaoke tap-to-seek synced lyrics, interactive 10-band Web Audio Graphic EQ with 7 presets, Speed & Sleep Timer, and Honest Audio Signal Path Inspector.
- **Continuous Weighted Smart Shuffle**: Efraimidis-Spirakis exponential-race sampler with adaptive cooldown window, O(N) artist de-clumping, instant cooldown on skips under 3 seconds, and fresh reshuffle on Repeat-All wrap-around.
- **Lokal Link v2 & Visual Listening Recap**: Desktop 1.1.0 remote transport/queue/library controls with millisecond handoff pull, plus local Listening Recap with ranked Top Artist bars and a 24-hour listening clock.

## Development
```bash
npm install
npm run dev
```
