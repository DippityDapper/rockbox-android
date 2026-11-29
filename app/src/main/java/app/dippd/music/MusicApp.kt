package app.dippd.music

import android.app.Application
import app.dippd.music.data.migration.LegacyData
import app.dippd.music.offline.KeepRules
import app.dippd.music.plugins.CrashGuard
import app.dippd.music.plugins.PluginStore
import app.dippd.music.updates.UpdateWorker
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class MusicApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val pluginStore = PluginStore(this)
        CrashGuard.install(pluginStore)
        LegacyData.backupBeforeOpen(this)
        container = AppContainer(this)
        runBlocking { LegacyData.migrate(this@MusicApp, container.connections) }
        container.plugins.start(safeMode = pluginStore.takeSafeModeRequest())
        container.appScope.launch {
            DebugHooks.importProfile(this@MusicApp, container.connections)
            container.plugins.ready.first { it }
            container.network.check()
            KeepRules.schedule(this@MusicApp, container.prefs.current.downloadOnWifiOnly)
            container.sync.schedule()
            container.updates.refresh()
            UpdateWorker.schedule(this@MusicApp)
            container.updates.installDue()
            container.offline.start()
            container.playReporter?.flushPending()
            val rules = container.db.keepRules().everything()
            if (rules.any { System.currentTimeMillis() - it.lastSyncAt > 30 * 60_000L }) KeepRules.runNow(this@MusicApp)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.mediaClient })) }
            .crossfade(true)
            .build()
}
