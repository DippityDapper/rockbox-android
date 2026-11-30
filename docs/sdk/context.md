# Plugins and their context

## Plugin and PluginBundle

```kotlin
interface Plugin {
    val info: PluginInfo
    fun onCreate(ctx: PluginContext, registry: Registry)
    fun onDestroy() {}
}

interface PluginBundle {
    fun plugins(): List<Plugin>
}
```

The class named by `rockbox.entry` implements one of the two and has a public no-argument constructor. A bundle lets one app ship several plugins that people can turn on and off separately.

- `onCreate` is called on the main thread after the plugin is trusted and enabled. Register your contributions through `registry` there.
- `onDestroy` is called when the plugin is turned off, updated, removed, or when Rockbox enters safe mode. Rockbox then drops everything the plugin registered and cancels `ctx.scope`.

## PluginInfo

```kotlin
data class PluginInfo(
    val id: String,
    val name: String,
    val summary: String,
    val version: String = "",
    val requires: Set<String> = emptySet(),
    val usesNetwork: Boolean = false,
    val outsideServices: List<String> = emptyList(),
)
```

| Field | Meaning |
|---|---|
| `id` | Unique and stable. Storage is keyed by it, and other plugins refer to it in `requires`. Use lowercase letters, digits and dashes. |
| `name`, `summary` | Shown on the Plugins screen and in the Trust dialog. |
| `version` | Shown on the Plugins screen for built-in plugins. For a plugin APK the screen shows the APK's `versionName`, the same version Settings › Updates compares. |
| `requires` | Plugin ids that must be loaded and on first. Otherwise this plugin waits and shows "Needs another plugin". |
| `usesNetwork` | Shown in the Trust dialog. |
| `outsideServices` | Names of services outside the person's own servers that the plugin contacts, for example `"LRCLIB"`. Shown on the Plugins screen. |

## PluginContext

| Member | What it is |
|---|---|
| `pluginId` | your `info.id` |
| `scope` | a coroutine scope on the main thread, cancelled on unload. Uncaught exceptions are reported, not fatal. |
| `android` | an Android `Context` whose resources and assets are your APK's |
| `filesDir`, `cacheDir` | private folders for this plugin (`files/plugins/<id>`, `cache/plugins/<id>`) |
| `ui` | `HostUi`: messages, navigation, notifications |
| `player` | `PlayerControl`: what's playing, and playing things |
| `settings` | `PluginSettings`: small plain values |
| `secrets` | `SecretStore`: small encrypted values |
| `connections` | `Connections`: the person's saved accounts |
| `library` | `HostLibrary`: browse and search the active library through Rockbox |
| `history` | `History`: plays recorded on this phone |
| `offline` | `OfflineAccess`: downloaded songs, and starting or removing downloads |
| `network` | `NetworkState`: online, offline mode, reachability |
| `services` | `Services`: named calls into other plugins |

### HostUi

```kotlin
interface HostUi {
    val appVisible: Boolean get() = true
    fun showMessage(text: String)
    fun open(screen: String, args: JsonObject = JsonObject(emptyMap()))
    fun openItem(id: ItemId) {}
    fun openPlugin(pluginId: String, screen: String, args: JsonObject = JsonObject(emptyMap())) {}
    fun notify(key: String, title: String, text: String, progress: Int? = null) {}
    fun cancelNotification(key: String) {}
}
```

- `appVisible` is true while a Rockbox screen is on screen. Use it to notify only when the person isn't looking at Rockbox.
- `showMessage` shows a snackbar.
- `open` navigates to one of your own `Slot.Screen`s by id. The screen receives `args`.
- `openItem` opens Rockbox's page for an album, artist, playlist or other collection.
- `openPlugin` opens another plugin's screen.
- `notify` shows or updates a notification in a channel named after your plugin. `key` identifies it, and `progress` (0 to 100) shows a progress bar.

### PlayerControl

```kotlin
interface PlayerControl {
    val nowPlaying: StateFlow<Track?>
    val isPlaying: StateFlow<Boolean>
    fun positionMs(): Long
    fun play(tracks: List<Track>, startIndex: Int = 0)
    fun playNext(tracks: List<Track>)
    fun addToQueue(tracks: List<Track>)
    fun pause() {}
    fun resume() {}
    fun seekTo(positionMs: Long) {}
    fun playStream(request: StreamRequest.Http, title: String, subtitle: String, artworkUrl: String? = null) {}
    fun playPreview(request: StreamRequest.Http, preview: PreviewInfo)
    fun previewDownloaded(key: String, track: ItemId) {}
}

data class PreviewInfo(
    val key: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String? = null,
    val download: ScreenLink? = null,
)

data class ScreenLink(val pluginId: String, val screen: String, val args: JsonObject = JsonObject(emptyMap()))
```

Tracks you play must belong to a source Rockbox knows: phone music, or a source that some plugin registered. Rockbox asks that source for the stream when the track plays. `playStream` plays a one-off stream that isn't in any library, such as a preview.

