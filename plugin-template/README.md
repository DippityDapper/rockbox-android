# Rockbox plugin template

A minimal Rockbox plugin that builds on its own, outside the Rockbox repository. It shows:

- a bottom-bar tab with its own screen;
- a Home section;
- a song-menu action;
- a settings page;
- a **Sync now** task.

## Use it

1. Copy this folder and rename things:
   - `namespace` and `applicationId` in `plugin/build.gradle.kts`;
   - the package of the Kotlin files;
   - `rockbox.entry` in `AndroidManifest.xml`;
   - the plugin `id` in `ExamplePlugin.kt`.
2. Make the SDK available. Until it is published to a public Maven repository, publish it from a Rockbox checkout:

   ```sh
   ./gradlew :sdk:publishToMavenLocal :sdk-okhttp:publishToMavenLocal
   ```

3. Build and install:

   ```sh
   ./gradlew :plugin:assembleRelease
   adb install -r plugin/build/outputs/apk/release/plugin-release.apk
   ```

4. In Rockbox, open **Settings → Plugins** and trust the plugin.

The release build is signed with your debug key so it installs right away. Use your own key for anything you share, and keep it: Rockbox asks people to trust a plugin again if its key changes.

## Rules that matter

- Depend on the SDK with `compileOnly`. Don't bundle Kotlin, AndroidX, Compose, coroutines, serialization, Coil or OkHttp; Rockbox provides them.
- Keep `kotlin.stdlib.default.dependency=false` in `gradle.properties`.
- Match the Kotlin and Compose versions of the Rockbox you target (SDK 1.0: Kotlin 2.3.21, Compose BOM 2026.11.01).

The full guide is `docs/plugin-guide.md` in the Rockbox repository.
