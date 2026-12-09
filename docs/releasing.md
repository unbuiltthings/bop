# Releasing Bop

Releases are built and published by GitHub Actions. Pushing a `v*` tag runs
[`.github/workflows/release.yml`](../.github/workflows/release.yml), which tests the app, builds a
signed release APK, and attaches these files to a GitHub Release:

- `bop-<version>.apk` — the signed, installable app
- `bop-<version>.apk.sha256` — checksum for the download
- `bop-<version>-ota-manifest.json` — an in-app update manifest entry that points at the GitHub
  release asset

Every push to `main` and every pull request also runs
[`.github/workflows/ci.yml`](../.github/workflows/ci.yml): debug build plus unit tests.

## Versioning

Use stable semver tags: `vMAJOR.MINOR.PATCH` (`v0.3.0`). The workflow derives:

- `versionName` from the tag (`0.3.0`)
- `versionCode` as `MAJOR * 1_000_000 + MINOR * 1_000 + PATCH` (`0.3.0` becomes `3000`)

The version code must always increase for in-app updates to work. Do not reuse a tag.

## Required repository secrets

Add these under **Settings → Secrets and variables → Actions** (or with `gh secret set`):

| Secret | Meaning |
| --- | --- |
| `BOP_KEYSTORE_BASE64` | The release keystore, base64-encoded |
| `BOP_KEYSTORE_PASSWORD` | Keystore password |
| `BOP_KEY_ALIAS` | Key alias inside the keystore |
| `BOP_KEY_PASSWORD` | Key password |

Create the keystore secret from a file:

```bash
base64 -w0 bop-release.jks | gh secret set BOP_KEYSTORE_BASE64 --repo unbuiltthings/bop
gh secret set BOP_KEYSTORE_PASSWORD --repo unbuiltthings/bop
gh secret set BOP_KEY_ALIAS --repo unbuiltthings/bop
gh secret set BOP_KEY_PASSWORD --repo unbuiltthings/bop
```

Keep the keystore and passwords backed up somewhere safe. If the signing key is lost, existing
installs can no longer be updated in place. Never commit the keystore or passwords.

Optionally set the repository variable `BOP_UPDATE_MANIFEST_URL` to override the update feed URL
baked into the APK. It defaults to the value in `android/gradle.properties`.

## Publishing a release

1. Optionally write release notes at `ota/RELEASE_NOTES_<version>.txt`. If the file is missing,
   the workflow uses commit subjects since the previous tag.
2. Tag and push:

   ```bash
   git tag v0.3.0
   git push origin v0.3.0
   ```

   You can also run the **Release** workflow manually with a version number; it creates the tag.

3. Wait for the workflow, then check the release at
   <https://github.com/unbuiltthings/bop/releases>.

## Publishing the in-app OTA update

The app checks the feed configured by `bop.updateManifestUrl`
(`https://ota.adhilroshan.in/manifest.json` by default). A GitHub release does not update that
feed by itself. To roll an update out to existing installs, upload the release manifest:

```bash
npx wrangler r2 object put bop-ota/manifest.json --remote \
  --file bop-<version>-ota-manifest.json \
  --content-type application/json \
  --cache-control 'no-store'
```

The manifest points `apkUrl` at the GitHub release asset, so the APK itself does not need to be
copied to the bucket. See [ota-updates.md](ota-updates.md) for the manifest format and
troubleshooting.
