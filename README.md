<p align="center">
  <img src="docs/banner.jpg" alt="Pyxis – a fast, modern file manager for Android with SMB network shares">
</p>

<p align="center">
  <img src="docs/icon.png" width="96" alt="Pyxis icon">
</p>

<h1 align="center">Pyxis File Manager</h1>

<p align="center">
  A <b>fast, modern file manager for Android</b> with first-class <b>SMB network shares</b>.<br>
  Pipelined SMB transfers, a fully customizable Material&nbsp;3 design, and a ~7&nbsp;MB APK.
</p>

<p align="center">
  <a href="../../releases/latest"><b>⬇ Download the latest release</b></a>
</p>

---

## Contents

- [Screenshots](#screenshots)
- [Features](#features)
- [Why it's fast](#why-its-fast)
- [Installation](#installation)
- [Getting started](#getting-started)
- [Network shares (SMB)](#network-shares-smb)
- [Customizing the design](#customizing-the-design)
- [Permissions & privacy](#permissions--privacy)
- [Troubleshooting](#troubleshooting)
- [Languages](#languages)
- [Development](#development)
- [License](#license)

> 🌍 The app is available in **English, German, French, Spanish, Italian, Dutch, Portuguese and Polish**. It follows your phone's system language and falls back to English.

> *Pyxis* (Greek πυξίς) means "small box" and is also the name of a constellation – a small, fast container for all your files, local and in your network.

## Screenshots

<table>
  <tr>
    <td align="center" width="16%"><img src="docs/screenshots/home.png" width="150" alt="Home screen with storage breakdown, categories and saved network shares"></td>
    <td align="center" width="16%"><img src="docs/screenshots/network.png" width="150" alt="Browsing an SMB share on a NAS"></td>
    <td align="center" width="16%"><img src="docs/screenshots/analyzer.png" width="150" alt="Storage analysis with exact usage per type and folder"></td>
    <td align="center" width="16%"><img src="docs/screenshots/gallery.png" width="150" alt="Grid view with image thumbnails in dark mode"></td>
    <td align="center" width="16%"><img src="docs/screenshots/transfers.png" width="150" alt="Transfers with live speed and remaining time"></td>
    <td align="center" width="16%"><img src="docs/screenshots/settings.png" width="150" alt="Settings with theme, accent color and pure black mode"></td>
  </tr>
  <tr>
    <td align="center"><b>Home</b><br>Storage, categories, servers</td>
    <td align="center"><b>Network share</b><br>Browse your NAS like local files</td>
    <td align="center"><b>Storage analysis</b><br>Exactly where space goes</td>
    <td align="center"><b>Grid & dark mode</b><br>Thumbnails, violet accent</td>
    <td align="center"><b>Transfers</b><br>Live speed and ETA</td>
    <td align="center"><b>Design settings</b><br>Pure black, any accent color</td>
  </tr>
</table>

<sub>Renderings of the real app UI (Jetpack Compose, rendered with Robolectric). The network share view shows a real Samba share; server names and addresses are examples.</sub>

## Features

**Local files**
- 📊 **Storage overview** on the home screen, plus SD cards and USB drives. Tap it for the **storage analysis**.
- 🔬 **Storage analysis**: exact usage per file type (other files by extension, hidden folders by name), a drill-down of all folders sorted by size, the 100 largest files, and a **duplicate finder** (content-verified with SHA-256) that shows how much space you can free.
- 📱 **Apps & system breakdown**: with *Usage access* allowed, Pyxis splits the space outside your files into installed apps, app data, app cache and the Android system, and lists every app with its sizes, just like Android's storage settings.
- 🗑️ **Trash**: deleted local files can be restored for 30 days, then they're removed automatically. *Delete permanently* is always one tap away.
- 🗂️ **Categories**: images, videos, audio, documents, apps (APKs), archives, large and recent files. Images, videos & co. are **grouped by folder** like albums (switchable to a flat list).
- ⚡ **Quick access** to phone storage, Downloads, Camera and Trash; **bookmarks** for your favorite folders (local or network).
- ✂️ **Copy, move, rename, delete, share, "open with"**, multi-select, select all, conflict handling (*keep both*, *replace*, *skip*).
- ✏️ **Rename several files at once**: search and replace, numbering or date taken, with a preview.
- 🗜️ **Archives**: look into **ZIP, 7z, RAR (4 and 5) and TAR**, open single files, unpack everything or a selection (with zip-slip protection). ZIP also with password. Create ZIP files.
- 📝 **Text editor** for text and code files up to 512 KB. Keeps encoding and line ends.
- 🔎 **Search**: live filter in the current folder, or a recursive search through all subfolders, including on network shares.
- 🖼️ **Thumbnails** for images, videos, album art and APK icons, and a **built-in image viewer** with full resolution when zooming, favorites and lossless rotation of JPEG photos.
- 🎬 **Video and music player** with subtitles, audio tracks, speed and background playback. Which formats play depends on the decoders of your phone.
- 📋 **Properties** with recursive folder size, file count and **checksums** (MD5, SHA-1, SHA-256).
- 🔗 **Copy path**, **new folder**, **new text file**.
- 📥 **"Save with Pyxis" in the share menu**: share anything from another app (photos, PDFs, links, text) and save it into any folder, by default Downloads, or directly onto your NAS.
- ↕️ Sort by name (natural order: *file2* before *file10*), date, size or type; folders first; hidden files on/off.

**Network shares (SMB 2 / 3)**
- 🖧 Add servers with **user/password**, **guest** or **anonymous** access, optional domain, custom port.
- 📡 **Network scan** finds SMB servers in your Wi-Fi, including their NetBIOS names.
- 📂 **Share list** of the whole server, or pin one share directly.
- 🔐 **SMB 3 encryption** per server, passwords stored encrypted with the Android Keystore.
- ▶️ **Play videos and music** directly from the NAS, in the built-in player or in VLC, MX Player and others, with seeking. No download needed.
- ⏯️ **Transfers continue** after a lost connection, a cancellation or when the app was closed (files from 8 MB). Optional **checksum comparison** of every copy.
- ⏰ **Wake on LAN** wakes a sleeping PC or NAS in the same network.
- 🔁 Transfers in **every direction**: phone ↔ NAS, NAS ↔ NAS, between two servers.
- 🧪 **Connection test** in the server dialog shows the available shares or the exact error.

**Modern & light**
- 🎨 Material 3 with **dynamic color**, **any accent color**, light/dark/system, **pure black** for OLED, three corner styles, two list densities, list or grid. See [Customizing the design](#customizing-the-design).
- 📦 **About 7 MB** APK: no ads, no trackers, no analytics, no Google Play Services.
- 🔔 Transfers keep running in the background. The **status bar notification** shows progress, **live speed** and remaining time (*Cancel all* included), and a short summary when a transfer is done.

## Why it's fast

SMB performance on phones is usually limited by **round-trips**, not by bandwidth: a typical client sends one request, waits for the answer, then sends the next one. On Wi-Fi, every wait leaves the link idle. Pyxis avoids that:

| Technique | Effect |
|---|---|
| **Pipelined I/O** | Up to 16 READ/WRITE requests per file are in flight at once (default 4), so the link never idles while waiting for a reply. |
| **Large requests** | Requests of up to 8 MB (default 2 MB) with SMB 2.1+ multi-credit, capped by what the server allows. |
| **Parallel files** | Several files are transferred at the same time (default 3), which hides the per-file open/close latency for folders with many small files. |
| **Server-side copy** | Copies within the same share use `FSCTL_SRV_COPYCHUNK`: the data never crosses your Wi-Fi. Moves within a share are a simple rename. |
| **Kernel copy for local files** | Local → local uses `FileChannel.transferTo` (no copying through app memory). |
| **Connection reuse** | One authenticated session per server; shares stay connected while you browse. |
| **Tuned sockets** | 4 MB TCP buffers for proper window scaling, no Nagle delay. |
| **Wi-Fi lock** | Keeps the Wi-Fi radio out of power-save mode while a transfer runs (can be switched off). |

All of these can be tuned under *Settings → Network & speed*.

<details>
<summary><b>Measurements</b></summary>

Integration test against Samba 4.19 on the same machine (loopback, 48 MB file, 2 MB requests, SHA-256 verified):

| Requests in flight | Upload | Download |
|---|---|---|
| 1 (classic, one at a time) | 88 MB/s | 101 MB/s |
| 4 (Pyxis default) | 113 MB/s | 146 MB/s |
| 8 | 104 MB/s | 150 MB/s |

Loopback has almost no latency, so these numbers mainly show the protocol overhead. Over Wi-Fi each round-trip takes milliseconds instead of microseconds, which is exactly where pipelining helps most. Run the test yourself, see [Development](#development).
</details>

## Installation

1. Download `Pyxis-x.y.z.apk` from [**Releases**](../../releases/latest) to your phone.
2. Open it and allow installing from this source when Android asks.
3. To update, install the new version over the old one. Settings and saved servers are kept.

Requires **Android 8.0 or newer**.

## Getting started

1. **Open Pyxis** and tap **Grant access**. Android shows the *All files access* screen; switch it on for Pyxis. (Android 10 and older ask for the storage permission instead.)
2. The home screen shows your storage, quick access, categories and network section. **Phone storage** opens your main folder; tapping the storage card opens the **storage analysis**.
3. **Long-press** a file to select it. The bottom bar offers copy, move, share, delete and more.
4. After **Copy** or **Move**, open the destination folder and tap **Paste** / **Move here** in the bar at the bottom.
5. Running transfers appear behind the ⇅ icon in the toolbar.

## Network shares (SMB)

### Adding a server

1. On the home screen, tap **Network → Scan** to find servers in your Wi-Fi, or **Add** to enter one manually.
2. Enter the **server address** (IP address like `192.168.1.10` or a name like `nas.local`, `fritz.box`).
3. Optional: a **share** name (e.g. `Media`). Leave it empty to see all shares of the server.
4. Enter your **user name and password**, or switch on **Guest access**.
5. Tap **Test connection**, then **Save**.

| Server | Notes |
|---|---|
| Synology, QNAP, TrueNAS, Unraid, OpenMediaVault | Work out of the box. Make sure SMB 2 or 3 is enabled (it is by default). |
| Windows PC | Use your Windows account (Microsoft accounts: the e-mail address and its password). Shared folders must be shared via *Properties → Sharing*. |
| FRITZ!Box / routers with USB storage | Address `fritz.box` or the router IP, user from the router's NAS settings. SMB 1 only routers are **not** supported. |
| macOS | *System Settings → General → Sharing → File Sharing*, enable "Windows File Sharing" for your user. |
| Samba on Linux | Any current version. |

### Streaming

Videos and music on a share play in Pyxis right away. For **Open with** (or if the built-in player is switched off in the settings), Pyxis serves the file on `127.0.0.1` (only reachable from your own phone, every link has a random token) and supports seeking. Other file types are downloaded to a temporary cache first and then opened.

### Tips for the best speed

- Use **5 GHz / 6 GHz Wi-Fi** close to the access point, or a USB-Ethernet adapter.
- Keep **encryption** off on your home network; it costs CPU time on both sides.
- For very fast networks, raise *Parallel requests* to 8 and *Request size* to 4–8 MB.

## Customizing the design

Everything is under *Settings → Appearance* and applies instantly:

| Option | Choices |
|---|---|
| Theme | System, light, dark |
| Dynamic color | Colors from your wallpaper (Android 12+) |
| Accent color | 10 presets or **any color** via the hue slider; a complete color scheme is generated from it |
| Pure black | True black backgrounds in dark mode, saves power on OLED |
| Corners | Sharp, rounded, extra round |
| List density | Comfortable or compact |
| View | List or grid, 2–6 grid columns |

The app icon is an adaptive icon and supports **themed icons** on Android 13+.

## Permissions & privacy

Pyxis has **no analytics, no ads and no tracking**. It connects to the servers you add yourself, and to GitHub to look for a new version: at app start, at most every 6 hours. This update check can be turned off in the settings. GitHub sees your IP address, as with any web request; Pyxis sends no data about you.

| Permission | Why |
|---|---|
| All files access (`MANAGE_EXTERNAL_STORAGE`) | A file manager needs to see and change all files. Android 10 and older: storage permission. |
| Internet, network & Wi-Fi state | Connect to SMB servers, scan the local network |
| Wake lock, foreground service, notifications | Keep transfers and music running in the background and show their progress |
| Install packages | Install APK files you open in Pyxis |
| Usage access (optional, granted in system settings) | Read how much space each app, its data and cache use for the storage analysis. Pyxis reads storage sizes only. |
| Query all packages | List all installed apps in the storage analysis |

Saved passwords are encrypted with an AES key that lives in the Android Keystore and never leaves the device. They are excluded from Android backups.

## Troubleshooting

**"Wrong user name or password"**
Check upper/lower case. On Windows with a Microsoft account use the e-mail address. Some NAS models need the **domain/workgroup** field (often `WORKGROUP`).

**The share list stays empty but the test says "Connected"**
Some servers don't allow listing shares. Enter the share name in the server settings.

**"Access denied" when copying to the server**
Your user only has read access to that share. Change the permissions on the server.

**The scan doesn't find my server**
The scan checks the local /24 network of your Wi-Fi. Servers in other subnets or behind VPNs have to be added by address.

**A video has no sound or doesn't play**
Pyxis uses the decoders of your phone; some formats such as DTS are missing on many devices. ↗ in the player opens the file in another app like VLC.

**Wake on LAN does nothing**
It has to be switched on in the BIOS/UEFI and in the network settings of the computer, and usually needs a network cable. It doesn't work over a VPN.

**Transfers stop when the screen is off**
Disable battery optimization for Pyxis (*Settings → Apps → Pyxis → Battery → Unrestricted*). See [dontkillmyapp.com](https://dontkillmyapp.com) for your phone brand.

## Languages

| Language | |
|---|---|
| 🇬🇧 English | default (also used for all other system languages) |
| 🇩🇪 German | |
| 🇫🇷 French | |
| 🇪🇸 Spanish | |
| 🇮🇹 Italian | |
| 🇳🇱 Dutch | |
| 🇵🇹 Portuguese | |
| 🇵🇱 Polish | |

Pyxis automatically uses your phone's **system language**. If it isn't one of the languages above, the app is shown in **English**.

On **Android 13+** you can pick a different language just for Pyxis: *Settings → Language* inside the app, or *Android settings → Apps → Pyxis → Language*.

**Adding a language:** copy `app/src/main/res/values/strings.xml` to `values-<code>/strings.xml` (e.g. `values-tr`), translate the texts (keep placeholders like `%1$s` and `%d`), and add the code to `resourceConfigurations` in `app/build.gradle.kts`. Corrections to existing translations are very welcome.

## Development

```bash
./gradlew assembleDebug          # debug APK   → app/build/outputs/apk/debug/
./gradlew assembleRelease        # release APK → app/build/outputs/apk/release/ (R8-minified)
./gradlew testDebugUnitTest      # unit tests
./gradlew lintDebug              # Android Lint
```

Requirements: JDK 17+, Android SDK with platform 35.

```bash
# SMB integration test against a real server (user pyxis / secret123, share "media")
PYXIS_SMB_HOST=192.168.1.10 ./gradlew testDebugUnitTest --tests '*SmbIntegrationTest*' -i

# Re-render the README screenshots into docs/screenshots
PYXIS_SCREENSHOTS=1 ./gradlew testDebugUnitTest --tests '*ScreenshotRenderer*'
```

**Stack:** Kotlin, Jetpack Compose + Material 3, coroutines, [smbj](https://github.com/hierynomus/smbj) for SMB 2/3. [Media3](https://github.com/androidx/media) plays media, [libarchive](https://github.com/zhanghai/libarchive-android) reads archives. No DI framework, no image library, no navigation library – that's how the APK stays small.

| Path | Purpose |
|---|---|
| `core/` | File model, `FileSource` abstraction, local file access, sorting |
| `smb/SmbPool.kt` | Session/share reuse, tuned sockets, SMB configuration |
| `smb/SmbSource.kt` | SMB browsing and the pipelined `SmbReader` / `SmbWriter` |
| `smb/ShareEnum.kt` | Minimal DCE/RPC client (SRVSVC `NetrShareEnum`) to list shares |
| `smb/NetworkScanner.kt` | Port-445 sweep plus NetBIOS name lookup |
| `smb/SmbStreamServer.kt` | Local HTTP server with Range support for streaming |
| `transfer/` | Job queue (copy, move, delete, archives), continuing unfinished copies, foreground service, Wi-Fi lock |
| `archive/`, `player/` | Reading archives with libarchive, playback service with Media3 |
| `ui/` | Compose screens: home, browser, servers, transfers, settings, viewer |
| `ui/theme/Theme.kt` | Color scheme generation from any seed color, shapes, typography |

GitHub Actions builds, tests and lints every push (artifact **Pyxis-debug-apk**). Releases are created by the release workflow, see [docs/RELEASE.md](docs/RELEASE.md).

Changes are listed in the [CHANGELOG](CHANGELOG.md).

## License

Pyxis is **source-available** under the [PolyForm Noncommercial License 1.0.0](LICENSE.md): the code is open to read, use, change and share for noncommercial purposes. Making money with it requires the author's permission.

| | |
|---|---|
| ✅ **Private use** | free |
| ✅ **Modifying, forking and sharing** for noncommercial purposes | free, with **attribution** (see below) |
| ✅ Use by **noncommercial organizations** (schools, universities, charities, public institutions) | free, with attribution |
| 💼 **Commercial use** (selling, ads, in-app purchases, paid services, use in or by companies) | **only with my prior written consent**, e.g. a license fee or revenue share. See [COMMERCIAL.md](COMMERCIAL.md) |

### Attribution is required

If you share Pyxis or anything based on it (a fork, a modified app, code you copied), you must:

1. **Keep the [LICENSE.md](LICENSE.md)** file, including the `Required Notice:` lines at the top, and pass it on with every copy.
2. **Name the original project and author** in a visible place, e.g. your README and the app's *About* screen:

   ```text
   Based on Pyxis File Manager by Marvin Ramm – https://github.com/marvinramm/Pyxis-File-Manager
   Licensed under the PolyForm Noncommercial License 1.0.0
   ```
3. **Not pass it off as your own** original work, and make clear that your version is modified.

### Commercial use

Anything where you or your organization earn money with Pyxis or its code needs a written agreement **before** you start: selling it, publishing it as a paid or ad-supported app, bundling it into a product, or using it in a company. Reach out via [GitHub](https://github.com/marvinramm), details in [COMMERCIAL.md](COMMERCIAL.md).

### Why not a classic open-source license?

Licenses like MIT, Apache or GPL (OSI "open source") always allow commercial use. PolyForm Noncommercial is a well-known, lawyer-drafted license that keeps the code open for everyone to learn from and build on privately, while commercial use stays a matter of agreement.

### Third-party components

[smbj](https://github.com/hierynomus/smbj) (Apache 2.0), [Bouncy Castle](https://www.bouncycastle.org/) (MIT), [libarchive](https://www.libarchive.org/) (BSD), AndroidX / Jetpack Compose / Media3 (Apache 2.0), Kotlin (Apache 2.0). Their licenses apply to those components.

Copyright © 2026 Marvin Ramm

---

*Pyxis is an independent project. "Android" is a trademark of Google LLC. Server and product names in this README are trademarks of their respective owners and are used only to describe compatibility.*
