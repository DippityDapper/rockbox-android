package app.dippd.music.ui.library

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.dippd.music.ui.common.PlayShuffleButtons
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.trackItems
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.sdk.ui.songCount

val AUDIO_PERMISSION: String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

class AudioPermission(val granted: Boolean, val blocked: Boolean, val ask: () -> Unit) {
    operator fun component1() = granted
    operator fun component2() = ask
}

@Composable
fun rememberAudioPermission(): AudioPermission {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("once", Context.MODE_PRIVATE) }
    fun isGranted() = ContextCompat.checkSelfPermission(context, AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED
    fun isBlocked(): Boolean {
        if (isGranted() || !prefs.getBoolean(ASKED_AUDIO, false)) return false
        val activity = context.findActivity() ?: return false
        return !ActivityCompat.shouldShowRequestPermissionRationale(activity, AUDIO_PERMISSION)
    }
    var granted by remember { mutableStateOf(isGranted()) }
    var blocked by remember { mutableStateOf(isBlocked()) }
    LifecycleResumeEffect(Unit) {
        granted = isGranted()
        blocked = isBlocked()
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        blocked = isBlocked()
    }
    return AudioPermission(granted, blocked) {
        if (blocked) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        } else {
            prefs.edit { putBoolean(ASKED_AUDIO, true) }
            launcher.launch(AUDIO_PERMISSION)
        }
    }
}

private const val ASKED_AUDIO = "asked_audio"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun OnDeviceTab() {
    val container = appContainer()
    val permission = rememberAudioPermission()
    val granted = permission.granted
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    LaunchedEffect(granted) {
        if (granted) {
            container.library.local.invalidate()
            tracks = container.library.local.tracks(refresh = true)
        }
    }

    if (!granted) {
        Column(Modifier.padding(24.dp)) {
            Text(
                if (permission.blocked) "Music access is off. Turn it on in Android settings to play music files on this phone."
                else "Allow access to play music files on this phone.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = permission.ask, modifier = Modifier.padding(top = 12.dp)) {
                Text(if (permission.blocked) "Open settings" else "Allow access")
            }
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
