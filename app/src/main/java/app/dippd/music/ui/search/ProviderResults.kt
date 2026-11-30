package app.dippd.music.ui.search

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dippd.music.plugins.Registered
import app.dippd.music.ui.common.appContainer
import app.dippd.rockbox.sdk.AcquireTarget
import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.SearchHit
import app.dippd.rockbox.sdk.SearchProvider
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.sdk.ui.Tag
import app.dippd.rockbox.sdk.ui.UrlImage
import app.dippd.rockbox.sdk.ui.formatDurationMs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ProviderResults(provider: Registered<SearchProvider>, query: String) {
    val container = appContainer()
    var hits by remember(provider) { mutableStateOf<List<SearchHit>?>(emptyList()) }
    var failed by remember(provider) { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<SearchHit?>(null) }
    LaunchedEffect(provider, query) {
        if (query.isBlank()) {
            hits = emptyList()
            return@LaunchedEffect
        }
        delay(400)
        hits = null
        val page = container.plugins.guarded(provider.pluginId) { provider.value.search(query, Page(0, 40)) }
        failed = page == null
        hits = page?.items.orEmpty()
    }
    val list = hits
    when {
        query.isBlank() -> EmptyBox("Search ${provider.value.label}")
        list == null -> LoadingBox()
        list.isEmpty() -> EmptyBox(if (failed) "Couldn't search ${provider.value.label}" else "Nothing found")
        else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(list, key = { "${it.provider}:${it.id}" }) { hit -> HitRow(hit) { chosen = hit } }
        }
    }
    chosen?.let { hit -> HitSheet(hit) { chosen = null } }
}

@Composable
private fun HitRow(hit: SearchHit, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { UrlImage(hit.artworkUrl) },
        headlineContent = { Text(hit.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                hit.badge?.let {
                    Tag(it)
                    Spacer(Modifier.padding(start = 6.dp))
                }
                Text(
                    listOf(hit.subtitle, formatDurationMs(hit.durationMs)).filter { it.isNotBlank() }.joinToString(" · "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HitSheet(hit: SearchHit, onDismiss: () -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val target = AcquireTarget.Hit(hit)
    val acquirers = remember(hit) {
        container.plugins.acquirers().filter { runCatching { it.value.accepts(target) }.getOrDefault(false) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(hit.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp))
            if (hit.subtitle.isNotBlank()) Text(hit.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp))
            Spacer(Modifier.height(8.dp))
            acquirers.forEach { a ->
                ListItem(
                    modifier = Modifier.clickable {
                        onDismiss()
                        container.mainScope.launch {
                            val ui = container.plugins.contextFor(a.pluginId)?.ui ?: return@launch
                            container.plugins.guarded(a.pluginId) { a.value.acquire(target, ui) }
                        }
                    },
                    leadingContent = { Icon(Icons.Default.Download, null) },
                    headlineContent = { Text(a.value.label) },
                )
            }
            hit.url?.let { url ->
                ListItem(
                    modifier = Modifier.clickable {
                        onDismiss()
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    },
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
                    headlineContent = { Text("Open link") },
                )
            }
            if (acquirers.isEmpty() && hit.url == null) {
                Text("No way to get this song yet.", modifier = Modifier.padding(24.dp))
            }
        }
    }
}
