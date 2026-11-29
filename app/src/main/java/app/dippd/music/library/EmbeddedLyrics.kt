package app.dippd.music.library

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.inspector.MetadataRetriever
import app.dippd.rockbox.sdk.Lrc
import app.dippd.rockbox.sdk.Lyrics
import app.dippd.rockbox.sdk.LyricsProvider
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.charset.Charset

@OptIn(UnstableApi::class)
class EmbeddedLyrics(private val context: Context) : LyricsProvider {
    override val id = "rockbox.file"
    override val label = "the song file"
    override val priority = 0

    override fun accepts(track: Track): Boolean = track.id.source == LocalSource.SOURCE && track.id.key.toLongOrNull() != null

    override suspend fun lyrics(track: Track): Lyrics? {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, track.id.key.toLong())
        val groups = withTimeoutOrNull(10_000) {
            MetadataRetriever.Builder(context, MediaItem.fromUri(uri)).build().use { it.retrieveTrackGroups().await() }
        } ?: return null
        val entries = buildList {
            for (g in 0 until groups.length) {
                val group = groups[g]
                for (f in 0 until group.length) {
                    val metadata = group.getFormat(f).metadata ?: continue
                    for (e in 0 until metadata.length()) add(metadata[e])
                }
            }
        }
        return EmbeddedLyricsText.from(entries)?.let { Lrc.parse(it) }
    }
}

@OptIn(UnstableApi::class)
object EmbeddedLyricsText {
    private val VORBIS_KEYS = setOf("LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS")

    fun from(entries: List<Metadata.Entry>): String? {
        for (entry in entries) {
            val text = when (entry) {
                is VorbisComment -> entry.value.takeIf { entry.key.uppercase() in VORBIS_KEYS }
                is TextInformationFrame -> entry.values.firstOrNull().takeIf { entry.id == "USLT" }
                is BinaryFrame -> if (entry.id == "USLT" || entry.id == "ULT") uslt(entry.data) else null
                else -> null
            }
            if (!text.isNullOrBlank()) return text.trim()
        }
        return null
    }

    fun uslt(data: ByteArray): String? {
        if (data.size < 5) return null
        val encoding = data[0].toInt()
        val wide = encoding == 1 || encoding == 2
        var i = 4
        if (wide) {
            while (i + 1 < data.size && !(data[i] == ZERO && data[i + 1] == ZERO)) i += 2
            i += 2
        } else {
            while (i < data.size && data[i] != ZERO) i++
            i += 1
        }
        if (i >= data.size) return null
        val charset = when (encoding) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return String(data, i, data.size - i, charset as Charset).trimEnd('\u0000').ifBlank { null }
    }

    private const val ZERO: Byte = 0
}
