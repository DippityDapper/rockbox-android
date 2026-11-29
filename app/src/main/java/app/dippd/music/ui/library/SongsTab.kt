package app.dippd.music.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dippd.music.library.SongList
import app.dippd.music.library.SongSort
import app.dippd.music.ui.common.PlayShuffleButtons
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.trackItems
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.PageOf
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.ErrorBox
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.sdk.ui.friendlyMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.NumberFormat

class AllSongsViewModel(private val load: suspend (Page) -> PageOf<Item>) : ViewModel() {
    data class State(val songs: List<Track> = emptyList(), val loading: Boolean = true, val error: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    init {
        reload()
    }

    fun reload() {
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            val songs = mutableListOf<Track>()
            val seen = HashSet<String>()
            try {
                while (songs.size < MAX) {
                    val page = load(Page(songs.size, PAGE))
                    page.items.filterIsInstance<Track>().forEach { if (seen.add(it.id.toString())) songs += it }
                    _state.value = State(songs.toList(), loading = true)
                    if (!page.hasMore || page.items.isEmpty()) break
                }
                _state.value = State(songs.toList(), loading = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = State(songs.toList(), loading = false, error = e.friendlyMessage())
            }
        }
    }

    companion object {
        const val PAGE = 500
        const val MAX = 50_000
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongsTab(folder: ItemId) {
    val container = appContainer()
    val vm: AllSongsViewModel = viewModel(key = "songs-$folder") { AllSongsViewModel { page -> container.library.browse(folder, page) } }
    val state by vm.state.collectAsStateWithLifecycle()
    val prefs by container.prefs.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    var sorting by remember { mutableStateOf(false) }
    val sort = prefs.songSort
    val reversed = prefs.songSortReversed
    val visible = remember(state.songs, query, sort, reversed) { SongList.apply(state.songs, query, sort, reversed) }
    val list = rememberLazyListState()
    LaunchedEffect(query, sort, reversed) { list.scrollToItem(0) }
    fun setSort(next: SongSort, flip: Boolean) = scope.launch { container.prefs.update { it.copy(songSort = next, songSortReversed = flip) } }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search songs, artists or albums") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear search") } }) else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                TextButton(onClick = { sorting = true }) {
                    Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(sort.label)
                }
                DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                    SongSort.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            leadingIcon = { if (option == sort) Icon(Icons.Default.Check, null) else Spacer(Modifier.size(24.dp)) },
                            onClick = {
                                sorting = false
                                setSort(option, if (option == sort) reversed else false)
                            },
                        )
                    }
                }
            }
            IconButton(onClick = { setSort(sort, !reversed) }) {
                val up = sort.highFirst == reversed
                Icon(if (up) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward, directionLabel(sort, reversed))
            }
            Spacer(Modifier.weight(1f))
            if (state.loading && state.songs.isNotEmpty()) CircularProgressIndicator(Modifier.size(16.dp).padding(end = 4.dp), strokeWidth = 2.dp)
            Text(countText(visible.size, state.songs.size, query.isNotBlank()), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 8.dp))
        }

        PullToRefreshBox(isRefreshing = false, onRefresh = { vm.reload() }, modifier = Modifier.fillMaxSize()) {
            when {
                state.songs.isEmpty() && state.loading -> LoadingBox()
                state.songs.isEmpty() && state.error != null -> ErrorBox(state.error!!, onRetry = { vm.reload() })
                state.songs.isEmpty() -> EmptyBox("No songs yet")
                else -> LazyColumn(state = list, contentPadding = PaddingValues(bottom = 88.dp)) {
                    if (visible.isNotEmpty()) item(key = "play") { PlayShuffleButtons(visible, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    state.error?.let { error ->
                        item(key = "error") {
                            Text("Couldn't load every song: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                        }
                    }
                    if (visible.isEmpty()) item(key = "none") { EmptyBox("No songs match “${query.trim()}”") }
                    trackItems(visible, container, keyPrefix = "songs")
                }
            }
        }
    }
}

private fun directionLabel(sort: SongSort, reversed: Boolean): String {
    val highFirst = sort.highFirst != reversed
    return when (sort) {
        SongSort.TITLE, SongSort.ARTIST, SongSort.ALBUM -> if (highFirst) "Z to A" else "A to Z"
        SongSort.ADDED, SongSort.PLAYED -> if (highFirst) "Newest first" else "Oldest first"
        SongSort.PLAYS -> if (highFirst) "Most first" else "Fewest first"
        SongSort.YEAR -> if (highFirst) "Newest first" else "Oldest first"
        SongSort.LENGTH -> if (highFirst) "Longest first" else "Shortest first"
    }
}

private fun countText(shown: Int, total: Int, filtered: Boolean): String {
    val n = NumberFormat.getIntegerInstance()
    return if (filtered) "${n.format(shown)} of ${n.format(total)}" else "${n.format(total)} songs"
}
