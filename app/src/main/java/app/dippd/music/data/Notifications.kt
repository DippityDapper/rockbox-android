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
    private const val UPDATES = "updates"
    private const val UPDATED = "updated"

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

    @android.annotation.SuppressLint("MissingPermission")
    fun showUpdate(context: Context, id: Int, title: String, text: String, action: PendingIntent?) {
        if (!canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(UPDATES) == null) {
            manager.createNotificationChannel(NotificationChannel(UPDATES, "Updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When an update needs you to finish it, or has been installed"
            })
        }
        val open = action ?: PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, UPDATES)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    fun updateId(packageName: String): Int = "update/$packageName".hashCode()

    @android.annotation.SuppressLint("MissingPermission")
    fun showUpdated(context: Context, title: String, text: String, action: PendingIntent) {
        if (!canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(UPDATED) == null) {
            manager.createNotificationChannel(NotificationChannel(UPDATED, "App updated", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Pops up when Rockbox has just updated itself, so you can open it again"
            })
        }
        val notification = NotificationCompat.Builder(context, UPDATED)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(action)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(ID_SELF_UPDATED, notification)
    }

    fun openUpdated(context: Context, version: String, openUpdates: Boolean): PendingIntent = PendingIntent.getActivity(
        context,
        ID_SELF_UPDATED,
        Intent(context, MainActivity::class.java)
            .putExtra(app.dippd.music.updates.SelfUpdatedReceiver.EXTRA_UPDATED, version)
            .putExtra(EXTRA_OPEN_UPDATES, openUpdates),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    const val EXTRA_OPEN_UPDATES = "open_updates"

    fun openUpdates(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        ID_UPDATES_READY,
        Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN_UPDATES, true),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    const val ID_PHONE_DOWNLOADS = 1001
    const val ID_SERVER_DOWNLOAD = 1002
    const val ID_SELF_UPDATED = 1003
    const val ID_UPDATES_READY = 1004
}
