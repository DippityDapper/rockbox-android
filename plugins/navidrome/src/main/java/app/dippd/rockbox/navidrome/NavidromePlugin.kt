package app.dippd.rockbox.navidrome

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.Composable
import app.dippd.rockbox.navidrome.api.Song
import app.dippd.rockbox.navidrome.api.SubsonicException
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.ConnectionDraft
import app.dippd.rockbox.sdk.ConnectionType
import app.dippd.rockbox.sdk.HostUi
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.LyricLine
import app.dippd.rockbox.sdk.Lyrics
import app.dippd.rockbox.sdk.LyricsProvider
import app.dippd.rockbox.sdk.Notice
import app.dippd.rockbox.sdk.NoticeAction
import app.dippd.rockbox.sdk.Placement
import app.dippd.rockbox.sdk.PlayInfo
import app.dippd.rockbox.sdk.PlayListener
import app.dippd.rockbox.sdk.Plugin
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.PluginInfo
import app.dippd.rockbox.sdk.RadioProvider
import app.dippd.rockbox.sdk.Registry
import app.dippd.rockbox.sdk.SetupScope
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.friendlyMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException

class NavidromePlugin : Plugin {
    override val info = PluginInfo(
        id = "navidrome",
        name = "Navidrome",
        summary = "Stream and download from your Navidrome or Subsonic server.",
        version = "1.0",
        usesNetwork = true,
    )

    private lateinit var ctx: PluginContext
    private lateinit var source: NavidromeSource

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        this.ctx = ctx
        source = NavidromeSource(ctx)
        registry.source(source)
        registry.connectionType(SetupType())
        registry.lyrics(ServerLyrics())
        registry.radio(Radio())
        registry.playListener(Scrobbler())
        registry.service("navidrome.connect/1") { connect(it) }
        registry.service("navidrome.updateCredentials/1") { updateCredentials(it) }
        registry.slot(
            Slot.Action(
                id = "share-link",
                label = "Share link",
                icon = Icons.Default.Share,
                placements = setOf(Placement.SONG_MENU, Placement.ALBUM_MENU, Placement.PLAYLIST_MENU),
                appliesTo = { it.id.source == SOURCE },
            ) { scope, items -> share(scope.ui, items.map { it.id }, items.firstOrNull()?.title.orEmpty()) },
        )
        registry.slot(Slot.HomeSection(id = "listening-now", title = "Listening now", order = 10) { scope -> ListeningNow(ctx, source, scope) })
        registry.notices(historyNotices())
        ctx.scope.launch {
            for (c in ctx.connections.all.value.filter { it.type == SOURCE }) {
                try {
                    source.checkIds(c.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    continue
                }
            }
        }
    }

    private val keptAlive = HashSet<String>()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun historyNotices(): Flow<List<Notice>> =
        combine(ctx.connections.all, source.historyChanged) { all, _ -> all.filter { it.type == SOURCE } }
            .mapLatest { list -> list.mapNotNull { c -> historyNotice(c) } }

