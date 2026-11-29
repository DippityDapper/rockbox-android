package app.dippd.rockbox.hello

import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.PageOf
import app.dippd.rockbox.sdk.Placement
import app.dippd.rockbox.sdk.Plugin
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.PluginInfo
import app.dippd.rockbox.sdk.Registry
import app.dippd.rockbox.sdk.SearchHit
import app.dippd.rockbox.sdk.SearchProvider
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.vector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

class HelloPlugin : Plugin {
    override val info = PluginInfo(
        id = "hello",
        name = "Hello",
        summary = "Test plugin: a tab, a Home section, a song action and a search provider.",
        version = "1.0",
    )

    private lateinit var store: SentStore

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val res = ctx.android.resources
        store = SentStore(File(ctx.filesDir, "sent.json"))
        val icon = res.vector(R.drawable.ic_hello)

        registry.slot(Slot.NavEntry(id = "tab", label = res.getString(R.string.tab_label), icon = icon, screen = "main"))
        registry.slot(Slot.Screen(id = "main", title = res.getString(R.string.screen_title)) { scope, _ ->
            HelloScreen(scope, store.sent, ctx.player)
        })
        registry.slot(Slot.HomeSection(id = "home", title = res.getString(R.string.home_title)) { scope ->
            HelloHomeSection(scope, store.sent)
        })
        registry.search(object : SearchProvider {
            override val id = "hello"
            override val label = res.getString(R.string.search_label)
            override suspend fun search(query: String, page: Page): PageOf<SearchHit> = PageOf(
                listOf(
                    SearchHit(id = "1", provider = id, title = query, subtitle = res.getString(R.string.search_subtitle), durationMs = 180_000, badge = "Hello"),
                    SearchHit(id = "2", provider = id, title = "$query (live)", subtitle = res.getString(R.string.search_subtitle), durationMs = 240_000),
                ),
            )
        })
        registry.slot(
            Slot.Action(
                id = "send",
                label = res.getString(R.string.send_action),
                icon = icon,
                placements = setOf(Placement.SONG_MENU),
                appliesTo = { it is Track },
            ) { scope, items ->
                val tracks = items.filterIsInstance<Track>()
                store.add(tracks)
                tracks.firstOrNull()?.let { scope.ui.showMessage(res.getString(R.string.sent_message, it.title)) }
            },
        )
    }
}

class SentStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(Track.serializer())
    private val _sent = MutableStateFlow(load())
    val sent: StateFlow<List<Track>> = _sent.asStateFlow()

    fun add(tracks: List<Track>) {
        _sent.update { current -> (tracks + current).distinctBy { it.id }.take(50) }
        runCatching { file.writeText(json.encodeToString(serializer, _sent.value)) }
    }

    private fun load(): List<Track> =
        runCatching { json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList())
}
