package app.dippd.rockbox.navidrome.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

@Serializable
data class ScrobbleOut(val id: Long = 0, val mediaFileId: String, val submissionTime: Long)

sealed interface HistoryResult {
    data class Ok(val scrobbles: List<ScrobbleOut>, val session: String) : HistoryResult
    data object Rejected : HistoryResult
    data object Missing : HistoryResult
}

class NavidromeHistory(private val client: OkHttpClient) {
    suspend fun fetch(base: String, session: String, fromSec: Long, toSec: Long): HistoryResult = withContext(Dispatchers.IO) {
        val out = ArrayList<ScrobbleOut>()
        var token = session
        var start = 0
        while (start < MAX) {
            val url = endpoint(base)?.newBuilder()
                ?.addQueryParameter("from", fromSec.toString())
                ?.addQueryParameter("to", toSec.toString())
                ?.addQueryParameter("_sort", "submission_time")
                ?.addQueryParameter("_order", "ASC")
                ?.addQueryParameter("_start", start.toString())
                ?.addQueryParameter("_end", (start + PAGE).toString())
                ?.build() ?: return@withContext HistoryResult.Missing
            val request = Request.Builder().url(url).header(HEADER, "Bearer $token").header("Accept", "application/json").build()
            val page = client.newCall(request).execute().use { res ->
                when (res.code) {
                    401, 403 -> return@withContext HistoryResult.Rejected
                    404 -> return@withContext HistoryResult.Missing
                }
                if (!res.isSuccessful) throw IOException("Server error (${res.code})")
                res.header(HEADER)?.removePrefix("Bearer ")?.trim()?.takeIf { it.isNotEmpty() }?.let { token = it }
                try {
                    NavJson.decodeFromString(ListSerializer(ScrobbleOut.serializer()), res.body?.string().orEmpty())
                } catch (e: SerializationException) {
                    return@withContext HistoryResult.Missing
                } catch (e: IllegalArgumentException) {
                    return@withContext HistoryResult.Missing
                }
            }
            out += page
            if (page.size < PAGE) break
            start += PAGE
        }
        HistoryResult.Ok(out, token)
    }

    suspend fun available(base: String): Boolean? = withContext(Dispatchers.IO) {
        val url = endpoint(base)?.newBuilder()?.addQueryParameter("_end", "1")?.build() ?: return@withContext false
        try {
            client.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { res ->
                when (res.code) {
                    401, 403 -> true
                    404 -> false
                    else -> if (res.isSuccessful) false else null
                }
            }
        } catch (e: IOException) {
            null
        }
    }

    private fun endpoint(base: String) = (base.trim().trimEnd('/') + "/api/scrobble").toHttpUrlOrNull()

    companion object {
        const val HEADER = "X-ND-Authorization"
        private const val PAGE = 1000
        private const val MAX = 50_000
    }
}
