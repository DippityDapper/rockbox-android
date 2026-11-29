package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dippd.rockbox.quarry.QuarryCore
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.ResolveOut
import app.dippd.rockbox.quarry.api.SearchOut
import app.dippd.rockbox.quarry.api.SearchResultOut
import app.dippd.rockbox.quarry.api.ProviderOut
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.ErrorBox
import app.dippd.rockbox.sdk.ui.LoadState
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.sdk.ui.UrlImage as RemoteImage
import app.dippd.rockbox.sdk.ui.Tag
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.sdk.ui.formatDuration
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

val SOURCE_LABELS = linkedMapOf("youtube_music" to "YouTube Music", "youtube" to "YouTube", "soundcloud" to "SoundCloud")
val KINDS = listOf("song", "video", "album", "playlist")

val providerNames = androidx.compose.runtime.mutableStateMapOf<String, String>().apply { putAll(SOURCE_LABELS) }

fun providerName(id: String): String = providerNames[id] ?: id

object InitialQuery {
    @Volatile
    var value: String = ""
}

data class SearchUi(
    val query: String = "",
    val providers: List<ProviderOut> = emptyList(),
    val allOff: Boolean = false,
    val sources: Set<String> = emptySet(),
    val kind: String = "song",
    val results: LoadState<SearchOut>? = null,
        val resolved: LoadState<ResolveOut>? = null,
)

class SearchViewModel(private val container: QuarryCore) : ViewModel() {
    private val _ui = MutableStateFlow(SearchUi())
    val ui: StateFlow<SearchUi> = _ui.asStateFlow()
    private var job: Job? = null
    private val loaded = viewModelScope.async {
        apiCall { container.musicApi.providers() }.getOrNull()?.onEach { providerNames[it.id] = it.name }
    }

    init {
        viewModelScope.launch {
            val all = loaded.await() ?: return@launch
            val usable = all.filter { container.phone.usesProvider(it.id) }
            _ui.update { it.copy(providers = usable, allOff = all.isNotEmpty() && usable.isEmpty()) }
        }
    }

    fun setQuery(q: String) = _ui.update { it.copy(query = q) }

    fun toggleSource(source: String) {
        _ui.update { ui ->
            val current = ui.sources.ifEmpty { ui.providers.map { it.id }.toSet() }
            val next = if (source in current) current - source else current + source
            ui.copy(sources = next.ifEmpty { current })
        }
        if (_ui.value.results != null) search()
    }

    fun setKind(kind: String) {
        _ui.update { it.copy(kind = kind) }
        if (_ui.value.results != null) search()
    }

    fun search() {
        val ui = _ui.value
        val q = ui.query.trim()
        if (q.isEmpty()) return
        job?.cancel()
        job = viewModelScope.launch {
            if (q.startsWith("http://") || q.startsWith("https://")) {
                _ui.update { it.copy(results = null, resolved = LoadState.Loading) }
                val r = apiCall { container.musicApi.resolve(q) }
                _ui.update { it.copy(resolved = r.fold({ v -> LoadState.Ready(v) }, { e -> LoadState.Error(e.message ?: "Failed") })) }
            } else {
                _ui.update { it.copy(resolved = null, results = LoadState.Loading) }
                val all = loaded.await()
                val phoneOff = container.phone.searchOff.value
                if (all == null && phoneOff.isNotEmpty()) {
                    _ui.update { it.copy(results = LoadState.Error("Couldn't load the search providers")) }
                    return@launch
                }
                val chosen = all.orEmpty().filter { it.id !in phoneOff && (ui.sources.isEmpty() || it.id in ui.sources) }
                if (!all.isNullOrEmpty() && chosen.isEmpty()) {
                    _ui.update { it.copy(results = null, allOff = true) }
                    return@launch
                }
                val sources = if (ui.sources.isEmpty() && phoneOff.isEmpty()) null else chosen.joinToString(",") { it.id }
                val r = apiCall { container.musicApi.search(q, sources, ui.kind) }
                _ui.update { it.copy(results = r.fold({ v -> LoadState.Ready(v) }, { e -> LoadState.Error(e.message ?: "Failed") })) }
            }
        }
    }

