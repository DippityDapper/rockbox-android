# Items, sources and connections

## Items

```kotlin
sealed interface Item { val id: ItemId; val title: String; val artwork: Artwork? }
data class Track(...) : Item
data class Collection(...) : Item
```

**Track** fields:

- `title`, `artists` (a list of `Ref`), `album` (a `Ref`) and `albumArtist`;
- `durationMs`, `trackNo`, `discNo`, `year` and `genres`;
- `artwork`, `replayGain` and `format` (suffix, MIME type, bitrate, size);
- `stats`: plays, last played, liked, rating, added;
- `extras`: a JSON object for anything else your plugin wants to carry along.

**Collection** is an album, artist, playlist, genre or folder. Besides the common fields it has `subtitle`, `count`, `year`, `owner`, `durationMs` and `readOnly` (the person can't edit it), plus `extras`.

Items are `@Serializable`. Rockbox stores them in history, downloads and the queue, so keep them small and put only data in `extras`.

### ItemId

```kotlin
data class ItemId(val kind: Kind, val source: String, val connection: String, val key: String)
```

Written as `kind:source:connection:key`, for example `al:navidrome:4d86…:a1b2`.

| Part | Meaning |
|---|---|
| `kind` | `t` track, `al` album, `ar` artist, `pl` playlist, `g` genre, `f` folder |
| `source` | the `LibrarySource.id` that owns it |
| `connection` | the connection id it belongs to |
| `key` | your own id; it may contain `:` |

Use `ItemId.parse(text)` and `toString()` to convert. Ids must be stable. History, downloads and keep rules refer to them long after you created them.

### Artwork and Ref

`Artwork(source, connection, key)` names a picture that your source can fetch. Rockbox asks `LibrarySource.artwork(art, sizePx)` when it needs the image and caches the result. It also saves covers next to downloads.

`Ref(id, name)` links to another item (an artist or album) by id, with its display name.

## LibrarySource

A source provides music for one kind of connection. Its `id` must equal the `ConnectionType.id` of its connections. That is how Rockbox finds the source for the active connection.

```kotlin
interface LibrarySource {
    val id: String
    val name: String
    fun capabilities(connection: String): Set<Capability>
    suspend fun ping(connection: String): Boolean = true
    suspend fun roots(connection: String): List<Collection>
    suspend fun home(connection: String): List<Shelf> = emptyList()
    suspend fun browse(id: ItemId, page: Page = Page()): PageOf<Item>
    suspend fun item(id: ItemId): Item?
    suspend fun search(connection: String, query: String, page: Page = Page()): PageOf<Item>
    suspend fun stream(id: ItemId, context: StreamContext): StreamRequest
    suspend fun download(id: ItemId, quality: Quality): StreamRequest
    suspend fun artwork(art: Artwork, sizePx: Int): StreamRequest?
    suspend fun setLiked(id: ItemId, liked: Boolean) {}
    suspend fun rate(id: ItemId, stars: Int) {}
    suspend fun createPlaylist(connection: String, name: String, tracks: List<ItemId>): Collection? = null
    suspend fun editPlaylist(id: ItemId, edit: PlaylistEdit) {}
    suspend fun deletePlaylist(id: ItemId) {}
    suspend fun statsSnapshot(connection: String): List<Track> = emptyList()
    suspend fun playHistory(connection: String, fromMs: Long, toMs: Long): PlayHistory = PlayHistory.Unsupported
    fun currentKey(connection: String, kind: Kind?, key: String): String = key
}
```

Every member except `id`, `name` and `capabilities` is called through `guarded()` with a time limit. Throw an exception with a readable message when something fails; Rockbox shows the message. Throw `NotFoundException` when an item no longer exists. A keep-downloaded rule for a collection that throws it is dropped, instead of being retried forever. Throw `SignInRequiredException(connectionId)` when the server rejects the saved sign-in or there is none; see below.

### Capabilities

| Capability | Rockbox then offers |
|---|---|
| `BROWSE` | Library tabs from `roots()`, collection pages from `browse()` |
| `SEARCH` | results on the Search screen and in Android Auto voice search |
| `STREAM` | playing songs |
| `DOWNLOAD` | download buttons and keep-downloaded rules |
| `LIKE` | the heart. Without it, likes are kept on the phone. |
| `RATE` | star ratings in the song menu |
| `PLAYLISTS` | adding to, editing, creating and deleting playlists on the source |
| `STATS` | `statsSnapshot()` returns every track with its plays, likes and ratings; it then counts toward the person's listening history (Settings → Listening history) |
| `LYRICS` | informational; register a `LyricsProvider` to actually provide lyrics |

### Roots and Home

`roots()` returns the collections that become Library tabs. Use the `Folders` constants as keys for the well-known ones:

```kotlin
override suspend fun roots(connection: String) = listOf(
    Collection(ItemId(Kind.FOLDER, id, connection, Folders.PLAYLISTS), "Playlists"),
    Collection(ItemId(Kind.FOLDER, id, connection, Folders.ALBUMS), "Albums"),
    Collection(ItemId(Kind.FOLDER, id, connection, Folders.LIKED), "Liked songs"),
)
```

Rockbox handles some keys specially:

- `PLAYLISTS` gets Rockbox's playlist tab, merged with playlists kept on the phone.
- `LIKED` and `RECENT` are shown on Home and in the Library header rather than as tabs.

`home()` returns shelves for Home. A shelf's `more` id opens a collection page.

### Browsing and paging

`browse(id, page)` returns the children of a collection: tracks for albums and playlists, collections for artists, folders and genres.

- Pages use `offset` and `size`. Set `hasMore` when there is more to load.
- `item(id)` returns one item and can return `null` if it's gone.

### Streams

```kotlin
sealed interface StreamRequest {
    data class Http(val url: String, val headers: Map<String, String> = emptyMap(), val cacheKey: String? = null)
    data class Local(val uri: String)
}
data class StreamContext(val metered: Boolean, val quality: Quality)
data class Quality(val maxKbps: Int = 0, val format: String? = null)
```

`stream()` is called each time a song starts, unless the song is downloaded.

- `quality` comes from the person's Wi-Fi and mobile settings. `maxKbps = 0` means the original file.
- Give Rockbox a `cacheKey` that stays the same for the same audio at the same quality. Rockbox's on-disk stream cache uses it, so replays don't download again.
- Prefer short-lived signed URLs or headers over putting long-lived secrets in URLs.

`download()` defaults to `stream()` with the given quality. Override it when downloads should use a different endpoint.

`artwork()` returns a request for the image at roughly `sizePx` pixels, or `null` if there is none.

### Playlists

`editPlaylist` receives one of the following edits:

- `Add(tracks)`
- `Remove(positions)`
- `Replace(tracks)`
- `Rename(name, comment, public)`

After a change, call `ctx.library.changed(playlistId)` so open screens and keep rules update.

### When a server changes its ids

Some servers change their ids in an update; Navidrome 0.64 re-encoded most song, playlist and user ids. When that happens:

- Call `HostLibrary.rekey()` once with the mapping, so everything Rockbox saved for the connection moves to the new ids (see [context](context.md)).
- Override `currentKey(connection, kind, key)` to return the new form of any key. Rockbox runs it on songs before it saves a play, a download, a like or a playlist entry, and on the saved queue when it restores it, so an old id still sitting in memory never gets saved again.
- Accept old ids in your own calls as well. The Navidrome plugin upgrades every id it sends to a Navidrome 0.64 or newer server, so anything that still holds an old id keeps working.
- Added in SDK 1.3.

### Play history

`playHistory(connection, fromMs, toMs)` returns every play the server recorded in that time range, from any player, as `PlayHistory.Plays`: one `PlayRecord` per play, with the track and when it was played. Listening stats use it for plays, top lists and charts by date.

- Return `PlayHistory.NeedsSignIn` when the server keeps a history but the saved sign-in can't read it. The stats screen then shows a card that opens your `Setup` for that connection.
- Return `PlayHistory.Unsupported` (the default) when the server only keeps totals. Stats fall back to the phone's own plays for that source.
- While **Send plays to your server** is on, Rockbox drops its own plays of that connection's songs from the dated stats, since the server already has them.
- The Navidrome plugin reads Navidrome's `/api/scrobble` (Navidrome 0.64 and newer serve one row per play). That API needs Navidrome's own session token, which the plugin gets at sign-in, renews while in use and keeps with the connection's secrets.
- Added in SDK 1.2.

## Connections

A connection is a saved account or server. Rockbox owns the list in `connections.json`. Plugins own the details.

```kotlin
data class Connection(val id: String, val type: String, val pluginId: String, val name: String, val config: JsonObject, val linkedTo: String? = null)
```

- **`config`** holds plain settings, such as the server URL and username. Put a `"summary"` string in it, and Rockbox shows it under the name.
- **Secrets** (tokens, salts) go in `ctx.connections.setSecrets(id, map)`, encrypted in your plugin's store. Never put passwords anywhere. Exchange them for a token during sign-in.
- **`linkedTo`** ties a connection to another one. Quarry's connection is linked to the Navidrome connection it was set up with.

### ConnectionType

```kotlin
interface ConnectionType {
    val id: String
    val label: String
    val summary: String
    val icon: ImageVector
    @Composable fun Setup(scope: SetupScope)
    suspend fun onRemoved(connection: Connection) {}
}

interface SetupScope {
    val ui: HostUi
    val existing: Connection?
    suspend fun save(draft: ConnectionDraft): Connection
    fun done()
    fun cancel()
}
```

The type appears under **Settings › Servers › Add a server**. `Setup` is your sign-in screen, drawn full screen. When editing an existing connection, `existing` holds it.

Collect what you need, check it against the server, then save:

```kotlin
val connection = scope.save(ConnectionDraft(name = host, config = config, secrets = mapOf("token" to token)))
scope.done()
```

`onRemoved` is called after the person removes a connection. Clean up its secrets and caches there.

### When the server rejects the sign-in

Throw `SignInRequiredException(connectionId)` from a source call (`home`, `browse`, `search`, ...) when the server says the password or token is no longer valid. Rockbox then shows a "sign in again" notice on Home that opens your `Setup` for that connection, instead of an empty screen. It's an `IllegalStateException`, so older hosts treat it as an ordinary error. Added in SDK 1.1.

### Connections API

`ctx.connections` lets you list connections, watch the active one, save, update, remove and activate them, and read and write a connection's secrets. Only the plugin that owns a connection can read its secrets.
