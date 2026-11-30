# How Rockbox is built

Rockbox is a music player for the phone. On its own it plays the music already on the phone. Everything else comes from **plugins**: servers to stream from, ways to get new music, recommendations, lyrics, scrobbling and sync. A plugin is a separate Android app that Rockbox finds, checks and loads. The plugins that ship inside Rockbox (Navidrome and Mixes) follow exactly the same rules and use only the public SDK.

This page is for people working on Rockbox itself. If you want to write a plugin, start with [the plugin guide](plugin-guide.md).

## Modules

```
sdk/                 public plugin API and UI kit (package app.dippd.rockbox.sdk)
sdk-okhttp/          gives plugins Rockbox's OkHttp client (the only place OkHttp types appear)
app/                 Rockbox: the player, the core screens and the plugin host
plugins/navidrome/   built-in: Navidrome and Subsonic servers
plugins/mixes/       built-in: mixes and topics from your play history
quarry/              separate app app.dippd.rockbox.quarry: five plugins for the Quarry server
examples/hello/      test plugin used to check the loader (trust, newer SDK, crashes)
plugin-template/     standalone Gradle project to start a new plugin from
docs/                this folder
```

The root `build.gradle.kts` enforces the plugin rules at build time:

- Every plugin module (`plugins/*`, `examples/*`, `quarry`) may depend only on `:sdk` and `:sdk-okhttp` among the project's modules.
- Built-in plugins may add only Retrofit as an outside library, because Rockbox carries it for them.
- No plugin source file may import `app.dippd.music.*`. At runtime the plugin class loader refuses those classes too.
- No plugin source may use function or constructor references (`x::y`, `::Name`); the build check rejects every `::` except `::class`. Loaded from a plugin APK, they loop forever on Android 11 (seen on a Galaxy S21), so plugins use lambdas.

## Inside the app

```
app/src/main/java/app/dippd/music/
  MusicApp.kt          startup order: crash guard, backup, container, migration, plugins, workers
  AppContainer.kt      every long-lived object, created once in dependency order
  plugins/             finding, trusting, loading and guarding plugins
  connections/         saved connections, per-plugin settings and encrypted secrets
  library/             LibraryService (routes to sources), phone music, local playlists, lyrics chain, artwork provider
  player/              playback service, queue, stream resolving, play reporting, Android Auto tree
  offline/             downloads, keep-downloaded rules, saved lyrics
  sync/                the Sync screen's tasks and scheduled plugin work
  data/                Room database, preferences, Keystore, migration from the old app
  ui/                  Compose screens by area
  widget/              home-screen widget and quick-settings tile
```

### Items and ids

Everything Rockbox shows is an `Item`: a `Track` or a `Collection` (album, artist, playlist, genre or folder). Each item has an `ItemId` in the form `kind:source:connection:key`. Some examples:

| Id | Meaning |
|---|---|
| `t:local:device:4211` | a song on the phone (its MediaStore id) |
| `t:navidrome:4d86…:rvMiow` | a song on a Navidrome connection |
| `pl:rockbox:local:7` | a playlist kept on the phone |
| `f:navidrome:4d86…:liked` | the liked songs of a connection |

`source` names the `LibrarySource` that owns the item. `LibraryService` routes every browse, search, stream, like and playlist edit to that source, so the rest of the app never knows which plugin it is talking to.

### Playback

Queue items carry `rbtrack:<ItemId>` URIs. `StreamResolver` turns each one into something playable at the moment it plays:

1. the downloaded file, if there is one;
2. the MediaStore file for phone music;
3. otherwise the source's `stream()` answer, with its headers and cache key.

Before it asks a source, it waits for the plugins to finish loading. That matters on a cold start from Android Auto or a widget. Previews of songs that aren't in any library use `rbpreview:<token>` URIs, which point at a request the plugin registered.