- `playPreview` plays a preview the same way and labels it **Preview** in the player. `key` names the song (for example its web address). With `download` set, the mini player and the full player show a Download button that opens that plugin screen.
- Call `previewDownloaded(key, track)` when that song has been downloaded into a library (`track` is its id there, such as a Navidrome song or a song on the phone). If the preview is still in the player, Rockbox swaps in the downloaded song at the same spot and keeps playing. Otherwise nothing happens.
- Added in SDK 1.4.

### Settings and secrets

```kotlin
interface PluginSettings {
    fun string(key: String): String?
    fun putString(key: String, value: String?)
    fun boolean(key: String, default: Boolean = false): Boolean
    fun putBoolean(key: String, value: Boolean)
    val changes: Flow<String>
}

interface SecretStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}
```

- Settings are plain shared preferences, private to your plugin. `changes` emits the key of each change.
- Secrets are encrypted with an Android Keystore key that only your plugin's store uses. Put tokens and keys here, never passwords. Sign in once, keep a token, and drop the password.
- Store JSON as a string if you need structure.

### HostLibrary

```kotlin
interface HostLibrary {
    val activeConnection: StateFlow<Connection?>
    suspend fun browse(id: ItemId, page: Page = Page()): PageOf<Item>
    suspend fun item(id: ItemId): Item?
    suspend fun search(query: String, page: Page = Page()): PageOf<Item>
    suspend fun tracks(id: ItemId, limit: Int = 500): List<Track>
    suspend fun snapshot(): List<Track>
    fun changed(id: ItemId)
    suspend fun rekey(connection: String, key: (Kind?, String) -> String)
}
```

These calls go through Rockbox to whichever source owns the id, so a plugin can work with libraries it doesn't own:

- `search` searches the active connection.
- `tracks` expands an album, playlist or other collection into its songs.
- `snapshot` returns the active source's `statsSnapshot` (every track with play counts, likes and ratings), cached by Rockbox. The Mixes plugin builds its recommendations from it.
- Call `changed(id)` after you change a collection. Open screens reload, and keep-downloaded rules check again.
- Call `rekey(connection, key)` once when the server behind a connection changes its ids. Rockbox runs `key(kind, oldKey)` over every id it saved for that connection (song, album, artist and playlist ids, and artwork keys, where `kind` is `null`): downloads, keep-downloaded rules, the play log, likes, its own playlists, saved playlist views, the saved queue and saved lyrics. Return the key unchanged for anything that didn't change. Added in SDK 1.3.

### History

```kotlin
interface History {
    suspend fun recent(limit: Int = 100): List<PlayRecord>
    suspend fun topTracks(sinceMs: Long = 0, limit: Int = 50): List<Pair<Track, Int>>
    suspend fun listening(): List<Track>? = null
}
```

- `recent` and `topTracks` cover plays recorded on this phone, newest first. `PlayRecord.counted` says whether the play lasted long enough to count.
- `listening()` is the person's combined listening history: every song from the sources they chose under **Settings → Listening history**, with `stats` holding the combined play count, last played time, like and rating. Use it for anything that learns someone's taste.

**What `listening()` combines:**
- each connected server whose source reports `Capability.STATS` (Rockbox calls its `statsSnapshot`);
- the plays and likes recorded on this phone, plus the music stored on it.

**Counting:** while Rockbox sends plays to the server, a song's plays are the larger of the server's count and the phone's count, so a play isn't counted twice. When sending is off, the two counts are added.

**What it returns:**
- an empty list when the person switched every source off; respect that, and don't fall back to something else;
- `null` from a Rockbox that doesn't offer it, where you may fall back to `topTracks`.

A server plugin gets its listening stats into this by reporting `Capability.STATS` and implementing `statsSnapshot` (see [sources](sources.md)).

### OfflineAccess

```kotlin
interface OfflineAccess {
    val downloaded: StateFlow<Set<String>>
    fun isDownloaded(id: ItemId): Boolean
    suspend fun download(tracks: List<Track>)
    suspend fun remove(ids: List<ItemId>)
}
```

`downloaded` holds item ids as strings. Downloads use the person's quality and Wi-Fi settings, and need a source that answers `download()`.

### NetworkState

```kotlin
interface NetworkState {
    val online: StateFlow<Boolean>
    val offlineMode: StateFlow<Boolean>
    fun reachable(connection: String): StateFlow<Boolean>
}
```

`online` is false when there is no network or the active server can't be reached. `offlineMode` is the person's switch. Don't make network calls while `offlineMode` is on.

### HTTP

Add `compileOnly("app.dippd.rockbox:sdk-okhttp:<version>")` and use `ctx.okHttp`. It returns Rockbox's shared `OkHttpClient`, so your requests reuse its connection pool and respect its timeouts. Build your own client from it with `ctx.okHttp.newBuilder()` if you need interceptors.
