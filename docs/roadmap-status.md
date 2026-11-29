# Roadmap status (working notes)

This file records what is done and the decisions made along the way, so work can resume after a
break.

## Decisions
- Names: the app is **Rockbox** (`gradle.properties` → `appName`), the server next to Navidrome
  is **Quarry**. Package `app.dippd.music` stays as it is.
- GPL-3.0 (`LICENSE`). FOSS only: no Google Play Services, no Chromecast.
- http:// and user-installed CAs allowed in every build (self-hosters); the setup screen warns
  about http:// to non-home-network hosts.
- Quarry is **optional**: without it the app is a full Navidrome/Subsonic client.
- **Plugins (2026-11-26):** Rockbox itself is a local player. Navidrome and Mixes are built-in plugins, and Quarry is a separate plugin app. Plugins are installable from the start and use only the public SDK. Layouts and themes stay built in; plugins add UI only in slots. No code comments anywhere; docs live in markdown.
- Login never stores a password. Navidrome: `POST /auth/login` gives `subsonicSalt`/`subsonicToken`;
  other Subsonic servers: salt + md5 computed once at login, then the password is dropped.
- Test setup: an Android 17 emulator (API 37, AOSP image, no Google) against a Navidrome and a
  Quarry server on the local network. Debug builds import a session from
  `files/import-profile.json` (pushed with adb), made by Quarry's `POST /v1/sessions`, so no
  password is typed.

## Plugin architecture (branch `plugins`)
Done:
- **SDK** (`sdk/`, `sdk-okhttp/`).
  - Items and ids, sources, connections, slots, extensions, UI kit.
  - It can be published as a Maven artifact (`publishToMavenLocal`).
- **Loader.**
  - Discovery by intent action, trust by signing key, version check, a class loader per plugin.
  - Crash tracing that turns a plugin off after two crashes.
  - Safe mode after two unexplained early crashes, or on demand.
  - Reloads when plugins are installed, updated or removed.
- **Core.**
  - Track/ItemId model, a generic stream resolver, the artwork provider.
  - Offline engine and keep rules for any source, the lyrics chain, play reporting with retries.
  - Sync screen with **Sync now**.
  - Local playlists and likes.
  - Lyrics from the song file's tags for phone music.
  - Plugins, Connections and Sync screens.
  - Search tabs for search providers, acquirers offered for results, mixes in Android Auto.
  - A More tab for extra plugin tabs.
- **Built-ins and Quarry.**
  - Built-in plugins: Navidrome, Mixes.
  - The Quarry plugin app has 5 plugins: core with lyrics and sync, downloads with share handling, discovery, listen together, and tools.
- **Migration from v1.**
  - Backup to `files/backup-v1`.
  - Room v1 to v2, profiles to connections, queue conversion.
  - Tested on the emulator fixture.
- **Build rules.** Plugins may depend only on `:sdk` and `:sdk-okhttp`, built-ins may add only Retrofit, and no plugin may import `app.dippd.music.*`.
- **Docs.** `docs/architecture.md`, `docs/plugin-guide.md`, `docs/sdk/`, `docs/contracts/`, `plugin-template/`.

Not done yet:
- Built-in alternative layouts, plugin repositories (add a list by URL), testing on Android 8.
- An automated test that loads each built-in plugin from its own APK through the real loader. The build rules cover the same ground at compile time.
- An API dump check for the SDK (binary-compatibility validator).

## Done before the plugin work
- Phase 0: emulator, git + LICENSE, package rename, no built-in server defaults, profiles (multi-server,
  Navidrome-only sign-in), service feature switches (`/v1/features`), settings screen.
- Phase 1 (player): MediaLibraryService + Android Auto tree, `appsong:` URIs resolved per play
  (offline file / stream quality by network), stream cache, ReplayGain + fades, EQ + bass boost,
  skip silence, saved queue, play history + scrobbling (Room), sleep timer, lyrics (server, then
  LRCLIB via `/v1/lyrics` if on), now-playing redesign, queue screen, song menu, phone downloads
  (WorkManager). Verified on the emulator incl. offline playback with the network off.

- Phase 2 (library/offline): Home shelves, Library tabs, album/artist/playlist/genre/liked
  screens, library search, offline mode, Downloaded tab, smart downloads (SyncWorker), stats.
- Phase 4 (discovery): local radio/mixes/forgotten favorites/new from your artists; voice search;
  online discovery on the service (`/v1/discover/*`, off unless `discovery_enabled`) with Home
  shelves "Popular now" and "New releases from artists you follow". Not tried live (switch off).

## Testing tips
- Emulator helpers live in the session scratchpad (`e` = adb -s emulator-5554, `tap.py "<text>"`,
  `shot.sh <name>`, `make-import.sh <out> yes|no <name>` for a debug sign-in).

- Phase 5 (social): listen together (service rooms + events), People (Navidrome accounts via the
  service), share links (needs Navidrome sharing on), "Listening now".
- Phase 6: Glance widget, quick-settings tile, download notifications.
- Also: "On this device" (MediaStore), uploads, smart playlists (service writes .nsp; editor).
- Phase 7: public READMEs, generic compose template + .env example (service `deploy/`), CI
  workflows (not pushed anywhere), F-Droid fastlane metadata. Lint: 0 errors.

- Recommendations: a taste profile from Navidrome's per-account stats on every song (play count,
  last played, liked, rating; one search3 sweep cached 6 h) plus plays on this phone. Topics:
  For you, top artists, per-artist and per-genre mixes, deep cuts, new to you, fresh for you,
  rediscover, liked songs mix; online picks (Quarry /v1/discover/mix) when Discovery is on.

- Offline: the app notices on its own when the server can't be reached (no network, or a home
  address while away; checked on network changes, every 30 s while down) as well as the Offline
  mode switch. Then only music on the phone shows: Home (downloads only), Library (Downloaded,
  On this device), albums/artists/kept playlists/liked from downloads, queue songs that aren't
  downloaded faded and skipped, and server-only actions hidden (song menu, heart, upload, fixes,
  Quarry tab). Downloads save the cover and lyrics with the song (a saved "no lyrics" is checked
  again when online). Missing files re-download; a deleted kept playlist is dropped.
- Keep downloaded follows changes right away (add to a kept playlist or like a song → it downloads).

## Not done / open
- Spotify playlist import (needs the user's own Spotify API keys).
- Sharing needs `ND_ENABLESHARING=true` in Navidrome.
- LRCLIB lyrics and online discovery use outside services, so they stay off until the server
  turns them on.
- Listen together tested as host only (one test account); member following isn't tried live.
- People: listing tested live; adding/changing/removing accounts only in unit tests.
- Wear OS and casting: out of scope (FOSS only).