Artwork is served by one content provider, `${applicationId}.art`. It returns the saved cover if there is one, then a cached copy, then the source's `artwork()` answer. Lists, the player, the notification and Android Auto all use it.

Each play goes to every `PlayListener`, for example the Navidrome scrobbler. A delivery that fails is kept in the `play_deliveries` table and retried later, up to 10 times. One stuck delivery doesn't hold up the others: after three failures in a row, that listener waits for the next try. Previews are never recorded or sent.

Shuffle reorders the queue itself, so the queue always shows the real play order. ExoPlayer's own shuffle order is never used: `ShufflingPlayer` wraps the player for the media session and gives ExoPlayer an unshuffled order.

- **Turning shuffle on.** The current song moves to the top and every other song is shuffled after it. `QueueOrder` remembers each song's place in the original order.
- **While shuffled.** **Play next** puts songs right after the current one, and **Add to queue** puts them at the end. Removing and dragging songs work as usual.
- **Turning shuffle off.** Everything goes back to the original order, and playback stays on the current song. Songs added with Play next come right after the song that was playing when they were added; songs added to the queue go at the end.
- **Saving.** The saved queue keeps both orders, so shuffle can still be undone after a restart.

### Offline

- Downloads work for any source that answers `download()`.
- Keep-downloaded rules (liked songs, playlists, newest and so on) follow library changes. When a plugin calls `library.changed(id)`, the rule is checked again right away.
- Covers and lyrics are saved next to each download.
- A downloaded song still plays after its plugin is removed.

"Can play now" is generic: the song is on the phone, or its connection is reachable and offline mode is off.

### When a server changes its ids

A source can tell Rockbox that its server changed ids (Navidrome 0.64 re-encoded most song, playlist and user ids). `LibraryService.rekey()` runs `IdMigration` once: it rewrites every saved id for that connection in one database transaction (plays, downloads, keep-downloaded rules, likes, local playlist tracks), then the playlist view settings, the saved queue file and saved lyrics file names. If a download already exists under the new id, the old row is dropped. Afterwards it deletes audio and cover files in that connection's download folder that no download row points to (skipping `.part` files and anything changed in the last 10 minutes), so nothing is left behind. Before anything is saved later, `LibraryService.current()` passes the track through the source's `currentKey()`, so old ids still in memory (the playing queue) never reach the database again. The Navidrome plugin detects the change from the server version in `ping`, upgrades every id it sends, and asks for the rekey once per connection.

### Listening history

`ListeningHistory` combines the listening stats of every connected server whose source reports `Capability.STATS` with the plays, likes and music on the phone. The person picks the sources under **Settings → Listening history**; new servers count by default.

- While **Send plays to your server** is on, a song's plays are the larger of the server's and the phone's counts, since the phone's plays were also sent to the server. When it's off, the counts are added.
- Plugins read the result through `History.listening()`. Made for you and Quarry's discovery both use it.
- The result is cached for two minutes.
- **Listening stats** (`ui/stats`, numbers from `library/ListeningStats.kt`) uses it for **All time** totals: plays, listening time, top artists, songs, albums and genres, decades, ratings, recently played and forgotten favorites across every counted source. Navidrome's totals come from its library snapshot, which refreshes every six hours and the next time it's needed after you sign in to the server again.
- Dated stats (**This year**, **30 days**, **7 days**, and the charts and streaks under All time) come from `ListeningHistory.plays(from, to)`: each counted server's `playHistory()` plus the phone's own play log, leaving out phone plays of a server's songs when that server returned a history and plays are sent to it. A server that only keeps totals adds the songs it last played in the period, and a server that needs another sign-in gets a card on the stats screen. The history is cached for two minutes and cleared when a connection is saved.

### Lyrics

`LyricsService` checks these in order:

1. lyrics saved with a download;
2. for phone music, lyrics in the song file's own tags (ID3 `USLT`, Vorbis `LYRICS`, MP4 `©lyr`), read with media3-inspector;
3. the providers that plugins register, by priority (lowest number first).

