package app.dippd.music.library

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.dippd.music.MusicApp
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.StreamRequest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

class ArtworkProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException()
        val art = uri.pathSegments.firstOrNull()?.let { Artwork.parse(it) } ?: throw FileNotFoundException(uri.toString())
        val size = uri.getQueryParameter("s")?.toIntOrNull() ?: 600
        val container = (ctx.applicationContext as MusicApp).container
        container.offline.covers.value[art.toString()]?.let { path ->
            val f = File(path)
            if (f.exists()) return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        val cacheDir = File(ctx.cacheDir, "artwork").apply { mkdirs() }
        val cached = File(cacheDir, hash("$art@$size"))
        if (cached.exists() && cached.length() > 0) return ParcelFileDescriptor.open(cached, ParcelFileDescriptor.MODE_READ_ONLY)
        val request = runBlocking {
            withTimeoutOrNull(15_000) {
                container.plugins.awaitReady()
                runCatching { container.library.artwork(art, size) }.getOrNull()
            }
        } ?: throw FileNotFoundException(uri.toString())
        when (request) {
            is StreamRequest.Local -> {
                return ctx.contentResolver.openFileDescriptor(Uri.parse(request.uri), "r") ?: throw FileNotFoundException(uri.toString())
            }
            is StreamRequest.Http -> {
                val builder = Request.Builder().url(request.url)
                request.headers.forEach { (k, v) -> builder.header(k, v) }
                val tmp = File(cacheDir, cached.name + ".part")
                runCatching {
                    container.downloadClient.newCall(builder.build()).execute().use { res ->
                        if (!res.isSuccessful) throw FileNotFoundException("HTTP ${res.code}")
                        val type = res.header("Content-Type").orEmpty()
                        if (type.isNotEmpty() && !type.startsWith("image/")) throw FileNotFoundException("not an image")
                        res.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    }
                    tmp.renameTo(cached)
                }.onFailure { tmp.delete() }
                if (!cached.exists()) throw FileNotFoundException(uri.toString())
                return ParcelFileDescriptor.open(cached, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
    }

    override fun getType(uri: Uri): String = "image/*"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private fun hash(text: String): String = MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        fun uri(authority: String, art: Artwork, size: Int): Uri =
            Uri.Builder().scheme("content").authority(authority).appendPath(art.toString()).appendQueryParameter("s", size.toString()).build()
    }
}
