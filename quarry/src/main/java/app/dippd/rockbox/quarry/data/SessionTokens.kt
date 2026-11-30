package app.dippd.rockbox.quarry.data

import app.dippd.rockbox.quarry.api.QJson
import app.dippd.rockbox.quarry.api.TokenPair
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SessionTokens(private val read: (connectionId: String) -> String?) {
    data class Entry(val connectionId: String, val tokens: TokenPair?)

    private val _entry = MutableStateFlow<Entry?>(null)
    val entry: StateFlow<Entry?> = _entry.asStateFlow()

    @Synchronized
    fun get(connectionId: String?): TokenPair? {
        if (connectionId == null) return null
        _entry.value?.takeIf { it.connectionId == connectionId }?.let { return it.tokens }
        val loaded = decode(read(connectionId))
        _entry.value = Entry(connectionId, loaded)
        return loaded
    }

    @Synchronized
    fun set(connectionId: String, tokens: TokenPair?) {
        _entry.value = Entry(connectionId, tokens)
    }

    @Synchronized
    fun forget(connectionId: String) {
        if (_entry.value?.connectionId == connectionId) _entry.value = Entry(connectionId, null)
    }

    companion object {
        fun decode(json: String?): TokenPair? = json?.let { runCatching { QJson.decodeFromString(TokenPair.serializer(), it) }.getOrNull() }

        fun encode(tokens: TokenPair): String = QJson.encodeToString(TokenPair.serializer(), tokens)

        fun needsRefresh(accessExpiresAt: Long, nowSeconds: Long, marginSeconds: Long = 60): Boolean = accessExpiresAt - nowSeconds < marginSeconds
    }
}
