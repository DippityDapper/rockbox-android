package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.quarry.QuarryCore

@Composable
fun DiscoverySourceChips(core: QuarryCore, kinds: Set<String>, modifier: Modifier = Modifier) {
    val sources by core.discoverySources.collectAsStateWithLifecycle()
    val off by core.phone.sourcesOff.collectAsStateWithLifecycle()
    val chipsOff by core.phone.chipsOff.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { core.loadDiscoverySources() }
    val list = sources.orEmpty().filter { s -> s.id !in off && s.discovers.any { it in kinds } }
    if (list.size < 2 && list.none { it.id in chipsOff }) return
    val onCount = list.count { it.id !in chipsOff }
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(list, key = { it.id }) { s ->
            val on = s.id !in chipsOff
            FilterChip(selected = on, onClick = { if (!on || onCount > 1) core.phone.setChip(s.id, !on) }, label = { Text(s.name, maxLines = 1) })
        }
    }
}
