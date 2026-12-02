# Creating a release

Releases are built and signed by GitHub Actions (`.github/workflows/release.yml`).

## Steps

1. Bump the version in `app/build.gradle.kts`:
   - `versionCode` must be **higher** than in the previous release, otherwise Android rejects the update.
   - `versionName` is the displayed version, e.g. `1.1.0`.
2. In `CHANGELOG.md`, rename `## [Unreleased]` to `## [1.1.0] - YYYY-MM-DD` (or add that section). It becomes the release notes automatically.
3. Commit and push to `main`.
4. Start the release, either way works:
   - **On GitHub:** *Actions → Release → "Run workflow"* on `main`. The tag `v<versionName>` is created automatically.
   - **Via tag:**
     ```bash
     git tag v1.1.0
     git push origin v1.1.0
     ```
5. After a few minutes, `Pyxis-1.1.0.apk` and its SHA-256 checksum appear under **Releases**.

## Signing

Android only installs an update if it is signed with the **same key** as the installed version.

| Build | Key |
|---|---|
| **Release** (GitHub Actions) | Own release key from the repository secrets below. The workflow **fails** if the secrets are missing or the APK is signed with any other key (it checks the certificate fingerprint). |
| **Debug** (`.debug` app, CI artifact) | Shared project key `signing/pyxis-shared.keystore` (password `android`). It only signs the separate debug app and can't update a release install. |
| **Local release** without the variables below | Falls back to the shared key. Such APKs are for testing only. |

### Repository secrets

*GitHub → Settings → Secrets and variables → Actions → New repository secret*

| Secret | Value |
|---|---|
| `PYXIS_KEYSTORE_BASE64` | The keystore as one Base64 line: `base64 -w0 pyxis-release.jks` |
| `PYXIS_KEYSTORE_PASSWORD` | Keystore password |
| `PYXIS_KEY_ALIAS` | `pyxis` |
| `PYXIS_KEY_PASSWORD` | Key password (same as the keystore password for PKCS12) |

Release certificate (SHA-256): `1C:A9:3E:8A:E7:ED:00:64:D3:1E:AC:7B:42:EB:09:F5:2B:14:45:EE:EB:5F:F4:DD:B0:F6:D7:9F:27:9A:8E:51`

> ⚠️ Keep `pyxis-release.jks` and its password safe, e.g. in a password manager, and never commit them. Without them, no further updates of the app can be published. If the fingerprint above ever changes, update it in `.github/workflows/release.yml` as well.

To sign locally with the release key, set `PYXIS_KEYSTORE_FILE`, `PYXIS_KEYSTORE_PASSWORD`, `PYXIS_KEY_ALIAS` and `PYXIS_KEY_PASSWORD`, then run `./gradlew assembleRelease`.

You can check which key an APK was signed with:

```bash
apksigner verify --print-certs Pyxis-1.0.0.apk
```
