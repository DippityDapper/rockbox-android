package app.dippd.music.player

import androidx.annotation.OptIn
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import app.dippd.music.data.AppJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

object PlaybackErrors {
    val message = MutableStateFlow<String?>(null)

    const val FALLBACK = "Can't play this song"
    const val SERVER_SENT_ERROR = "The server sent an error instead of the song"
    const val UNSUPPORTED = "This song's format isn't supported"
    const val UNREADABLE = "This song's file can't be read"
    const val CANT_DECODE = "Can't decode this song"
    const val CANT_REACH = "Can't reach the server"

    private val UNSUPPORTED_CODES = setOf(
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    )
    private val MALFORMED_CODES = setOf(
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    )
    private val DECODER_CODES = setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    )

    fun isPlayableContentType(contentType: String?): Boolean {
        val type = contentType.orEmpty().substringBefore(';').trim().lowercase()
        return when {
            type.isEmpty() -> true
            type == "application/json" || type.endsWith("+json") -> false
            "xml" in type -> false
            type.startsWith("text/") -> false
            else -> true
        }
    }

    @OptIn(UnstableApi::class)
    fun isFormatError(error: PlaybackException): Boolean =
        error.errorCode in UNSUPPORTED_CODES || error.errorCode in MALFORMED_CODES || causes(error).any { it is ParserException }

    @OptIn(UnstableApi::class)
    fun describe(error: PlaybackException): String {
        when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE -> return SERVER_SENT_ERROR
            in UNSUPPORTED_CODES -> return UNSUPPORTED
            in MALFORMED_CODES -> return UNREADABLE
            in DECODER_CODES -> return CANT_DECODE
        }
        val chain = causes(error).drop(1)
        if (chain.any { it is HttpDataSource.InvalidContentTypeException }) return SERVER_SENT_ERROR
        chain.firstNotNullOfOrNull { it as? HttpDataSource.InvalidResponseCodeException }?.let { return responseMessage(it) }
        if (chain.any { it is HttpDataSource.HttpDataSourceException || isNetwork(it) }) return CANT_REACH
        if (chain.any { it is ParserException }) return UNSUPPORTED
        chain.firstOrNull { isPlainIo(it) }?.let { io -> firstMessage(io)?.let { return it } }
        return FALLBACK
    }

    @OptIn(UnstableApi::class)
    private fun responseMessage(e: HttpDataSource.InvalidResponseCodeException): String {
        val fromServer = runCatching {
            AppJson.parseToJsonElement(e.responseBody.decodeToString()).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return fromServer ?: when (e.responseCode) {
            401, 403 -> "The server refused this song. Try signing in again."
            404 -> "The server doesn't have this song anymore"
            else -> "Server error (${e.responseCode})"
        }
    }

    private fun causes(error: Throwable): List<Throwable> =
        generateSequence(error) { t -> t.cause?.takeIf { it !== t } }.take(MAX_DEPTH).toList()

    private fun firstMessage(error: Throwable): String? =
        causes(error).firstNotNullOfOrNull { t -> t.message?.trim()?.takeIf { it.isNotEmpty() && !TECHNICAL.containsMatchIn(it) } }

    private val TECHNICAL = Regex("""^([a-z_][\w$]*\.)+[A-Z][\w$]*(Exception|Error)\b""")

    private fun isPlainIo(error: Throwable): Boolean {
        if (error.javaClass == IOException::class.java) return true
        if (error !is IOException) return false
        val name = error.javaClass.name
        return PLATFORM_PACKAGES.none { name.startsWith(it) }
    }

    private val PLATFORM_PACKAGES = listOf("androidx.", "android.", "java.", "javax.", "kotlin.", "kotlinx.", "okhttp3.", "okio.", "retrofit2.")

    private fun isNetwork(error: Throwable): Boolean =
        error is UnknownHostException || error is ConnectException || error is SocketTimeoutException ||
            error is NoRouteToHostException || error is SSLException

    private const val MAX_DEPTH = 12
}
