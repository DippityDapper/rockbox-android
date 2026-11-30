package app.dippd.rockbox.quarry.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import app.dippd.rockbox.quarry.api.LocalFileException
import app.dippd.rockbox.quarry.api.parseApiError
import app.dippd.rockbox.quarry.api.JobOut
import app.dippd.rockbox.quarry.api.MusicApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream

data class SavedFile(val path: String, val mediaId: Long?)

class DeviceSaver(private val context: Context) {
    suspend fun save(api: MusicApi, job: JobOut): SavedFile = withContext(Dispatchers.IO) {
        val response = api.downloadFile(job.id)
        if (!response.isSuccessful) {
            throw parseApiError(response.code(), response.errorBody()?.string())
        }
        val body = response.body() ?: throw IOException("Empty response")
        val name = fileNameFrom(response.headers()["Content-Disposition"]) ?: job.fileName ?: "${job.title ?: job.id}.m4a"
        val mime = body.contentType()?.let { "${it.type}/${it.subtype}" } ?: "audio/mpeg"

        body.use {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveWithMediaStore(name, mime, job) { out -> body.byteStream().copyTo(LocalWrites(out)) }
            } else {
                saveLegacy(name) { out -> body.byteStream().copyTo(LocalWrites(out)) }
            }
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun saveWithMediaStore(name: String, mime: String, job: JobOut, write: (OutputStream) -> Unit): SavedFile {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$FOLDER")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
            job.title?.let { put(MediaStore.Audio.Media.TITLE, it) }
            job.artist?.let { put(MediaStore.Audio.Media.ARTIST, it) }
        }
        val uri: Uri = try {
            resolver.insert(collection, values)
        } catch (e: Exception) {
            throw LocalFileException(CANT_SAVE, e)
        } ?: throw LocalFileException(CANT_SAVE)
        try {
            resolver.openOutputStream(uri)?.use(write) ?: throw LocalFileException(CANT_SAVE)
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return SavedFile("Music/$FOLDER/$name", ContentUris.parseId(uri))
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(name: String, write: (OutputStream) -> Unit): SavedFile {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), FOLDER)
        if (!dir.exists() && !dir.mkdirs()) throw LocalFileException(CANT_SAVE)
        val file = uniqueFile(dir, name)
        val out = try {
            file.outputStream()
        } catch (e: Exception) {
            throw LocalFileException(CANT_SAVE, e)
        }
        out.use(write)
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
        return SavedFile("Music/$FOLDER/${file.name}", null)
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        var n = 2
        while (candidate.exists()) {
            candidate = File(dir, "${name.substringBeforeLast('.')} ($n).${name.substringAfterLast('.', "m4a")}")
            n++
        }
        return candidate
    }

    private class LocalWrites(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = guard { out.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = guard { out.write(b, off, len) }
        override fun flush() = guard { out.flush() }
        override fun close() = guard { out.close() }

        private inline fun guard(block: () -> Unit) = try {
            block()
        } catch (e: IOException) {
            throw LocalFileException(CANT_SAVE, e)
        }
    }

    companion object {
        const val FOLDER = "Rockbox"
        const val CANT_SAVE = "This phone's storage may be full."

        fun fileNameFrom(header: String?): String? {
            if (header == null) return null
            Regex("filename\\*=(?:UTF-8|utf-8)''([^;]+)").find(header)?.let {
                return java.net.URLDecoder.decode(it.groupValues[1], "UTF-8")
            }
            return Regex("filename=\"?([^\";]+)\"?").find(header)?.groupValues?.get(1)
        }
    }
}
