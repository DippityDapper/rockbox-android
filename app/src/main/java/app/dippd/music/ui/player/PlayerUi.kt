package app.dippd.music.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BedtimeOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import app.dippd.rockbox.sdk.ScreenLink
import app.dippd.rockbox.sdk.Track
import app.dippd.music.ui.common.swipeDownToClose
import app.dippd.music.ui.common.LocalShowMessage
import app.dippd.rockbox.sdk.ui.UrlImage as RemoteImage
import app.dippd.rockbox.sdk.ui.Tag
import app.dippd.music.ui.common.UiMessage
import app.dippd.music.ui.common.appContainer
import app.dippd.rockbox.sdk.ui.formatDuration
import app.dippd.music.ui.common.rememberArtworkColor
import app.dippd.music.ui.common.shortMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun rememberPosition(intervalMs: Long = 500): Long {
    val container = appContainer()
    var position by remember { mutableLongStateOf(container.player.positionMs()) }
    LaunchedEffect(Unit) {
        while (true) {
            position = container.player.positionMs()
            delay(intervalMs)
        }
    }
    return position
}

@Composable
fun MiniPlayer(onOpen: () -> Unit, onOpenScreen: (ScreenLink) -> Unit) {
    val container = appContainer()
    val now by container.player.state.collectAsStateWithLifecycle()
    if (!now.hasMedia) return
    val download = now.previewToken?.let { container.previews.download(it) }
    val position = rememberPosition(1000)
    var drag by remember { mutableStateOf(0f) }
    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (drag < -120) container.player.next() else if (drag > 120) container.player.previous()
                        drag = 0f
                    },
                    onHorizontalDrag = { _, amount -> drag += amount },
                )
            },
    ) {
        Column {
            if (now.isBuffering) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            } else {
                LinearProgressIndicator(
                    progress = { if (now.durationMs > 0) (position.toFloat() / now.durationMs).coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    drawStopIndicator = {},
                )
            }
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RemoteImage(now.artworkUri?.toString(), size = 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(now.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    val sub = now.error?.let { "Can't play: $it" }
                        ?: if (now.isBuffering && now.isPreview) "Loading preview…"
                        else now.artist.orEmpty()
                    Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                        color = if (now.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (now.isPreview) Tag("Preview")
                IconButton(onClick = container.player::togglePlayPause) {
                    Icon(if (now.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (now.isPlaying) "Pause" else "Play")
                }
                if (download != null) {
                    IconButton(onClick = { onOpenScreen(download) }) { Icon(Icons.Default.Download, "Download") }
                } else {
                    IconButton(onClick = container.player::next, enabled = now.hasNext) { Icon(Icons.Default.SkipNext, "Next") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    onBack: () -> Unit,
    onQueue: () -> Unit,
    onSongMenu: (Track) -> Unit,
    onOpenScreen: (ScreenLink) -> Unit,
) {
    val container = appContainer()
    val offline by container.isOffline.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val now by container.player.state.collectAsStateWithLifecycle()
    val starredMap by container.library.starred.collectAsStateWithLifecycle()
    val timer by container.sleepTimer.state.collectAsStateWithLifecycle()
    val song = now.track
    val download = now.previewToken?.let { container.previews.download(it) }
    val liked = song?.let { starredMap[it.id.toString()] ?: (it.stats.liked == true) } ?: false
    var showLyrics by remember { mutableStateOf(false) }
    var showTimer by remember { mutableStateOf(false) }

    val background = MaterialTheme.colorScheme.surface
    val tint = rememberArtworkColor(now.artworkUri?.toString(), background)

    var position by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    val slider = rememberSliderState()
    LaunchedEffect(Unit) {
        while (true) {
            if (!dragging) {
                position = container.player.positionMs()
                slider.value = (position.toFloat() / container.player.state.value.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)
            }
            delay(250)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .swipeDownToClose()
            .background(background)
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.65f), background, background))),
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.KeyboardArrowDown, "Close") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (now.isPreview) "Preview" else "Now playing", style = MaterialTheme.typography.labelLarge)
                    now.album?.takeIf { !now.isPreview }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                IconButton(onClick = { song?.let(onSongMenu) }, enabled = song != null) { Icon(Icons.Default.MoreVert, "More") }
            }

            var drag by remember { mutableStateOf(0f) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 8.dp)
                    .pointerInput(showLyrics) {
                        if (!showLyrics) detectHorizontalDragGestures(
                            onDragEnd = {
                                if (drag < -150) container.player.next() else if (drag > 150) container.player.previous()
                                drag = 0f
                            },
                            onHorizontalDrag = { _, amount -> drag += amount },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(showLyrics && song != null, label = "art or lyrics") { lyrics ->
                    if (lyrics && song != null) {
                        LyricsView(song, modifier = Modifier.fillMaxSize())
                    } else {
                        RemoteImage(now.artworkUri?.toString(), modifier = Modifier.fillMaxWidth().aspectRatio(1f), size = 320.dp)
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(now.title ?: "Nothing playing", style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(now.artist.orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                if (download != null) {
                    IconButton(onClick = { onOpenScreen(download) }) { Icon(Icons.Default.Download, "Download") }
                }
                if (song != null && !offline) {
                    IconButton(onClick = {
                        scope.launch {
                            runCatching { container.library.setLiked(song, !liked) }
                                .onFailure { showMessage(UiMessage(it.shortMessage("Couldn't update liked songs"))) }
                        }
                    }) {
                        Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (liked) "Unlike" else "Like",
                            tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            now.error?.let {
                Text("Can't play: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (now.isBuffering && now.isPreview) Text("Loading preview…", style = MaterialTheme.typography.bodySmall)

            val duration = now.durationMs.coerceAtLeast(1)
            Slider(
                state = slider,
                onValueChange = { dragging = true; slider.value = it; position = (it * duration).toLong() },
                onValueChangeFinished = {
                    container.player.seekTo((slider.value * duration).toLong())
                    dragging = false
                },
                enabled = now.durationMs > 0,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatDuration(position / 1000), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text(if (now.durationMs > 0) formatDuration(now.durationMs / 1000) else "--:--", style = MaterialTheme.typography.bodySmall)
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                val on = MaterialTheme.colorScheme.primary
                val off = MaterialTheme.colorScheme.onSurfaceVariant
                IconButton(onClick = container.player::toggleShuffle) {
                    Icon(Icons.Default.Shuffle, if (now.shuffle) "Shuffle on" else "Shuffle off", tint = if (now.shuffle) on else off)
                }
                IconButton(onClick = container.player::previous, enabled = now.hasPrevious) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(40.dp)) }
                FilledIconButton(onClick = container.player::togglePlayPause, modifier = Modifier.size(76.dp)) {
                    Icon(if (now.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (now.isPlaying) "Pause" else "Play", Modifier.size(42.dp))
                }
                IconButton(onClick = container.player::next, enabled = now.hasNext) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(40.dp)) }
                IconButton(onClick = container.player::cycleRepeat) {
                    Icon(
                        if (now.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        when (now.repeatMode) { Player.REPEAT_MODE_ONE -> "Repeat one"; Player.REPEAT_MODE_ALL -> "Repeat all"; else -> "Repeat off" },
                        tint = if (now.repeatMode != Player.REPEAT_MODE_OFF) on else off,
                    )
                }
            }

            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                IconButton(
                    onClick = { showLyrics = !showLyrics },
                    enabled = song != null,
                    colors = if (showLyrics) IconButtonDefaults.filledTonalIconButtonColors() else IconButtonDefaults.iconButtonColors(),
                ) { Icon(Icons.Default.Lyrics, "Lyrics") }
                IconButton(onClick = { showTimer = true }) {
                    Icon(if (timer.active) Icons.Default.Bedtime else Icons.Default.BedtimeOff, "Sleep timer",
                        tint = if (timer.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = onQueue) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "Queue") }
            }
        }
    }

    if (showTimer) SleepTimerDialog(onDismiss = { showTimer = false })
}

@Composable
fun SleepTimerDialog(onDismiss: () -> Unit) {
    val container = appContainer()
    val timer by container.sleepTimer.state.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer) {
        while (timer.endsAtMs != null) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep timer") },
        text = {
            Column {
                when {
                    timer.endOfSong -> Text("Stops at the end of this song.", Modifier.padding(bottom = 8.dp))
                    timer.endsAtMs != null -> Text("Stops in ${formatDuration((timer.endsAtMs!! - now).coerceAtLeast(0) / 1000)}.", Modifier.padding(bottom = 8.dp))
                }
                listOf(5, 15, 30, 45, 60, 90).forEach { min ->
                    Text(
                        "$min minutes",
                        Modifier.fillMaxWidth().clickable { container.sleepTimer.startMinutes(min); onDismiss() }.padding(vertical = 10.dp),
                    )
                }
                Text("End of this song", Modifier.fillMaxWidth().clickable { container.sleepTimer.endOfSong(); onDismiss() }.padding(vertical = 10.dp))
            }
        },
        confirmButton = {
            if (timer.active) TextButton(onClick = { container.sleepTimer.cancel(); onDismiss() }) { Text("Turn off") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
