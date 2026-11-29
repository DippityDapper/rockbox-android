package app.dippd.music.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.dippd.music.library.SongSort

@Composable
fun SortControls(
    sort: SongSort?,
    reversed: Boolean,
    onChange: (SongSort?, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    originalLabel: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box {
            TextButton(onClick = { open = true }) {
                Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(sort?.label ?: originalLabel.orEmpty())
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                val options: List<SongSort?> = (if (originalLabel != null) listOf(null) else emptyList<SongSort?>()) + SongSort.entries
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option?.label ?: originalLabel.orEmpty()) },
                        leadingIcon = { if (option == sort) Icon(Icons.Default.Check, null) else Spacer(Modifier.size(24.dp)) },
                        onClick = {
                            open = false
                            onChange(option, if (option == sort) reversed else false)
                        },
                    )
                }
            }
        }
        IconButton(onClick = { onChange(sort, !reversed) }) {
            val up = if (sort == null) !reversed else sort.highFirst == reversed
            Icon(if (up) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward, directionLabel(sort, reversed))
        }
    }
}

fun directionLabel(sort: SongSort?, reversed: Boolean): String {
    if (sort == null) return if (reversed) "From the bottom" else "From the top"
    val highFirst = sort.highFirst != reversed
    return when (sort) {
        SongSort.TITLE, SongSort.ARTIST, SongSort.ALBUM -> if (highFirst) "Z to A" else "A to Z"
        SongSort.ADDED, SongSort.PLAYED, SongSort.YEAR -> if (highFirst) "Newest first" else "Oldest first"
        SongSort.PLAYS -> if (highFirst) "Most first" else "Fewest first"
        SongSort.LENGTH -> if (highFirst) "Longest first" else "Shortest first"
    }
}
