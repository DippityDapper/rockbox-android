# Extensions

Everything here is registered in `onCreate` through `Registry`. Rockbox calls these from coroutines, under `guarded()` with a time limit. Exceptions are caught and reported, and never crash Rockbox.

## Lyrics

```kotlin
interface LyricsProvider {
    val id: String
    val label: String
    val priority: Int get() = 100
    fun accepts(track: Track): Boolean = true
    suspend fun lyrics(track: Track): Lyrics?
}
```

Rockbox asks for lyrics in this order:

1. lyrics saved with a download;
2. for phone music, lyrics in the song file's tags;
3. providers by `priority`, lowest first. The first non-empty answer wins.

Navidrome's server lyrics use priority 10, and Quarry's LRCLIB lookup uses 50.

- Return `null` when you have nothing.
- Throw `IOException` when the network failed. Rockbox then tries again later instead of remembering "no lyrics".
- `Lrc.parse(text)` turns LRC text (`[mm:ss.xx] line`) into `Lyrics`, with synced lines when timestamps are present.

When a song is downloaded, Rockbox saves the lyrics it found next to it, so they work offline.

## Plays (scrobbling)

```kotlin
interface PlayListener {
    val id: String
    val label: String
    suspend fun onStarted(play: PlayInfo) {}
    suspend fun onCounted(play: PlayInfo): Boolean = true
}
```

- `onStarted` is called when a song starts. Use it for "now playing".
- `onCounted` is called once the song has played long enough to count: half its length or four minutes, whichever is shorter, and at least 30 seconds. It has 15 seconds to answer.
- Return `false`, or throw, if it failed for now (network or server error). Rockbox keeps the play and retries it later, even after a restart, up to 10 times. Return `true` when it can never succeed (song or connection gone, signed out), so it's dropped.

## Mixes and radio

```kotlin
interface MixProvider {
    val id: String
    val label: String
    suspend fun mixes(request: MixRequest): List<Mix>
}

interface RadioProvider {
    val id: String
    fun accepts(seed: ItemId): Boolean
    suspend fun radio(seed: ItemId, limit: Int = 50): List<Track>
}
```

- **Mixes.** Your mixes appear under **Mixes** in Android Auto. Show them in the app with your own `HomeSection` too; the Mixes plugin does both. `MixRequest.connection` is the active connection.
- **Radio.** The first provider that accepts a seed (a song, album or artist) gets the "Start radio" menu entry. Return tracks Rockbox can play, from your source or another.

## Search providers and acquirers

```kotlin
interface SearchProvider {
    val id: String
    val label: String
    suspend fun search(query: String, page: Page = Page()): PageOf<SearchHit>
}

interface Acquirer {
    val id: String
    val label: String
    fun accepts(target: AcquireTarget): Boolean
    suspend fun acquire(target: AcquireTarget, ui: HostUi)
}

sealed interface AcquireTarget {
    data class Hit(val hit: SearchHit) : AcquireTarget
    data class Link(val url: String, val text: String = url) : AcquireTarget
}
```

These two work together without knowing each other:

- **A search provider** finds songs somewhere outside the person's library. Rockbox gives it a tab on the Search screen, labelled `label`, and draws the results.
- **An acquirer** is a way to get a song: download it to a server, save it to the phone, add it to a wishlist. When someone taps a result, Rockbox lists every acquirer that accepts it, from any plugin, plus "Open link" when the hit has a `url`.

So a plugin that only searches a new site works at once with Quarry's downloader, and a new downloader works with every search provider.

A `SearchHit` carries:

- `title`, `subtitle`, `artworkUrl`, `durationMs` and `badge`;
- `url`, the page or file it came from;
- `extras`, for anything an acquirer might need.

Search providers are hidden while Rockbox is offline. If you need a richer results screen (previews, filters), register a `Slot.Tab` in `TabArea.SEARCH` instead.

## Sharing to Rockbox

```kotlin
interface ShareHandler {
    val id: String
    val label: String
    fun accepts(text: String): Boolean
    suspend fun handle(text: String, ui: HostUi)
}
```

Rockbox appears in Android's share sheet for text and links. When something is shared, it asks every handler whether it `accepts` the text.

- If one handler accepts, it handles the text.
- If several accept, the person chooses.

Keep `accepts` fast; a regex check is enough.

## Sync

```kotlin
interface SyncTask {
    val id: String
    val label: String
    val summary: String get() = ""
    val schedule: Schedule? get() = null
    suspend fun run(ctx: TaskContext): TaskResult
}

data class Schedule(val everyMinutes: Long, val needsUnmetered: Boolean = false)
data class TaskResult(val ok: Boolean, val message: String? = null)
```

Each task gets a row on **Settings → Sync**. The row shows `label`, your plugin's name, `summary`, when the task last ran and the last result's `message`. It has its own **Sync now** button, and **Sync all** runs all tasks.

- Call `ctx.progress("…")` to update the row while the task runs.
- With a `schedule`, Rockbox also runs the task in the background: at least every 15 minutes, and only on Wi-Fi if `needsUnmetered`.
- Background runs happen through Rockbox's own worker, even when no screen is open. Your plugin is loaded first.
- Return `TaskResult(ok = false, message = "…")` to show a problem.
- A task that throws, or runs longer than 10 minutes, is marked "Didn't finish", and the error is shown as a message.

## Services: calls between plugins

```kotlin
registry.service("myplugin.thing/1") { request: JsonObject -> buildJsonObject { } }
val answer: JsonObject? = ctx.services.call("myplugin.thing/1", request)
val available = ctx.services.has("myplugin.thing/1")
```

Plugins never link to each other's classes, because each has its own class loader. Instead, one registers a named service that takes and returns JSON, and others call it.

- Name services `<plugin>.<action>/<version>`.
- Never change what a version takes or returns. Register a new version next to the old one instead.
- Document your services in your plugin's README so others can use them.
- `call` returns `null` if no plugin provides the service or the call failed.

The services that ship with Rockbox are listed in [contracts](../contracts/navidrome.md).

## Notices on Home

```kotlin
registry.notices(signedIn.map { ok ->
    if (ok) emptyList()
    else listOf(Notice("expired", "Quarry sign-in expired.", NoticeAction.SignIn(connectionId, "Sign in again"), urgent = true))
})
```

A notice is a short card at the top of Home for something the person needs to do. Use it only for things that stop your plugin from working, and drop the notice as soon as the problem is gone.

- `text`: one short sentence. Cards show at most three lines.
- `action`: `NoticeAction.SignIn(connectionId)` opens that connection's sign-in screen. `NoticeAction.Open(screen, label)` opens one of your screens.
- `urgent = true` gives the card the error color. Cards that aren't urgent also get **Not now**, which hides that notice for good.
- Rockbox adds its own notices too: a plugin that's on but not signed in, a sign-in the server rejected (see `SignInRequiredException` in [sources](sources.md)), a server whose plugin is off, and plugins that crashed or need an update.
- Added in SDK 1.1.
