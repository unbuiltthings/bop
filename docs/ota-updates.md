# OTA app updates

Bop can update itself when it is installed from an APK rather than Google Play. The updater
is intentionally conservative: it only installs an APK that matches a checksum, belongs to
`org.bop.dictation`, has the expected version code, and is signed by the same certificate as
the running app. The final install always goes through Android's confirmation dialog.

## How it works

1. A background `UpdateWorker` (every ~12 hours, and shortly after launch when the last check is
   more than 6 hours old) fetches the HTTPS manifest.
2. The newest release newer than the installed `versionCode` and compatible with the device SDK is
   selected. Skipped versions stay hidden unless the release is marked `mandatory`.
3. If automatic downloads are enabled (and the network policy allows it), the APK is downloaded to
   `cacheDir/updates/`.
4. The downloaded file is verified: size, SHA-256, package name, version code, and signing
   certificate. Any mismatch deletes the file.
5. When the download is ready, a notification and the Settings card offer **Install update**.
   Android shows the package installer confirmation. If Bop is not yet allowed to install
   unknown apps, the card offers **Allow installs**.
6. The installed APK replaces the app; models and preferences are preserved. Reopening Bop
   shows the new version.

Everything is configured from **Settings → Device & system → App updates**: automatic checks,
automatic downloads, and Wi-Fi-only downloads. A manual **Check now** button is always available.

## Configure the feed URL

The URL is baked into each build from a Gradle property:

```bash
./gradlew assembleRelease \
  -Pbop.updateManifestUrl=https://updates.example.com/bop/manifest.json
```

Set it in CI or in `~/.gradle/gradle.properties`:

```properties
bop.updateManifestUrl=https://updates.example.com/bop/manifest.json
```

If the property is empty, the updater reports "not configured" and makes no network calls. Debug
builds additionally allow plain HTTP for loopback hosts (`localhost`, `127.0.0.1`, `10.0.2.2`) so
the flow can be tested locally; release builds require HTTPS.

### Cloudflare R2 feed

The production feed is `https://ota.adhilroshan.in/manifest.json`, served from the `bop-ota`
R2 bucket. The app reads the URL from `bop.updateManifestUrl`. Publish manifests whose APKs use `org.bop.dictation`. After building the APK and generating
`ota/manifest.json`, run these commands from the repository root:

```bash
npx wrangler r2 object put bop-ota/bop-0.2.1.apk --remote \
  --file android/app/build/outputs/apk/release/app-release.apk \
  --content-type application/vnd.android.package-archive \
  --cache-control 'public, max-age=31536000, immutable'
npx wrangler r2 object put bop-ota/manifest.json --remote \
  --file ota/manifest.json \
  --content-type application/json \
  --cache-control 'no-store'
```

Use a unique APK object name for every version and upload the manifest last. Replace `0.2.1` with
the version being published. Keep the APK signing key outside the bucket and repository.

## Manifest format

```json
{
  "schema": 1,
  "latest": {
    "versionCode": 4,
    "versionName": "0.4.0",
    "apkUrl": "https://updates.example.com/bop-0.4.0.apk",
    "sha256": "64 lowercase hex characters",
    "sizeBytes": 48123456,
    "minSdk": 26,
    "publishedAt": "2026-11-02",
    "mandatory": false,
    "changelog": [
      "Faster voice keyboard startup",
      "Fixed overlay crash on Android 14"
    ]
  },
  "releases": []
}
```

| Field | Required | Notes |
| --- | --- | --- |
| `schema` | yes | Must be `1`. |
| `versionCode` | yes | Positive integer. Must be greater than the installed app's version code. |
| `versionName` | yes | Displayed to the person. |
| `apkUrl` | yes | HTTPS URL of the APK. |
| `sha256` | yes | SHA-256 of the APK, 64 hex characters. |
| `sizeBytes` | yes | Exact APK size in bytes. |
| `minSdk` | no | Releases above the device's SDK are ignored. Defaults to `0`. |
| `publishedAt` | no | Free-form display string, for example `2026-11-02`. |
| `mandatory` | no | Hides **Skip this version** and raises notification priority. Installation still requires user confirmation. |
| `changelog` | no | Array of short lines, or one newline-separated string. |

`latest` is a convenience pointer and wins if the same `versionCode` also appears in `releases`.
`releases` may be used for history or as the only source of releases. Release entries are validated
before any download starts; one malformed entry fails the whole manifest.

A complete example lives at [`ota/manifest.example.json`](../ota/manifest.example.json).

## Release checklist

1. Bump `versionCode` and `versionName` in `android/app/build.gradle.kts`. **Every published APK
   must have a higher version code than the previous one.** The updater never downgrades. CI can
   override them without editing the file:

   ```bash
   ./gradlew assembleRelease \
     -Pbop.versionCode=4 \
     -Pbop.versionName=0.4.0
   ```
2. Build with the same signing key as the installed app. The Gradle build reads these environment
   variables when `BOP_KEYSTORE_PATH` is set:

   ```bash
   export BOP_KEYSTORE_PATH=/secure/bop-release.jks
   export BOP_KEYSTORE_PASSWORD=...
   export BOP_KEY_ALIAS=bop
   export BOP_KEY_PASSWORD=...
   ./gradlew assembleRelease -Pbop.updateManifestUrl=https://updates.example.com/bop/manifest.json
   ```

   Without a keystore the release build stays unsigned and cannot be installed over an existing
   build.
3. Upload the APK to the CDN and wait until it is fully available.
4. Generate or update the manifest entry:

   ```bash
   python3 ota/generate_manifest.py \
     --apk android/app/build/outputs/apk/release/app-release.apk \
     --version-code 4 \
     --version-name 0.4.0 \
     --apk-url https://updates.example.com/bop-0.4.0.apk \
     --notes-file RELEASE_NOTES.txt \
     --output ota/manifest.json
   ```

5. Upload `manifest.json` last, after the APK is live.
6. Sanity-check from a device running the previous version: Settings → App updates → Check now.

## Local end-to-end test

```bash
# Build two signed debug APKs with different version codes.
# Serve one APK plus a manifest from the host.
cd /tmp/bop-ota && python3 -m http.server 8000

# Point the app at the local feed (10.0.2.2 is the host from an Android emulator).
./gradlew assembleDebug \
  -Pbop.updateManifestUrl=http://10.0.2.2:8000/manifest.json
```

The manifest's `apkUrl` must also use `http://10.0.2.2:8000/...`. Debug builds accept plain HTTP
for loopback hosts only; release builds require HTTPS. For a physical device, run
`adb reverse tcp:8000 tcp:8000` and use `http://127.0.0.1:8000/...` for both URLs. Install the
first debug APK, open Settings → App updates, and tap **Check now**.

## Security notes

- APK checksums are verified before the file is handed to the installer.
- The signing certificate of the downloaded APK must match the installed app's certificate, so a
  compromised CDN cannot substitute a repackaged app even with a matching checksum in the manifest.
- The manifest itself is not signed. Protect the hosting account/CDN and keep the manifest behind
  HTTPS. If the feed host is not trusted, the next hardening step is signing the manifest with an
  Ed25519 key whose public key is embedded in the app.
- The downloaded APKs live in the app cache (`cacheDir/updates`) and are deleted after install,
  when superseded, or when the person skips a version. If Android clears the cache, the updater
  simply offers the download again.

## Current limits

- Google Play builds should use Play's In-App Update API instead; this updater is for sideloaded
  distribution.
- Truly silent installation requires device-owner provisioning. Bop always confirms with the
  person through the Android installer.
- Update checks are best-effort. WorkManager may defer them under Doze or battery restrictions.
