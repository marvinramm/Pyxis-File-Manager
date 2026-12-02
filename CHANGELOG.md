# Changelog

All notable changes to Pyxis are documented here. The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [1.0.0] - 2026-12-02

First release.

### Added
- **Local file management:** browse internal storage and SD cards, copy, move, rename, delete, share, "open with", multi-select, conflict handling (keep both / replace / skip).
- **Home screen** with storage breakdown, categories (images, videos, audio, documents, downloads, apps, archives, large files), recent files and bookmarks.
- **SMB 2/3 network shares:** user/password, guest and anonymous login, optional share, domain, port and SMB 3 encryption; passwords encrypted with the Android Keystore.
- **Share list** via a built-in DCE/RPC client and a **network scan** with NetBIOS names.
- **Fast transfers:** pipelined reads/writes, large requests, several files in parallel, server-side copy within a share, kernel copy for local files, Wi-Fi lock. Everything tunable in the settings.
- **Streaming** of videos and music from network shares to any player app, with seeking.
- Background transfers with a progress notification, live speed and remaining time.
- **Search:** live filter and recursive search, also on network shares.
- ZIP compress and extract.
- Thumbnails for images, videos, album art and APKs; built-in image viewer with zoom and swipe.
- **Customizable design:** light/dark/system, dynamic color, any accent color, pure black, three corner styles, list density, list or grid view.
- Adaptive app icon with themed-icon support.
- Available in English, German, French, Spanish, Italian, Dutch, Portuguese and Polish; follows the system language with English as fallback, per-app language on Android 13+.

[Unreleased]: ../../compare/v1.0.0...HEAD
[1.0.0]: ../../releases/tag/v1.0.0
