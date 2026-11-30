package app.dippd.rockbox.sdk

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.json.JsonObject

enum class Placement { SONG_MENU, ALBUM_MENU, ARTIST_MENU, PLAYLIST_MENU, NOW_PLAYING }

enum class TabArea { SEARCH, LIBRARY }

interface ScreenScope {
    val ui: HostUi
    fun back()
}

interface SlotScope {
    val ui: HostUi
    val searchQuery: kotlinx.coroutines.flow.StateFlow<String>
}

interface ActionScope {
    val ui: HostUi
    val player: PlayerControl
}

sealed interface Slot {
    val id: String

    data class NavEntry(
        override val id: String,
        val label: String,
        val icon: ImageVector,
        val screen: String,
        val order: Int = 100,
    ) : Slot

    data class Screen(
        override val id: String,
        val title: String,
        val content: @Composable (ScreenScope, JsonObject) -> Unit,
    ) : Slot

    data class HomeSection(
        override val id: String,
        val title: String,
        val order: Int = 100,
        val content: @Composable (SlotScope) -> Unit,
    ) : Slot

    data class Action(
        override val id: String,
        val label: String,
        val icon: ImageVector,
        val placements: Set<Placement>,
        val appliesTo: (Item) -> Boolean = { true },
        val run: suspend (ActionScope, List<Item>) -> Unit,
    ) : Slot

    data class Tab(
        override val id: String,
        val area: TabArea,
        val label: String,
        val order: Int = 100,
        val content: @Composable (SlotScope) -> Unit,
    ) : Slot

    data class SettingsPage(
        override val id: String,
        val title: String,
        val summary: String = "",
        val content: @Composable (ScreenScope) -> Unit,
    ) : Slot
}

interface Registry {
    fun slot(slot: Slot)
    fun source(source: LibrarySource)
    fun connectionType(type: ConnectionType)
    fun search(provider: SearchProvider)
    fun acquirer(acquirer: Acquirer)
    fun lyrics(provider: LyricsProvider)
    fun playListener(listener: PlayListener)
    fun mixes(provider: MixProvider)
    fun radio(provider: RadioProvider)
    fun sync(task: SyncTask)
    fun share(handler: ShareHandler)
    fun service(name: String, handler: suspend (kotlinx.serialization.json.JsonObject) -> kotlinx.serialization.json.JsonObject?)
    fun notices(notices: kotlinx.coroutines.flow.Flow<List<Notice>>) {}
}
