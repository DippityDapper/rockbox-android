# Making a release

Releases are published on GitHub, where people (and Obtainium) download them. Both APKs must be signed with the same release key, or Rockbox won't trust the Quarry plugin automatically.

## Once

Create the release key:

```sh
scripts/make-release-key.sh
```

It asks for a password, creates the key (default `~/dev/keys/rockbox-release.jks`) and writes the git-ignored `keystore.properties`. Back the key file up and keep the password: an update signed with any other key won't install over the old version.

## Every release

1. Raise `versionCode` by one and set `versionName` in both `app/build.gradle.kts` and `quarry/build.gradle.kts`. Android refuses an update whose `versionCode` isn't higher.
2. Build and test:

   ```sh
   ./gradlew testDebugUnitTest :app:assembleRelease :quarry:assembleRelease
   ```

3. Check both APKs carry the same certificate:

   ```sh
   apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
   apksigner verify --print-certs quarry/build/outputs/apk/release/quarry-release.apk
   ```

4. Copy them to `rockbox-<version>.apk` and `rockbox-quarry-<version>.apk`, commit, tag `v<version>`, push, then publish:

   ```sh
   gh release create v<version> rockbox-<version>.apk rockbox-quarry-<version>.apk --title "Rockbox <version>" --notes-file notes.md
   ```

## What phones do with a release

Rockbox 0.1.4 and newer look at the latest release once a day (`/repos/<updateRepo>/releases/latest` on the GitHub API; `updateRepo` is in `gradle.properties`) and install it on their own unless someone turned that off. So:

- **Test the release build before publishing.** Within a day it is on every phone, and a release can't be taken back from phones that already installed it. A broken version is fixed by publishing a newer one.
- **The tag is `v` plus the `versionName`.** Rockbox compares the tag with the installed version (`v0.1.10` is newer than `v0.1.9`). Drafts and pre-releases are ignored.
- **The file names pick the app.** Rockbox takes the asset matching `^rockbox-[0-9]` for itself and `^rockbox-quarry-[0-9]` for Quarry (set in `quarry/src/main/AndroidManifest.xml`).
- **The key must stay the same.** Before installing, Rockbox checks that the download is the same app, has a higher `versionCode` and is signed with the key of the copy on the phone.
