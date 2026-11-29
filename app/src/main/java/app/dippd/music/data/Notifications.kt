package app.dippd.music.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.dippd.music.MainActivity
import app.dippd.music.R

object Notifications {
    private const val DOWNLOADS = "downloads"

    fun canNotify(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    private fun channel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(DOWNLOADS) == null) {
            manager.createNotificationChannel(NotificationChannel(DOWNLOADS, "Downloads", NotificationManager.IMPORTANCE_LOW).apply {
                description = "When downloads to this phone or to your library finish"
            })
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun show(context: Context, id: Int, title: String, text: String) {
        if (!canNotify(context)) return
        channel(context)
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, DOWNLOADS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun showForPlugin(context: Context, pluginId: String, pluginName: String, key: String, title: String, text: String, progress: Int?) {
        if (!canNotify(context)) return
        val channelId = "plugin.$pluginId"
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(channelId) == null) {
            manager.createNotificationChannel(NotificationChannel(channelId, pluginName, NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(progress == null)
            .setOngoing(progress != null && progress < 100)
            .setOnlyAlertOnce(true)
        if (progress != null) builder.setProgress(100, progress.coerceIn(0, 100), false)
        NotificationManagerCompat.from(context).notify(pluginNotificationId(pluginId, key), builder.build())
    }

    fun pluginNotificationId(pluginId: String, key: String): Int = "$pluginId/$key".hashCode()

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    const val ID_PHONE_DOWNLOADS = 1001
    const val ID_SERVER_DOWNLOAD = 1002
}
