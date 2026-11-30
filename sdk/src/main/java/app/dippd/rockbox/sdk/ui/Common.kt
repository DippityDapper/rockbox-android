package app.dippd.rockbox.sdk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import app.dippd.rockbox.sdk.Artwork
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.text.DateFormat
import java.util.Date
import java.util.Locale

fun interface ArtworkModels {
    fun model(artwork: Artwork, sizePx: Int): Any?
}

val LocalArtworkModels: ProvidableCompositionLocal<ArtworkModels> = staticCompositionLocalOf { ArtworkModels { _, _ -> null } }

val LocalAnimationsEnabled: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { true }

@Composable
fun ArtworkImage(
    artwork: Artwork?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    pixels: Int = artworkPixels(size),
    shape: Shape = RoundedCornerShape(6.dp),
) {
    val model = artwork?.let { LocalArtworkModels.current.model(it, pixels) }
    ImageBox(model, modifier, size, shape)
}

@Composable
private fun artworkPixels(size: Dp): Int {
    if (!size.isSpecified) return 600
    val px = with(LocalDensity.current) { size.roundToPx() }
    return ((px + 99) / 100 * 100).coerceIn(300, 1200)
}

@Composable
fun UrlImage(url: String?, modifier: Modifier = Modifier, size: Dp = 48.dp, shape: Shape = RoundedCornerShape(6.dp)) {
    ImageBox(url, modifier, size, shape)
}

@Composable
private fun ImageBox(model: Any?, modifier: Modifier, size: Dp, shape: Shape) {
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (model != null) {
            val context = LocalPlatformContext.current
            val animate = LocalAnimationsEnabled.current
            val request = remember(model, animate) {
                model as? ImageRequest ?: ImageRequest.Builder(context).data(model).crossfade(animate).build()
            }
            AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun ErrorBox(message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
        if (onRetry != null) TextButton(onClick = onRetry) { Text("Try again") }
    }
}

@Composable
fun EmptyBox(message: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun Tag(
    text: String,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(4.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
}

fun formatDuration(seconds: Number?): String {
    val s = seconds?.toLong() ?: return ""
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun formatDurationMs(ms: Long?): String = ms?.let { formatDuration(it / 1000) }.orEmpty()

fun formatBytes(bytes: Number?): String {
    val b = bytes?.toDouble() ?: return ""
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = b
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (unit == 0) "${b.toLong()} B" else String.format(Locale.US, "%.1f %s", value, units[unit])
}

fun formatTime(unixSeconds: Double?): String =
    unixSeconds?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date((it * 1000).toLong())) }.orEmpty()

fun JsonElement?.display(): String = when (this) {
    null, JsonNull -> "Empty"
    is JsonPrimitive -> content.ifEmpty { "Empty" }
    is JsonArray -> joinToString(", ") { it.display() }.ifEmpty { "Empty" }
    is JsonObject -> entries.joinToString(", ") { "${fieldLabel(it.key)}: ${it.value.display()}" }.ifEmpty { "Empty" }
}

private val FIELD_LABELS = mapOf(
    "title" to "Title",
    "artist" to "Artist",
    "artists" to "Artists",
    "album" to "Album",
    "albumartist" to "Album artist",
    "albumartists" to "Album artists",
    "genre" to "Genre",
    "date" to "Year",
    "year" to "Year",
    "originaldate" to "Original year",
    "tracknumber" to "Track",
    "track" to "Track",
    "tracktotal" to "Track total",
    "totaltracks" to "Track total",
    "discnumber" to "Disc",
    "disc" to "Disc",
    "disctotal" to "Disc total",
    "totaldiscs" to "Disc total",
    "composer" to "Composer",
    "comment" to "Comment",
    "lyrics" to "Lyrics",
    "bpm" to "BPM",
    "isrc" to "ISRC",
    "label" to "Label",
    "compilation" to "Compilation",
)

fun fieldLabel(key: String): String {
    val plain = key.trim().lowercase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "")
    FIELD_LABELS[plain]?.let { return it }
    val words = key.trim()
        .replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .replace('_', ' ')
        .replace('-', ' ')
        .lowercase(Locale.ROOT)
        .split(' ')
        .filter { it.isNotBlank() }
    if (words.isEmpty()) return key
    return words.joinToString(" ").replaceFirstChar { it.titlecase(Locale.ROOT) }
}

fun songCount(n: Int): String = if (n == 1) "1 song" else "$n songs"
