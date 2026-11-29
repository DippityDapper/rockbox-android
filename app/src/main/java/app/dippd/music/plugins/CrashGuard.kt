package app.dippd.music.plugins

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

object CrashGuard {
    private const val EARLY_MS = 30_000L
    private val startedAt = SystemClock.elapsedRealtime()

    @Volatile
    var attribute: (Throwable) -> String? = { null }

    fun install(store: PluginStore) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val pluginId = attribute(error)
                when {
                    pluginId != null -> store.recordCrash(pluginId)
                    SystemClock.elapsedRealtime() - startedAt < EARLY_MS -> store.recordEarlyCrash()
                }
            }
            previous?.uncaughtException(thread, error)
        }
        Handler(Looper.getMainLooper()).postDelayed({ runCatching { store.clearEarlyCrashes() } }, EARLY_MS)
    }

    fun frames(error: Throwable): Sequence<StackTraceElement> = sequence {
        val seen = HashSet<Throwable>()
        var current: Throwable? = error
        while (current != null && seen.add(current)) {
            yieldAll(current.stackTrace.asSequence())
            current.suppressed.forEach { yieldAll(it.stackTrace.asSequence()) }
            current = current.cause
        }
    }
}
