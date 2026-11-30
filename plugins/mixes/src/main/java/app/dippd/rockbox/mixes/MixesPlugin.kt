package app.dippd.rockbox.mixes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.sdk.Mix as SdkMix
import app.dippd.rockbox.sdk.MixProvider
import app.dippd.rockbox.sdk.MixRequest
import app.dippd.rockbox.sdk.Plugin
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.PluginInfo
import app.dippd.rockbox.sdk.Registry
import app.dippd.rockbox.sdk.ScreenScope
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.SlotScope
import app.dippd.rockbox.sdk.ui.ArtworkImage
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.LoadState
import app.dippd.rockbox.sdk.ui.Loaded
import app.dippd.rockbox.sdk.ui.SectionTitle
import app.dippd.rockbox.sdk.ui.rememberLoader
import app.dippd.rockbox.sdk.ui.songCount

class MixesPlugin : Plugin {
    override val info = PluginInfo(
        id = "mixes",
        name = "Mixes",
        summary = "Mixes from your plays, likes and ratings.",
        version = "1.0",
    )

    private lateinit var recommender: Recommender
    private val instance = Integer.toHexString(System.identityHashCode(this))

    private class Built(val at: Long, val recs: Recommendations)

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        recommender = Recommender(ctx.library, ctx.history)
        registry.slot(Slot.HomeSection(id = "made-for-you", title = "Made for you", order = 20) { scope -> MadeForYou(ctx, scope) })
        registry.slot(Slot.Screen(id = "topics", title = "Made for you") { scope, _ -> TopicsScreen(ctx, scope) })
        registry.mixes(object : MixProvider {
            override val id = "mixes"
            override val label = "Mixes"
            override suspend fun mixes(request: MixRequest): List<SdkMix> =
                recommender.recommend().mixes.map { SdkMix(it.id, it.title, it.subtitle, it.songs, it.artwork, it.topic.name.lowercase()) }
        })
    }

    @Composable
    private fun MadeForYou(ctx: PluginContext, scope: SlotScope) {
        val active by ctx.connections.active.collectAsStateWithLifecycle()
        val loader = rememberLoader("mixes-home-$instance-${active?.id}") { Built(System.currentTimeMillis(), recommender.recommend()) }
        val state by loader.state.collectAsStateWithLifecycle()
        LaunchedEffect(loader) {
            val stale = when (val s = loader.state.value) {
                is LoadState.Ready -> System.currentTimeMillis() - s.data.at > HOME_REFRESH_MS
                is LoadState.Error -> true
                LoadState.Loading -> false
            }
            if (stale) loader.reload(quiet = true)
        }
        val recs = (state as? LoadState.Ready)?.data?.recs ?: return
        if (recs.mixes.isEmpty()) return
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Made for you", Modifier.weight(1f))
                TextButton(onClick = { scope.ui.open("topics") }, modifier = Modifier.padding(end = 8.dp)) { Text("See all") }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(recs.mixes.take(10), key = { it.id }) { mix -> MixCard(mix) { ctx.player.play(mix.songs) } }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun TopicsScreen(ctx: PluginContext, scope: ScreenScope) {
        val loader = rememberLoader("mixes-topics") { recommender.recommend() }
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Made for you") },
                    navigationIcon = { BackButton({ scope.back() }) },
                    actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, "Shuffle new mixes") } },
                )
            },
        ) { padding ->
            Loaded(loader) { recs ->
                LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Text(
                            if (recs.personal) "Based on what you play, like and rate." else "Play some music to make these personal.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    if (recs.topArtists.isNotEmpty()) item { TasteRow("Your top artists", recs.topArtists.take(8)) }
                    if (recs.topGenres.isNotEmpty()) item { TasteRow("Your top genres", recs.topGenres.take(8)) }
                    TOPIC_TITLES.forEach { (topic, title) ->
                        val mixes = recs.mixes.filter { it.topic == topic }
                        if (mixes.isNotEmpty()) {
                            item(key = "h-$topic") { SectionTitle(title) }
                            items(mixes, key = { it.id }) { mix ->
                                ListItem(
                                    modifier = Modifier.clickable { ctx.player.play(mix.songs) },
                                    leadingContent = { ArtworkImage(mix.artwork, size = 56.dp) },
                                    headlineContent = { Text(mix.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = { Text("${mix.basis} · ${songCount(mix.songs.size)}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    trailingContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(onClick = { ctx.player.play(mix.songs) }) { Icon(Icons.Default.PlayArrow, "Play ${mix.title}") }
                                            IconButton(onClick = { ctx.player.play(mix.songs.shuffled()) }) { Icon(Icons.Default.Shuffle, "Shuffle ${mix.title}") }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TasteRow(label: String, names: List<String>) {
        Column(Modifier.padding(vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(names) { name ->
                    Surface(shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Text(
                            name,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 200.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun MixCard(mix: Mix, onClick: () -> Unit) {
        Column(Modifier.width(160.dp).clickable(onClick = onClick).padding(4.dp)) {
            Box {
                ArtworkImage(mix.artwork, modifier = Modifier.fillMaxWidth().aspectRatio(1f), size = 160.dp)
                Icon(
                    Icons.Default.PlayCircle,
                    "Play",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(36.dp),
                )
            }
            Text(mix.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Text(mix.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }

    private companion object {
        const val HOME_REFRESH_MS = 5 * 60_000L

        val TOPIC_TITLES = linkedMapOf(
            MixTopic.GENERAL to "For you",
            MixTopic.ARTISTS to "Your artists",
            MixTopic.GENRES to "Your genres",
            MixTopic.EXPLORE to "Explore your library",
            MixTopic.REDISCOVER to "Rediscover",
            MixTopic.LIKED to "Liked",
        )
    }
}
