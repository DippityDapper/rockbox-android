package app.dippd.rockbox.navidrome.api

import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

val NavJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
}

class SubsonicException(val code: Int, override val message: String) : Exception(message)

class ApiException(val status: Int, val code: String, override val message: String) : Exception(message)

data class NavidromeLogin(val credentials: SubsonicCredentials, val isAdmin: Boolean)

fun normalizeBaseUrl(url: String): String = url.trim().trimEnd('/') + "/"

fun <T : Any> createService(baseUrl: String, client: OkHttpClient, service: Class<T>): T =
    Retrofit.Builder()
        .baseUrl(normalizeBaseUrl(baseUrl))
        .client(client)
        .addConverterFactory(NavJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(service)
