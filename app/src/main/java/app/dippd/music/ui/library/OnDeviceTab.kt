package app.dippd.music.ui.library

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.dippd.music.ui.common.PlayShuffleButtons
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.trackItems
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.sdk.ui.songCount

val AUDIO_PERMISSION: String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
fun rememberAudioPermission(): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    return granted to { ask.launch(AUDIO_PERMISSION) }
}

@Composable
fun OnDeviceTab() {
    val container = appContainer()
    val (granted, ask) = rememberAudioPermission()
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    LaunchedEffect(granted) {
        if (granted) {
            container.library.local.invalidate()
            tracks = container.library.local.tracks(refresh = true)
        }
    }

    if (!granted) {
        Column(Modifier.padding(24.dp)) {
            Text("Play music files that are on this phone. Rockbox needs permission to see them.", style = MaterialTheme.typography.bodyMedium)
            Button(onClick = ask, modifier = Modifier.padding(top = 12.dp)) { Text("Allow access to music files") }
        }
        return
    }
    val list = tracks ?: run { LoadingBox(); return }
    if (list.isEmpty()) {
        EmptyBox("No music files on this phone")
        return
    }
    LazyColumn {
        item {
            Column(Modifier.padding(16.dp)) {
                Text("${songCount(list.size)} on this phone", style = MaterialTheme.typography.titleMedium)
                PlayShuffleButtons(list, Modifier.padding(top = 8.dp))
            }
        }
        trackItems(list, container, keyPrefix = "dev")
    }
}
