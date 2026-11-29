package app.dippd.music.updates

import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

object Versions {
    fun parse(text: String?): List<Int>? {
        val core = text?.trim()?.removePrefix("v")?.removePrefix("V")?.substringBefore('-')?.substringBefore('+') ?: return null
        if (core.isEmpty()) return null
        val parts = core.split('.')
        if (parts.any { part -> part.isEmpty() || !part.all { it.isDigit() } }) return null
        return parts.map { it.toInt() }
    }

    fun isNewer(candidate: String?, installed: String?): Boolean {
        val a = parse(candidate) ?: return false
        val b = parse(installed) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}

data class UpdateSource(val repo: String, val asset: Regex) {
    val page: String get() = "https://github.com/$repo/releases"

    companion object {
        const val META_GITHUB = "rockbox.update.github"
        const val META_ASSET = "rockbox.update.asset"

        private val REPO = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

        fun of(repo: String?, asset: String?): UpdateSource? {
            val r = repo?.trim().orEmpty()
            val a = asset?.trim().orEmpty()
            if (!REPO.matches(r) || r.contains("..") || a.isEmpty()) return null
            val pattern = runCatching { Regex(a) }.getOrNull() ?: return null
            return UpdateSource(r, pattern)
        }

        fun fromMeta(meta: Bundle?): UpdateSource? = meta?.let { of(it.getString(META_GITHUB), it.getString(META_ASSET)) }
    }
}

@Serializable
data class ReleaseAsset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
    val size: Long = 0,
)

@Serializable
data class Release(
    @SerialName("tag_name") val tag: String,
    val name: String? = null,
    val body: String? = null,
    @SerialName("html_url") val page: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<ReleaseAsset> = emptyList(),
) {
    val version: String get() = tag.trim().removePrefix("v").removePrefix("V")

    fun asset(pattern: Regex, allowHttp: Boolean = false): ReleaseAsset? = assets.firstOrNull {
        pattern.containsMatchIn(it.name) && it.name.endsWith(".apk", ignoreCase = true) &&
            (it.url.startsWith("https://") || (allowHttp && it.url.startsWith("http://")))
    }
}

class GitHubReleases(private val client: OkHttpClient, private val api: String) {
    val allowHttp: Boolean get() = api.startsWith("http://")

    suspend fun latest(repo: String): Release = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${api.trimEnd('/')}/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Rockbox")
            .build()
        client.newCall(request).execute().use { response ->
            when {
                response.code == 404 -> throw IOException("$repo has no releases yet")
                response.code == 403 || response.code == 429 -> throw IOException("GitHub is limiting update checks right now. Try again in an hour.")
                !response.isSuccessful -> throw IOException("GitHub answered ${response.code}")
            }
            parse(response.body?.string().orEmpty())
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): Release = json.decodeFromString(Release.serializer(), text)
    }
}