    fun preview(result: SearchResultOut) {
        container.preview(result)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(onDownload: (DownloadTarget) -> Unit, onBack: (() -> Unit)? = null) {
    val container = quarry()
    val vm: SearchViewModel = viewModel { SearchViewModel(container) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val initial = InitialQuery.value
        if (initial.isNotBlank()) {
            InitialQuery.value = ""
            vm.setQuery(initial)
            vm.search()
        }
    }
    val ui by vm.ui.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Search online") }, navigationIcon = { onBack?.let { app.dippd.rockbox.sdk.ui.BackButton(it) } })
        OutlinedTextField(
            value = ui.query, onValueChange = { vm.setQuery(it) },
            placeholder = { Text("Song, artist, or paste a link") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.search() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ui.providers.forEach { p ->
                FilterChip(selected = ui.sources.isEmpty() || p.id in ui.sources, onClick = { vm.toggleSource(p.id) }, label = { Text(p.name) })
            }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            KINDS.forEachIndexed { i, kind ->
                SegmentedButton(
                    selected = ui.kind == kind, onClick = { vm.setKind(kind) },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = KINDS.size),
                ) { Text(kind) }
            }
        }
        val active = ui.providers.filter { ui.sources.isEmpty() || it.id in ui.sources }
        val forKind = active.filter { ui.kind in it.kinds }
        if (ui.providers.isNotEmpty() && forKind.size < active.size) {
            Text(
                if (forKind.isEmpty()) "None of the chosen providers search ${ui.kind}s."
                else "${ui.kind.replaceFirstChar { it.uppercase() }}s come from ${forKind.joinToString { it.name }}.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        val resolved = ui.resolved
        val results = ui.results
        when {
            resolved != null -> ResolvedLink(resolved, vm, onDownload)
            results == null && ui.allOff -> EmptyBox(
                "Every search provider is off on this phone. Turn one on in Settings › Quarry.\nPasting or sharing a link still works.",
            )
            results == null -> EmptyBox(
                "Search ${ui.providers.joinToString { it.name }.ifEmpty { "online" }}, or paste a link.\nYou can also share a link to this app from apps like YouTube or SoundCloud.",
            )
            results is LoadState.Loading -> LoadingBox()
            results is LoadState.Error -> ErrorBox(results.message, onRetry = { vm.search() })
            results is LoadState.Ready -> LazyColumn(Modifier.fillMaxSize()) {
                results.data.errors.forEach { (source, error) ->
                    item(key = "err-$source") {
                        Text("${providerName(source)}: $error", color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                }
                if (results.data.results.isEmpty()) item { EmptyBox("No results") }
                items(results.data.results, key = { it.source + ":" + it.id }) { r ->
                    ResultRow(r, onPreview = { vm.preview(r) }, onDownload = { onDownload(DownloadTarget.FromResult(r)) })
                }
            }
        }
    }
}

@Composable
private fun ResolvedLink(state: LoadState<ResolveOut>, vm: SearchViewModel, onDownload: (DownloadTarget) -> Unit) {
    when (state) {
        LoadState.Loading -> LoadingBox()
        is LoadState.Error -> ErrorBox(state.message, onRetry = { vm.search() })
        is LoadState.Ready -> {
            val r = state.data
            LazyColumn(Modifier.fillMaxSize()) {
                if (r.kind == "playlist") {
                    item {
                        ListItem(
                            supportingContent = { Text("${r.entries.size} tracks" + (r.uploader?.let { " · $it" } ?: "")) },
                            trailingContent = {
                                Button(onClick = { onDownload(DownloadTarget.FromLink(r.url ?: vm.ui.value.query, r.title, isPlaylist = true)) }) { Text("Download all") }
                            },
                        ) { Text(r.title ?: "Playlist") }
                    }
                    items(r.entries, key = { it.source + ":" + it.id }) { e ->
                        ResultRow(e, onPreview = { vm.preview(e) }, onDownload = { onDownload(DownloadTarget.FromResult(e)) })
                    }
                } else {
                    r.track?.let { t -> item { ResultRow(t, onPreview = { vm.preview(t) }, onDownload = { onDownload(DownloadTarget.FromResult(t)) }) } }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ResultRow(r: SearchResultOut, onPreview: () -> Unit, onDownload: () -> Unit) {
    ListItem(
        onClick = { if (r.unplayable == null) onDownload() },
        supportingContent = {
            Column {
                val who = r.artists.joinToString(", ").ifBlank { r.uploader.orEmpty() }
                Text(listOfNotNull(who.ifBlank { null }, r.album, formatDuration(r.duration).ifEmpty { null }, r.trackCount?.let { "$it tracks" }).joinToString(" · "), maxLines = 1)
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Tag(providerName(r.source))
                    if (r.inLibrary.isNotEmpty()) Tag("In library", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    if (r.snippet) Tag("Go+ · 30-sec clip", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                    if (r.unplayable != null) Tag("Can't play", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                }
                r.unplayable?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 2.dp)) }
            }
        },
        leadingContent = { RemoteImage(r.thumbnail, size = 56.dp) },
        trailingContent = {
            Row {
                val playable = r.unplayable == null
                if (!r.isCollection) IconButton(onClick = onPreview, enabled = playable) { Icon(Icons.Default.PlayCircle, "Preview") }
                IconButton(onClick = onDownload, enabled = playable) { Icon(Icons.Default.Download, "Download") }
            }
        },
    ) { Text(r.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}
