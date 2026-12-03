# Rockbox for Android

A free, open-source music player for Android. GPL-3.0. No subscription, no ads, no tracking.

> **AI disclosure:** Most of the code in this repository was written by AI coding agents, working from my direction.

On its own, Rockbox plays the music on your phone. **Plugins** add the rest:

- streaming from your own server;
- getting new music;
- recommendations, lyrics and scrobbling;
- listening with friends.

A plugin is a separate app. Anyone can write one and share it, with nothing to merge into this project. Rockbox loads it after you trust it. The plugins that ship inside Rockbox follow exactly the same rules.

## What you get

**Rockbox itself**

- **Playback:** background playback, lock screen, Bluetooth, Android Auto (browse and voice), home-screen widget, quick-settings tile.
- **Queue:** play next, add to queue, drag to reorder, shuffle and repeat, saved across restarts.
- **Sound:** fade between songs, ReplayGain volume leveling, equalizer and bass boost, skip silence, sleep timer.
- **Your music:** music already on the phone, with lyrics from the files' own tags. Playlists and likes kept on the phone, play history and listening stats.
- **Songs:** every song on a server in one list you can search by title, artist or album and sort by title, artist, album, recently added, most or recently played, year or length.
- **Playlists:** each playlist can be shown sorted the same ways, remembered per playlist on the phone. The playlist's own order never changes.
- **Offline:** downloads, "keep downloaded" rules and offline mode. These work for any plugin's music that can be downloaded.
- **Sync:** one screen where every plugin's sync task has a **Sync now** button.
- **Look:** themes, including dynamic color and pure black.

**Built-in plugins**

- **Navidrome**: Navidrome and other Subsonic servers. Streaming at the quality you choose per network, likes, ratings, playlists, server lyrics, scrobbling, share links, song and artist radio, "Listening now".
- **Mixes**: mixes from your plays, likes and ratings, such as for you, top artists, genres, deep cuts and rediscover.

**Quarry plugin app** (`quarry/`, for the Quarry server that runs next to Navidrome)

- Search YouTube Music, YouTube, SoundCloud and more, preview, and download to your library or phone.
- Share a link from another app to download it.
- A **Discover** tab: recommended songs, popular now and new releases from artists you play, with a preview before you download.
- Listen together, accounts for family and friends.
- Fixes inbox for tags, smart playlists, server admin.
- Each phone picks its own sources (for search and recommendations) and features under **Settings → Quarry → On this phone**. Admins set what the server allows for everyone.

**Private by design.** Rockbox talks only to the servers you add, and to GitHub once a day to look for its own updates. Plugins say whether they contact outside services, and you decide whether to trust each one. Passwords are used once to sign in and are never stored.

## Install

Download the APKs from the [latest release](https://github.com/DippityDapper/rockbox-android/releases/latest) and install them once. From 0.1.4 on, Rockbox updates itself and its plugins (**Settings → Updates**). Step by step: [docs/install.md](docs/install.md).

## For plugin authors

- [docs/plugin-guide.md](docs/plugin-guide.md): write, build and install a plugin.
- [plugin-template/](plugin-template/): a standalone project to start from.
- [docs/sdk/](docs/sdk/README.md): the SDK reference.
- [docs/contracts/](docs/contracts/navidrome.md): services that built-in plugins offer to other plugins.

## Build

Requirements: JDK 17+ and the Android SDK (`platforms;android-37.2`, `build-tools;36.0.0`). The Gradle wrapper downloads everything else.

```sh
./gradlew :app:assembleDebug
./gradlew :quarry:assembleRelease
./gradlew testDebugUnitTest
./gradlew :app:lintDebug
```

Release builds: create a key once with `scripts/make-release-key.sh` (it asks for a password and writes the git-ignored `keystore.properties`), then follow [docs/releasing.md](docs/releasing.md). Plugins signed with the same key as Rockbox are trusted automatically.

The app's name is set in one place: `appName` in `gradle.properties`.

## Set up

1. Install Rockbox. It plays the music on your phone right away.
2. To stream from a server, open **Settings → Servers → Add a server** and pick Navidrome. `http://` works on your home network; use `https://` over the internet.
3. To use Quarry, install the Quarry plugin and sign in under **Settings → Servers**. One sign-in sets up both Quarry and Navidrome. A plugin signed with a different key than Rockbox needs **Trust** under **Settings → Plugins** first.

## How it's built

Kotlin, Jetpack Compose (Material 3), Media3, Room, WorkManager, DataStore with Android Keystore, OkHttp, Coil and Glance. No Google Play Services. There is no dependency-injection framework: `AppContainer.kt` wires everything.

```
sdk/               public plugin API and UI kit
sdk-okhttp/        HTTP access for plugins
app/               Rockbox: player, core screens, plugin host
plugins/navidrome  built-in plugin
plugins/mixes      built-in plugin
quarry/            the Quarry plugin app
examples/hello     loader test plugin
plugin-template/   standalone starting point for new plugins
docs/              architecture, plugin guide, SDK reference
```

[docs/architecture.md](docs/architecture.md) explains how it fits together.

## License

GPL-3.0. See `LICENSE`.
