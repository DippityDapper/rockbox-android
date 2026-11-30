package app.dippd.music.player

import android.content.ContentUris
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import app.dippd.music.data.prefs.Prefs
import app.dippd.music.library.LibraryService
import app.dippd.music.library.LocalSource
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Quality
import app.dippd.rockbox.sdk.ScreenLink
import app.dippd.rockbox.sdk.StreamContext
import app.dippd.rockbox.sdk.StreamRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class PreviewRegistry {
    private class Entry(val request: StreamRequest.Http, val key: String?, val download: ScreenLink?)

    private val entries = ConcurrentHashMap<String, Entry>()

    fun put(request: StreamRequest.Http, key: String? = null, download: ScreenLink? = null): String {
        val token = Integer.toHexString(request.url.hashCode()) + "-" + System.nanoTime().toString(36)
        entries[token] = Entry(request, key, download)
        return token
    }

    fun get(token: String): StreamRequest.Http? = entries[token]?.request

    fun download(token: String): ScreenLink? = entries[token]?.download

    fun tokens(key: String): Set<String> = entries.filterValues { it.key == key }.keys.toSet()
}

@OptIn(UnstableApi::class)
class StreamResolver(
    private val offlinePath: (ItemId) -> String?,
    private val library: LibraryService,
    private val previews: PreviewRegistry,
    private val prefs: () -> Prefs,
    private val metered: () -> Boolean,
    private val awaitPlugins: suspend () -> Unit,
) : ResolvingDataSource.Resolver {
    private val cacheKeys = ConcurrentHashMap<String, MutableSet<String>>()

    fun cacheKeysFor(uri: String): Set<String> = cacheKeys[uri]?.toSet().orEmpty()

    private fun remember(original: Uri, request: StreamRequest.Http) {
        if (cacheKeys.size > MAX_REMEMBERED) cacheKeys.clear()
        cacheKeys.getOrPut(original.toString()) { ConcurrentHashMap.newKeySet() }.add(request.cacheKey ?: request.url)
    }

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        return when (uri.scheme) {
            MediaItems.TRACK_SCHEME -> resolveTrack(dataSpec, ItemId.parse(uri.schemeSpecificPart) ?: return dataSpec)
            MediaItems.PREVIEW_SCHEME -> {
                val request = previews.get(uri.schemeSpecificPart) ?: throw IOException("This preview has expired")
                remember(uri, request)
                dataSpec.buildUpon().setUri(Uri.parse(request.url)).setHttpRequestHeaders(request.headers).setKey(request.cacheKey).build()
            }
            else -> dataSpec
        }
    }

    private fun resolveTrack(dataSpec: DataSpec, id: ItemId): DataSpec {
        offlinePath(id)?.let { path ->
            val file = File(path)
            if (file.exists()) return dataSpec.buildUpon().setUri(Uri.fromFile(file)).setKey(null).build()
        }
        if (id.source == LocalSource.SOURCE) {
            val content = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id.key.toLong())
            return dataSpec.buildUpon().setUri(content).setKey(null).build()
        }
        val p = prefs()
        val isMetered = metered()
        val bitrate = if (isMetered) p.mobileBitrate else p.wifiBitrate
        val format = p.transcodeFormat.takeIf { bitrate > 0 }
        val request = try {
            runBlocking(Dispatchers.IO) {
                withTimeout(RESOLVE_TIMEOUT_MS) {
                    awaitPlugins()
                    library.stream(id, StreamContext(isMetered, Quality(bitrate, format)))
                }
            }
        } catch (e: IOException) {
            throw e
        } catch (e: TimeoutCancellationException) {
            throw IOException("The server took too long to answer", e)
        } catch (e: Exception) {
            throw IOException(e.message?.takeIf { it.isNotBlank() } ?: "Can't play this song", e)
        }
        if (request is StreamRequest.Http) remember(dataSpec.uri, request)
        return when (request) {
            is StreamRequest.Http -> dataSpec.buildUpon()
                .setUri(Uri.parse(request.url))
                .setHttpRequestHeaders(request.headers)
                .setKey(request.cacheKey)
                .build()
            is StreamRequest.Local -> dataSpec.buildUpon().setUri(Uri.parse(request.uri)).setKey(null).build()
        }
    }

    companion object {
        private const val RESOLVE_TIMEOUT_MS = 20_000L
        private const val MAX_REMEMBERED = 5_000

        fun meteredCheck(context: Context): () -> Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            return { cm?.isActiveNetworkMetered ?: false }
        }
    }
}
