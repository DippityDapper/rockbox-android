package app.dippd.music

import android.content.Context
import app.dippd.music.connections.ConnectionStore

object DebugHooks {
    @Suppress("UNUSED_PARAMETER")
    suspend fun importProfile(context: Context, store: ConnectionStore) = Unit
}
