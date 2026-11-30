package app.dippd.rockbox.quarry.api

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.serialization.json.Json

val QJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
}

@kotlinx.serialization.Serializable
data class SubsonicCredentials(val username: String, val salt: String, val token: String)

class ApiException(
    val status: Int,
    val code: String,
    override val message: String,
    val retryAfterSeconds: Int? = null,
) : Exception(message)

class LocalFileException(message: String, cause: Throwable? = null) : IOException(message, cause)

const val BAD_RESPONSE = "The server sent an unexpected answer. It may need an update."

fun serverError(status: Int): String = "Server error ($status)"

fun parseApiError(status: Int, body: String?, fallback: String = serverError(status)): ApiException {
    val parsed = body?.takeIf { it.isNotBlank() }?.let {
        runCatching { QJson.decodeFromString(ErrorOut.serializer(), it).error }.getOrNull()
    }
    return if (parsed != null) {
        val details = parsed.details.orEmpty().map { d -> listOf(d.field, d.message).filter { it.isNotBlank() }.joinToString(": ") }
        val message = if (details.isEmpty()) parsed.message else parsed.message + " (" + details.joinToString("; ") + ")"
        ApiException(status, parsed.code, message, parsed.retryAfter)
    } else {
        ApiException(status, "http_$status", fallback)
    }
}

fun Throwable.toApiException(): ApiException = when (this) {
    is ApiException -> this
    is HttpException -> parseApiError(code(), runCatching { response()?.errorBody()?.string() }.getOrNull())
    is LocalFileException -> ApiException(0, "local", message ?: "Couldn't use the file on this phone")
    is IOException -> ApiException(0, "network", "Can't reach the server")
    is SerializationException -> ApiException(0, "bad_response", BAD_RESPONSE)
    else -> ApiException(0, "client", message?.takeIf { it.isNotBlank() && !it.looksTechnical() } ?: "Something went wrong")
}

private fun String.looksTechnical(): Boolean = length > 200 || "Exception" in this || "JSON input" in this

val Throwable.userMessage: String get() = toApiException().message

suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e.toApiException())
}

class ServiceCache<T : Any>(
    private val client: OkHttpClient,
    private val service: Class<T>,
) {
    private var cachedUrl: String? = null
    private var cached: T? = null

    @Synchronized
    fun get(baseUrl: String): T {
        val normalized = normalizeBaseUrl(baseUrl)
        cached?.takeIf { cachedUrl == normalized }?.let { return it }
        return createService(normalized, client, service).also {
            cachedUrl = normalized
            cached = it
        }
    }
}

fun <T : Any> createService(baseUrl: String, client: OkHttpClient, service: Class<T>): T =
    Retrofit.Builder()
        .baseUrl(normalizeBaseUrl(baseUrl))
        .client(client)
        .addConverterFactory(QJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(service)

fun normalizeBaseUrl(url: String): String = url.trim().trimEnd('/') + "/"