    private suspend fun historyNotice(c: Connection): Notice? = try {
        if (source.hasHistorySession(c.id)) {
            if (keptAlive.add(c.id)) source.keepHistorySession(c.id)
            null
        } else if (source.historyAvailable(c.id) == true) {
            Notice(
                id = "history-${c.id}",
                text = "Sign in to ${c.name} again to count plays from your other players in Listening stats.",
                action = NoticeAction.SignIn(c.id, "Sign in"),
            )
        } else {
            null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun share(ui: HostUi, ids: List<ItemId>, title: String) {
        val connection = ids.firstOrNull()?.connection ?: return
        val share = try {
            source.createShare(connection, ids.map { it.key }, title)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ui.showMessage(shareFailure(e))
            return
        }
        if (share == null) {
            ui.showMessage(SHARING_OFF)
            return
        }
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, share.url)
        ctx.android.startActivity(Intent.createChooser(intent, "Share link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private suspend fun connect(request: JsonObject): JsonObject {
        val url = request["url"]!!.jsonPrimitive.content
        val username = request["username"]!!.jsonPrimitive.content
        val host = url.substringAfter("://").trimEnd('/')
        val existing = request["id"]?.jsonPrimitive?.content
        val subsonicUser = request["subsonicUsername"]?.jsonPrimitive?.content ?: username
        val kept = existing?.let { ctx.connections.secrets(it) }
            ?.takeIf { it["username"].equals(subsonicUser, ignoreCase = true) }
            ?.filterKeys { it == NavidromeSource.SESSION || it == NavidromeSource.SESSION_AT }
            .orEmpty()
        val connection = ctx.connections.save(
            "navidrome",
            ConnectionDraft(
                name = request["name"]?.jsonPrimitive?.content ?: host,
                config = config(url, username),
                secrets = mapOf(
                    "username" to subsonicUser,
                    "salt" to request["salt"]!!.jsonPrimitive.content,
                    "token" to request["token"]!!.jsonPrimitive.content,
                    NavidromeSource.signedInNow(),
                ) + kept,
                id = existing,
            ),
        )
        source.forget(connection.id)
        return JsonObject(mapOf("id" to JsonPrimitive(connection.id)))
    }

    private suspend fun updateCredentials(request: JsonObject): JsonObject? {
        val id = request["id"]?.jsonPrimitive?.content ?: return null
        val current = ctx.connections.secrets(id)
        ctx.connections.setSecrets(
            id,
            current + listOfNotNull(
                request["username"]?.jsonPrimitive?.content?.let { "username" to it },
                request["salt"]?.jsonPrimitive?.content?.let { "salt" to it },
                request["token"]?.jsonPrimitive?.content?.let { "token" to it },
            ).toMap(),
        )
        source.forget(id)
        return JsonObject(emptyMap())
    }

    private inner class SetupType : ConnectionType {
        override val id = "navidrome"
        override val label = "Navidrome or Subsonic server"
        override val summary = "Stream and download from your own music server."
        override val icon = Icons.Default.Dns

        @Composable
        override fun Setup(scope: SetupScope) = NavidromeSetup(ctx, scope) {
            source.forget(it)
            source.historyChanged.update { n -> n + 1 }
        }

        override suspend fun onRemoved(connection: Connection) {
            source.removed(connection.id)
            ctx.connections.setSecrets(connection.id, emptyMap())
        }
    }

    private inner class ServerLyrics : LyricsProvider {
        override val id = "navidrome-lyrics"
        override val label = "your server"
        override val priority = 10
        override fun accepts(track: Track) = track.id.source == SOURCE

        override suspend fun lyrics(track: Track): Lyrics? {
            val client = try {
                source.client(track.id.connection)
            } catch (e: Exception) {
                throw IOException(e.message, e)
            }
            val found = client.repo.lyrics(track.toSong()) ?: return null
            return Lyrics(found.lang, found.synced, found.line.map { LyricLine(it.start, it.value) }, found.offset)
        }
    }

    private inner class Radio : RadioProvider {
        override val id = "navidrome-radio"
        override fun accepts(seed: ItemId) = seed.source == SOURCE && (seed.kind == Kind.TRACK || seed.kind == Kind.ARTIST)

        override suspend fun radio(seed: ItemId, limit: Int): List<Track> {
            val repo = source.client(seed.connection).repo
            val discovery = Discovery(repo)
            val songs: List<Song> = when (seed.kind) {
                Kind.TRACK -> discovery.songRadio(repo.song(seed.key), limit)
                Kind.ARTIST -> {
                    val artist = repo.artist(seed.key)
                    discovery.artistRadio(artist.id, artist.name, limit)
                }
                else -> emptyList()
            }
            return songs.map { it.toTrack(seed.connection) }
        }
    }

    private inner class Scrobbler : PlayListener {
        override val id = "navidrome.scrobble"
        override val label = "Send plays to Navidrome"

        override suspend fun onStarted(play: PlayInfo) {
            if (play.track.id.source != SOURCE) return
            source.client(play.track.id.connection).repo.scrobble(play.track.id.key, submission = false)
        }

        override suspend fun onCounted(play: PlayInfo): Boolean {
            if (play.track.id.source != SOURCE) return true
            return try {
                source.client(play.track.id.connection).repo.scrobble(play.track.id.key, submission = true, timeMs = play.startedAt)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                !retryPlayLater(e)
            }
        }
    }

    companion object {
        private const val SHARING_OFF = "Couldn't make a link. Turn on sharing in Navidrome."

        internal fun shareFailure(e: Throwable): String = when (e) {
            is SubsonicException -> SHARING_OFF
            else -> e.friendlyMessage()
        }

        internal fun retryPlayLater(e: Throwable): Boolean = when (e) {
            is IOException -> true
            is SerializationException -> true
            is HttpException -> e.code() >= 500 || e.code() == 408 || e.code() == 429
            else -> false
        }

        fun config(url: String, username: String): JsonObject {
            val host = url.substringAfter("://").trimEnd('/')
            return JsonObject(mapOf("url" to JsonPrimitive(url), "username" to JsonPrimitive(username), "summary" to JsonPrimitive("$username · $host")))
        }
    }
}

fun Collection.isStarred(): Boolean = (extras["starred"] as? JsonPrimitive)?.content == "true"
