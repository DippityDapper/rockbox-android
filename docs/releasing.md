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

4. Copy them to `rockbox-<version>.apk` and `rockbox-quarry-<version>.apk` (the names Obtainium's filters in [install.md](install.md) expect), commit, tag `v<version>`, push, then publish:

   ```sh
   gh release create v<version> rockbox-<version>.apk rockbox-quarry-<version>.apk --title "Rockbox <version>" --notes-file notes.md
   ```
