package app.dippd.rockbox.navidrome.api

import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.URLEncoder

val NavJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
}

class SubsonicException(val code: Int, override val message: String) : Exception(message) {
    val rejectsSignIn: Boolean get() = code in SIGN_IN_CODES

    companion object {
        const val NOT_FOUND = 70
        val SIGN_IN_CODES = setOf(40, 41, 42, 43, 44)
    }
}

class ApiException(val status: Int, val code: String, override val message: String) : Exception(message)

data class NavidromeLogin(val credentials: SubsonicCredentials, val isAdmin: Boolean, val session: String? = null)

fun normalizeBaseUrl(url: String): String = url.trim().trimEnd('/') + "/"

fun <T : Any> createService(baseUrl: String, client: OkHttpClient, service: Class<T>): T =
    Retrofit.Builder()
        .baseUrl(normalizeBaseUrl(baseUrl))
        .client(client)
        .addConverterFactory(NavJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(service)

object QueryChunks {
    const val MAX_CHARS = 5_000

    fun <T> chunk(items: List<T>, param: String, maxChars: Int = MAX_CHARS, text: (T) -> String): List<List<T>> {
        val out = mutableListOf<List<T>>()
        var current = mutableListOf<T>()
        var used = 0
        for (item in items) {
            val cost = param.length + 2 + URLEncoder.encode(text(item), "UTF-8").length
            if (current.isNotEmpty() && used + cost > maxChars) {
                out += current
                current = mutableListOf()
                used = 0
            }
            current += item
            used += cost
        }
        if (current.isNotEmpty()) out += current
        return out
    }

    fun songIds(ids: List<String>, maxChars: Int = MAX_CHARS): List<List<String>> =
        chunk(ids, "songIdToAdd", maxChars) { it }

    fun removals(indexes: List<Int>, maxChars: Int = MAX_CHARS): List<List<Int>> =
        chunk(indexes.distinct().sortedDescending(), "songIndexToRemove", maxChars) { it.toString() }
}
