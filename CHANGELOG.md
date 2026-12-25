# Changelog

All notable changes to Pyxis are documented here. The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [1.8.0] - 2026-12-25

### Added
- **Archives:** tap a ZIP, 7z, RAR (4 and 5) or TAR archive to look inside, open single files, and unpack everything or just a selection. Works on network shares too, and with password-protected ZIP files. Password-protected RAR and 7z archives are not supported.
- **Video and music player:** plays files from the device and from network shares, with seeking, playback speed, audio tracks and subtitles, including `.srt`, `.vtt` and `.ass` files next to the video. Plays the whole folder; music goes on in the background with controls in the notification. "Open with" still hands the file to VLC or any other player.
- **Continue transfers:** copying and moving survives a lost connection. Pyxis tries again by itself; after a longer break, a cancellation or when the app was closed, ▶ in Transfers carries on where it stopped (for files from 8 MB, up to 7 days).
- **Verify copies** (Settings → Files, off by default): reads original and copy again and compares SHA-256 checksums before a move deletes the original.
- **Text editor** for text and code files up to 512 KB, on the device and on network shares. Keeps encoding and line ends, and warns if somebody else changed the file in the meantime.
- **Rename several files at once:** search and replace, numbering, or date taken, with a preview of every new name.
- **Image viewer:** full resolution when zooming in, delete, info and favorites. **Rotate and save** turns JPEG photos without any quality loss.
- **Favorites** for photos, listed on the home screen.
- **Wake on LAN:** enter the MAC address of a server and wake it with ⋮ → "Wake up" on the home screen.

### Changed
- The APK grew from about 3 MB to about 7 MB because of the player and the archive formats. The player, the text editor and the image viewer can be switched off in the settings.
- Unpacking never overwrites existing files any more; a second run creates a new folder.

## [1.7.2] - 2026-12-25

### Fixed
- **Photos shown sideways or upside down:** the image viewer and the thumbnails on network shares now use the orientation stored in the photo (EXIF), just like the camera app and Windows do. This includes mirrored photos. The files themselves are not changed.
- **Crash with very large photos:** opening a photo with about 50 megapixels, or the one next to it, no longer closes the app.

## [1.7.1] - 2026-12-15

### Added
- **Open-source licenses:** Settings → About shows the licenses of all libraries in the app. They are included in the APK, so this works offline.

## [1.7.0] - 2026-12-14

### Added
- **In-app updates:** Pyxis looks for a new release on GitHub when it starts (at most every 6 hours, can be turned off) and shows what's new. "Update" downloads the APK, checks its SHA-256 checksum and that it is signed with the Pyxis key, then hands it to Android's installer. Settings → Updates → "Check for updates" checks manually.
- **USB drives: erase and format.** ⋮ on a USB drive card: "Erase drive" deletes everything on it; "Erase completely" also overwrites the free space with zeros so nothing can be recovered (like a full format). "Format…" opens Android's storage settings, because Android only lets the system reformat drives.

### Fixed
- Deleting files on a USB drive: USB drives no longer use the trash (deleting there is permanent and the dialog says so). If Android refuses a delete, the error now says why.

## [1.6.0] - 2026-12-14

### Added
- **USB drives:** USB sticks, card readers and USB SSDs (OTG) now appear on the home screen with their size and open like any folder. They show up and disappear live when plugged in or removed; drives Android can't read (e.g. NTFS) are shown with a hint. On Android 8–10 removable drives are read-only for apps.

## [1.5.0] - 2026-12-14

### Added
- **Remove hidden data:** select photos or videos → ⋮ → "Remove hidden data" and choose what goes: location (GPS), camera & device, owner/author/serial numbers, date & time. Works for JPEG, PNG, WebP, MP4, MOV and 3GP on the device; the pictures and videos themselves are not re-encoded. Galleries are updated afterwards.
- **Remove location** button in Info when a photo or video has a GPS position.
- **Privacy check when sharing:** if files contain a location or personal data, Pyxis asks before sharing and can share cleaned copies instead. The originals stay unchanged.

## [1.4.0] - 2026-12-14

