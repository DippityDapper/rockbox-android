package app.dippd.music.library

import android.content.Context
import app.dippd.music.offline.SavedLyrics
import app.dippd.music.offline.SavedLyricsFile
import app.dippd.music.offline.SavedLyricsLines
import app.dippd.rockbox.sdk.LyricLine
import app.dippd.rockbox.sdk.Lyrics
import app.dippd.rockbox.sdk.LyricsProvider
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class LyricsService(
    private val context: Context,
    private val providers: () -> List<LyricsProvider>,
    private val isDownloaded: (Track) -> Boolean,
    private val offline: () -> Boolean,
    private val onDevice: List<LyricsProvider> = emptyList(),
) {
    sealed interface Result {
        data class Found(val lyrics: Lyrics, val source: String) : Result
        data object None : Result
    }

    private val cache = ConcurrentHashMap<String, Result>()

    suspend fun get(track: Track): Result {
        cache[track.id.toString()]?.let { return it }
        val stored = load(track)
        if (stored is Result.Found) return stored.also { cache[track.id.toString()] = it }
        if (offline()) return (fetch(track, onDevice) as? Result.Found)?.also { cache[track.id.toString()] = it } ?: stored ?: Result.None
        val result = fetch(track, onDevice + providers()) ?: return stored ?: Result.None
        cache[track.id.toString()] = result
        if (isDownloaded(track) && result != stored) store(track, result)
        return result
    }

    suspend fun saveFor(track: Track) {
        if (load(track) != null) return
        val result = cache[track.id.toString()] ?: fetch(track, onDevice + providers()) ?: return
        cache[track.id.toString()] = result
        store(track, result)
    }

    private suspend fun fetch(track: Track, candidates: List<LyricsProvider>): Result? {
        var reachedAny = false
        for (provider in candidates.filter { runCatching { it.accepts(track) }.getOrDefault(false) }.sortedBy { it.priority }) {
            try {
                val lyrics = provider.lyrics(track)
                reachedAny = true
                if (lyrics != null && lyrics.lines.any { it.value.isNotBlank() }) return Result.Found(lyrics, provider.label)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
            } catch (_: Exception) {
                reachedAny = true
            }
        }
        return if (reachedAny) Result.None else null
    }

    private fun load(track: Track): Result? {
        val saved = SavedLyrics.read(context, track.id) ?: return null
        val lines = saved.lyrics
        return if (saved.found && lines != null) {
            Result.Found(Lyrics(lines.lang, lines.synced, lines.line, lines.offset), saved.source ?: "your server")
        } else {
            Result.None
        }
    }

    private fun store(track: Track, result: Result) {
        val content = when (result) {
            is Result.Found -> SavedLyricsFile(true, result.source, SavedLyricsLines(result.lyrics.lang, result.lyrics.synced, result.lyrics.lines, result.lyrics.offset))
            Result.None -> SavedLyricsFile(false)
        }
        SavedLyrics.write(context, track.id, content)
    }
}
