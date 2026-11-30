package app.dippd.music.updates

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import app.dippd.music.BuildConfig
import app.dippd.music.MainActivity
import app.dippd.music.MusicApp
import app.dippd.music.data.Notifications
import app.dippd.rockbox.sdk.RockboxSdk
import java.io.File
import java.security.MessageDigest

object ApkInstaller {
    const val ACTION_RESULT = "app.dippd.music.updates.RESULT"
    const val EXTRA_TARGET = "target"

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun install(context: Context, file: File, packageName: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(context, InstallResultReceiver::class.java)
                    .setAction(ACTION_RESULT)
                    .setPackage(context.packageName)
                    .putExtra(EXTRA_TARGET, packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    fun deliver(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESULT) return
        val target = intent.getStringExtra(EXTRA_TARGET) ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val confirm = if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) else null
        (context.applicationContext as MusicApp).container.updates.onInstallResult(target, sessionId, status, message, confirm)
    }

    fun problemWith(context: Context, file: File, packageName: String): String? {
        val pm = context.packageManager
        val archive = archiveInfo(pm, file) ?: return "The download isn't an Android app."
        if (archive.packageName != packageName) return "The download is a different app (${archive.packageName})."
        val installed = runCatching { installedInfo(pm, packageName) }.getOrNull() ?: return "$packageName isn't installed anymore."
        if (PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)) {
            return "The download isn't newer than the version on this phone."
        }
        val newKeys = signers(archive, withHistory = true)
        val oldKeys = signers(installed, withHistory = false)
        if (newKeys != null && oldKeys != null && !newKeys.containsAll(oldKeys)) {
            return "The download is signed with a different key than the copy on this phone, so Android won't install it over it."
        }
        return null
    }

    @Suppress("DEPRECATION")
    fun needsNewerSdk(context: Context, file: File): Boolean {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            pm.getPackageArchiveInfo(file.path, PackageManager.GET_META_DATA)
        }
        val meta = info?.applicationInfo?.metaData ?: return false
        val major = meta.getInt(RockboxSdk.META_SDK_MAJOR, -1)
        val minor = meta.getInt(RockboxSdk.META_SDK_MINOR, -1)
        if (major < 0 || minor < 0) return false
        return major > RockboxSdk.major || (major == RockboxSdk.major && minor > RockboxSdk.minor)
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, file: File): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        return if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageArchiveInfo(file.path, flags)
        }
    }

    @SuppressLint("PackageManagerGetSignatures")
    @Suppress("DEPRECATION")
    private fun installedInfo(pm: PackageManager, packageName: String): PackageInfo {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        return if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageInfo(packageName, flags)
        }
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo, withHistory: Boolean): Set<String>? {
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            val signing = info.signingInfo ?: return null
            val current = signing.apkContentsSigners.orEmpty().toList()
            val history = if (withHistory && !signing.hasMultipleSigners()) signing.signingCertificateHistory.orEmpty().toList() else emptyList()
            current + history
        } else {
            info.signatures.orEmpty().toList()
        }
        if (signatures.isEmpty()) return null
        return signatures.map { sig -> MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ApkInstaller.deliver(context, intent)
    }
}

class SelfUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val store = UpdateStore(context)
        val update = store.takeSelfUpdate() ?: return
        store.setNeedsTap(context.packageName, false)
        val waiting = store.anyNeedsTap()
        if (waiting) Notifications.cancel(context, Notifications.ID_UPDATES_READY)
        val container = (context.applicationContext as MusicApp).container
        val recent = System.currentTimeMillis() - update.at < REOPEN_WINDOW_MS
        if (update.resume && recent && container.prefs.current.resumeQueue) {
            container.player.connect()
            container.pluginPlayer.resume()
        }
        val reopen = update.reopen && recent && Build.VERSION.SDK_INT > 30
        if (!reopen) return notifyUpdated(context, waiting, loud = update.reopen)
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(EXTRA_UPDATED, BuildConfig.VERSION_NAME)
            .putExtra(Notifications.EXTRA_OPEN_UPDATES, waiting)
        runCatching { context.startActivity(open) }
        val pending = goAsync()
        Thread {
            try {
                val until = System.currentTimeMillis() + OPEN_WAIT_MS
                while (!container.inForeground && System.currentTimeMillis() < until) Thread.sleep(200)
                if (!container.inForeground) notifyUpdated(context, waiting, loud = true)
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun notifyUpdated(context: Context, waiting: Boolean, loud: Boolean) {
        val title = "${BuildConfig.APP_NAME} was updated"
        val text = "Now on version ${BuildConfig.VERSION_NAME}." + if (waiting) " Another update is ready: tap to finish it." else " Tap to open it."
        val open = Notifications.openUpdated(context, BuildConfig.VERSION_NAME, waiting)
        if (loud) Notifications.showUpdated(context, title, text, open) else Notifications.showUpdate(context, Notifications.ID_SELF_UPDATED, title, text, open)
    }

    companion object {
        const val EXTRA_UPDATED = "updated_to"
        private const val REOPEN_WINDOW_MS = 10 * 60_000L
        private const val OPEN_WAIT_MS = 4_000L
    }
}
