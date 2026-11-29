package app.dippd.music.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.dippd.music.MainActivity
import app.dippd.music.MusicApp
import app.dippd.music.R
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap

class PlayerWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as MusicApp).container
        val now = container.player.state.value
        val art: Bitmap? = now.artworkUri?.let { uri ->
            val request = ImageRequest.Builder(context).data(uri.toString()).size(200).allowHardware(false).build()
            (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        }
        provideContent {
            GlanceTheme {
                Content(now.title, now.artist, now.isPlaying, art)
            }
        }
    }

    @Composable
    private fun Content(title: String?, artist: String?, playing: Boolean, art: Bitmap?) {
        Row(
            GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(20.dp).padding(10.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (art != null) {
                Image(ImageProvider(art), contentDescription = null, modifier = GlanceModifier.size(56.dp).cornerRadius(10.dp))
            } else {
                Image(ImageProvider(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = GlanceModifier.size(56.dp))
            }
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight()) {
                Text(title ?: "Nothing playing", maxLines = 1, style = TextStyle(fontWeight = FontWeight.Bold, color = GlanceTheme.colors.onSurface))
                Text(artist ?: "Tap to open", maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant))
            }
            Image(ImageProvider(android.R.drawable.ic_media_previous), "Previous", GlanceModifier.size(36.dp).clickable(actionRunCallback<PreviousAction>()))
            Image(
                ImageProvider(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play),
                if (playing) "Pause" else "Play",
                GlanceModifier.size(40.dp).clickable(actionRunCallback<PlayPauseAction>()),
            )
            Image(ImageProvider(android.R.drawable.ic_media_next), "Next", GlanceModifier.size(36.dp).clickable(actionRunCallback<NextAction>()))
        }
    }

    companion object {
        suspend fun refresh(context: Context) = runCatching { PlayerWidget().updateAll(context) }
    }
}

class PlayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlayerWidget()
}

private fun Context.player() = (applicationContext as MusicApp).container.player

class PlayPauseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = context.player().togglePlayPause()
}

class NextAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = context.player().next()
}

class PreviousAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = context.player().previous()
}