### Added
- **Connection info in Transfers:** shows the Wi-Fi standard (Wi-Fi 4/5/6/6E/7, 802.11n/ac/ax/be), band (2.4/5/6 GHz), receive/transmit link rate, signal strength and a realistic SMB speed for that link. On Ethernet it shows the line speed (e.g. Gigabit Ethernet), if the device reveals it. Tips appear for 2.4 GHz, weak signal or 100 Mbit links.
- **Pause and resume transfers:** each copy, move, upload, download, delete or zip job can be paused and resumed; "Pause all" / "Resume all" in the notification. Paused time is left out of the average speed.
- **File details in Info:** duration, resolution, frame rate, video/audio codec (incl. HDR10/HLG, channels, sample rate), audio and subtitle tracks, bitrate and tags (title, artist, album, year, genre…) for videos and music; resolution, camera, exposure, focal length and GPS for photos; pages and version for PDFs; app name, package, version and required Android version for APKs; contents and unpacked size for ZIPs; lines and words for text files. Works for network files too (read on demand, without downloading the whole file).

## [1.3.1] - 2026-12-14

### Fixed
- **Renaming long names:** when you drag the cursor to the edge of the name field (rename, new folder, new file, compress), the text now scrolls along, so you can reach and edit the hidden part of the name.

## [1.3.0] - 2026-12-04

### Added
- **"Save with Pyxis" in the share menu:** share files, photos or text from any app to Pyxis and save them into any folder: Downloads (default), phone storage, any subfolder, or straight onto a network share (SMB). With "New folder", progress and speed; the last used folder is remembered. Shared text is saved as a .txt file.

## [1.2.2] - 2026-12-03

### Changed
- After **Paste**, the paste bar disappears for copied files too (previously only after moving), so nothing gets pasted twice by accident.

### Fixed
- Resolving a name conflict while pasting into a folder opened from a category (e.g. an image album) now pastes into that folder.

## [1.2.1] - 2026-12-03

### Fixed
- The paste bar could cover the whole screen while copying or moving, with long translations like "Hierher verschieben". It now uses two lines (text, then buttons) and works in every language.
- Long folder subtitles end with "…" instead of being cut off.

## [1.2.0] - 2026-12-02

### Added
- **Storage analysis: apps & system broken down.** With "Usage access" allowed, the former "System, apps & hidden data" block is split into installed apps, app data, app cache and the Android system.
- New **Apps** tab in the storage analysis: every app with its app, data and cache size; tap to open the app info (e.g. to clear the cache).
- **Hidden folders** (like `.thumbnails`) are shown as their own category, expandable to see which folders they are.
- **Other files** can be expanded to see their size per file extension.

## [1.1.0] - 2026-12-02

### Added
- **Storage analysis:** exact usage per file type and per folder (drill-down), the largest files and a duplicate finder with content verification. Opens when you tap the storage card.
- **Trash:** deleted local files can be restored for 30 days and are removed automatically afterwards. "Delete permanently" and "Empty trash" included; can be switched off in the settings.
- **Quick access** on the home screen: phone storage (main folder), Downloads, Camera and Trash.
- Categories (images, videos, audio, documents, apps, archives) are **grouped by folder**, switchable to a flat list.
- **Status bar notification** with live speed and remaining time during transfers, plus a summary when a transfer is done. Pyxis asks for the notification permission when the first transfer starts.
- Checksums (MD5, SHA-1, SHA-256) in the properties, "Copy path" and "New text file".
- Language entry in the settings (Android 13+).

### Changed
- **Downloads** now opens the real Download folder, including all subfolders, with full copy, move and paste support.
- The paste bar is visible in every view; in category views it tells you to open a folder.
- More compact home screen header with the app logo.
- "Recent files" replaces the duplicate Downloads tile in the categories.

### Fixed
- Pull-to-refresh now shows the spinner until the folder has reloaded.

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

[Unreleased]: ../../compare/v1.8.0...HEAD
[1.8.0]: ../../releases/tag/v1.8.0
[1.7.2]: ../../releases/tag/v1.7.2
[1.7.1]: ../../releases/tag/v1.7.1
[1.7.0]: ../../releases/tag/v1.7.0
[1.6.0]: ../../releases/tag/v1.6.0
[1.5.0]: ../../releases/tag/v1.5.0
[1.4.0]: ../../releases/tag/v1.4.0
[1.3.1]: ../../releases/tag/v1.3.1
[1.3.0]: ../../releases/tag/v1.3.0
[1.2.2]: ../../releases/tag/v1.2.2
[1.2.1]: ../../releases/tag/v1.2.1
[1.2.0]: ../../releases/tag/v1.2.0
[1.1.0]: ../../releases/tag/v1.1.0
[1.0.0]: ../../releases/tag/v1.0.0
