# kage-tv

English | [简体中文](README.zh-CN.md)

[![CI](https://github.com/toSuite/kage-tv/actions/workflows/ci.yml/badge.svg)](https://github.com/toSuite/kage-tv/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/toSuite/kage-tv)](https://github.com/toSuite/kage-tv/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

An ultra-lightweight, D-Pad-first **Android TV / Google TV** media client for **Emby** and **Jellyfin**, built with **Kotlin + Jetpack Compose + Media3 (ExoPlayer)** — companion to [`kage`](https://github.com/toSuite/kage).

Designed to run silky-smooth even on 2 GB RAM / 8 GB storage streaming boxes (such as **onn. 4K Streaming Box**).

---

## Features

- **Ultra-Light Poster Grid**: 6-column poster wall with zero hero banners or 4K blurred backdrops, using 260px server thumbnails, `RGB_565` decoding, and a strict 64 MB disk cache cap — plus one-click toggle to a compact text list.
- **Instant Top-Bar Filtering**: Press `↑` anywhere in a library to cycle **Sort** (Date Added / Year / Rating / Title / Random), **Asc/Desc**, **Year**, and **Genre** — saved independently per library.
- **Pure D-Pad Navigation**: Clean 3-tier remote navigation across Multi-Server Top Bar, Continue Watching / Libraries, Poster Grid, and Detail/Playback.
- **Hardware-First ExoPlayer (Media3)**: Direct Stream playback using Android's native hardware decoders (H.264 / HEVC / AV1 / VP9), 10-second Emby playback heartbeat sync, and **5-second Up Next auto-play countdown** across seasons.
- **Multi-Server & Bilingual**: Switch between multiple Emby/Jellyfin servers, custom per-server `User-Agent`, fixed `DeviceId`, and live `en` / `zh` UI switching.

---

## Installation

1. Download the latest `kage-tv-v*.apk` from [GitHub Releases](https://github.com/toSuite/kage-tv/releases).
2. Install on your Android TV / Google TV via:
   - **ADB over Wi-Fi**:
     ```bash
     adb connect <TV_IP>:5555
     adb install -r kage-tv-v0.1.0.apk
     ```
   - Or sideload via USB drive / TV Downloader app.

## License

[MIT](LICENSE)