Offline, only saved lyrics and lyrics in the song file are used. A saved "no lyrics" is checked again online. A network failure is never saved as "no lyrics".

### Sync

The Sync screen lists Rockbox's own keep-downloaded rules, a "Song details" step and every plugin's `SyncTask`. Song details asks each source for the songs Rockbox has saved copies of (downloads, history, phone playlists and likes) and updates the stored names, artists, albums and covers when they changed on the server. It also runs after the background keep-downloaded check. Each one has its own **Sync now** button, and there is also a **Sync all** button.

A task with a `Schedule` runs as periodic WorkManager work named `p:<plugin>:<task>`, through one generic worker. Plugins never touch WorkManager themselves.

## The plugin host

- **Finding plugins.** Rockbox asks the package manager for apps with an activity for the intent action `app.dippd.rockbox.PLUGIN`. It reads the metadata `rockbox.entry` (a `Plugin` or `PluginBundle` class) and `rockbox.sdk.major` / `rockbox.sdk.minor`. A package watcher reloads plugins when an app is installed, updated or removed.
- **Version check.** The plugin must use the same SDK major, and a minor no newer than Rockbox's. A plugin that fails this check is listed as needing a newer Rockbox.
- **Trust.** Rockbox compares the SHA-256 of the plugin's signing certificate with its own.
  - A plugin signed with the same key is trusted automatically.
  - Any other plugin stays off until you tap Trust. The Trust dialog shows the fingerprint and what the plugin says it does.
  - If the key changes, the plugin becomes untrusted again.
- **Class loading.** Each plugin gets its own `PluginClassLoader`:
  - `app.dippd.music.*` is always refused.
  - The SDK and the shared libraries (Kotlin, coroutines, serialization, AndroidX and Compose, Coil, OkHttp and Okio) come from Rockbox.
  - Everything else comes from the plugin's APK.
- **Resources.** A plugin's strings and drawables load from its own APK. `LocalPluginResources` is set around its composables, so `pluginString` and `pluginVector` find them. Plugin UI always uses Rockbox's theme.
- **Requirements.** A plugin can name other plugins in `PluginInfo.requires`. It loads only when they are on.
- **Guarding.**
  - Every call into a plugin runs under `guarded()` with a time limit: 60 seconds by default, and 60 seconds for song actions.
  - Crashes are traced to a plugin by the classes its loader defined. Two crashes within 24 hours turn that plugin off.
  - If Rockbox crashes twice within 30 seconds of starting, and neither crash can be traced to a plugin, the next start is in safe mode. In safe mode only built-ins run. You can also start safe mode by hand from the Plugins screen.
- **Contributions.** What a plugin registers is kept per plugin. When the plugin is turned off, updated or removed, its screens, sections, actions and workers disappear together.

Plugins run inside Rockbox's process. They have Rockbox's Android permissions and can reach anything Rockbox can, which is why the Trust step exists.

## Updates

`updates/` keeps Rockbox and every plugin app up to date from GitHub releases.

