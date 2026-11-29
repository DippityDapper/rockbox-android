package app.dippd.music.player

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import app.dippd.music.data.AppJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object PlaybackErrors {
    val message = MutableStateFlow<String?>(null)

    @OptIn(UnstableApi::class)
    fun describe(error: PlaybackException): String {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is HttpDataSource.InvalidResponseCodeException) {
                val body = cause.responseBody.decodeToString()
                val fromServer = runCatching {
                    AppJson.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                }.getOrNull()
                return fromServer ?: when (cause.responseCode) {
                    401, 403 -> "The server refused this song (signed out, or no access)"
                    404 -> "The server doesn't have this song any more"
                    else -> "The server answered ${cause.responseCode}"
                }
            }
            if (cause is HttpDataSource.HttpDataSourceException && cause !is HttpDataSource.InvalidResponseCodeException) {
                return "Can't reach the server"
            }
            cause = cause.cause
        }
        return error.message ?: error.errorCodeName
    }
}