- **Where updates come from.** Rockbox's own source is `BuildConfig.UPDATE_REPO` (the `updateRepo` Gradle property) with the asset pattern `^rockbox-[0-9]`. A plugin app names its own in the manifest metadata `rockbox.update.github` and `rockbox.update.asset`. Debug builds, and plugins signed with the same debug key, are never updated from GitHub.
- **Checking.** `UpdateManager.check()` asks `GET /repos/{repo}/releases/latest` once per repository and compares the tag with each installed `versionName` (`Versions`). A newer version is remembered until it's installed. `UpdateWorker` runs once a day; **Check now** runs it by hand.
- **Installing.** The APK is downloaded to `cache/updates/`, checked (same package, higher `versionCode`, same signing key) and handed to `PackageInstaller` with `USER_ACTION_NOT_REQUIRED`. `InstallResultReceiver` gets the outcome.
- **Automatic updates.** Each app has its own switch, on by default. Whenever a check finds something to install automatically (the daily run, **Check now**, a server's announcement, or on start), `installDue()` starts `UpdateWorker` right away, which installs Rockbox first and its plugins after, whether or not Rockbox is on screen. When Rockbox updates itself the process ends, so the plugins install on the next start, which runs `installDue()` again. A downloaded plugin whose `rockbox.sdk.*` meta-data asks for a newer SDK than the running Rockbox isn't installed; it shows "Update Rockbox first" and is retried after Rockbox updates. Before Rockbox updates itself it pauses playback and remembers that; `SelfUpdatedReceiver` resumes it in the new version (if "Restore queue on start" is on).
- **When Android wants a tap.** Android installs silently only when Rockbox updates itself or an app it installed, on Android 12 and newer. Otherwise Android asks. In the foreground Rockbox opens the prompt right away, inside its own screen, and shows "Confirm the update in Android's window". When you come back from the prompt it shows "Installing…" until Android reports the result; a cancelled prompt comes back as "cancelled" with the Update button. If Rockbox is reopened while the prompt was still waiting (from the launcher or a notification), it shows the prompt again. **Continue** appears only if Android is still waiting 45 seconds after you came back. In a background run it drops that attempt and posts one "Update ready to install" notification that opens **Settings → Updates**; the app then shows on Home as needing you.
- **After a self-update.** `SelfUpdatedReceiver` (`MY_PACKAGE_REPLACED`) runs in the new version. If you started the update in the app, it opens Rockbox again with a "Rockbox was updated" message; on Android 11 and older Android blocks that, so it posts a pop-up notification instead ("App updated" channel) that opens the new version. After an automatic update in the background it only posts the notification.
- **When a server says there's a release.** Plugins can call the host service `rockbox.updates.check/1` ([contract](contracts/rockbox.md)) to run the check right away. Quarry calls it once per new version, when its server sends a `client_update` event or reports a newer release at `GET /v1/client-update` on sign-in. Rockbox still checks GitHub itself, so a server can only make it look sooner.

## Storage

| What | Where |
|---|---|
| Connections | `files/connections.json`, owned by Rockbox |
| A connection's secrets | the owning plugin's encrypted store, under `connection.<id>` |
| Plugin settings | `shared_prefs/settings.<id>.xml` |
| Plugin secrets | `shared_prefs/secrets.<id>.xml`, encrypted with the Keystore key `plugin.<id>` |
| Plugin files | `files/plugins/<id>/` and `cache/plugins/<id>/` |
| Room database | `music.db` (v2): plays, downloads, keep rules, local playlists and likes, pending play deliveries |
| Queue | `files/queue.json` |
| Updates | `shared_prefs/updates.xml` (switches, versions found, last check) and `cache/updates/` while downloading |

## Upgrading from the old app

On the first start after the upgrade, before anything else opens the data:

1. **Backup.** `LegacyData.backupBeforeOpen` copies the v1 database, the DataStore files, the queue files and the shared preferences to `files/backup-v1/`.
2. **Database.** `Migration1To2` converts the old tables: plays and downloads are re-keyed to the new track ids, and smart-download rules become keep rules.
3. **Profiles.** `LegacyData.migrate` turns each old profile into a Navidrome connection with the same id. A profile with Quarry also gets a linked Quarry connection. The saved queue is converted, and the old WorkManager jobs are cancelled.

Downloaded files and saved lyrics stay where they were.

## Tests

```sh
./gradlew testDebugUnitTest
./gradlew :app:lintDebug
```

The unit tests cover:

- the loader's rules (shared and refused classes, versions);
- item ids;
- the data migration and queue conversion;
- the lyrics chain;
- Navidrome mapping and auth;
- the recommender;
- the Quarry API code.
