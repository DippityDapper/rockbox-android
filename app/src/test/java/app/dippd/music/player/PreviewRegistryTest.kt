package app.dippd.music.player

import app.dippd.rockbox.sdk.ScreenLink
import app.dippd.rockbox.sdk.StreamRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewRegistryTest {
    private val link = ScreenLink("quarry-downloads", "download")

    @Test
    fun `a preview keeps its stream, key and download link`() {
        val previews = PreviewRegistry()
        val token = previews.put(StreamRequest.Http("https://a.example/1"), "https://yt/1", link)
        assertEquals("https://a.example/1", previews.get(token)?.url)
        assertEquals(link, previews.download(token))
        assertEquals(setOf(token), previews.tokens("https://yt/1"))
    }

    @Test
    fun `every preview of the same song is found by its key`() {
        val previews = PreviewRegistry()
        val first = previews.put(StreamRequest.Http("https://a.example/1"), "https://yt/1")
        val again = previews.put(StreamRequest.Http("https://a.example/1"), "https://yt/1")
        previews.put(StreamRequest.Http("https://a.example/2"), "https://yt/2")
        assertEquals(setOf(first, again), previews.tokens("https://yt/1"))
    }

    @Test
    fun `a plain stream has no key and no download`() {
        val previews = PreviewRegistry()
        val token = previews.put(StreamRequest.Http("https://a.example/1"))
        assertNull(previews.download(token))
        assertEquals(emptySet<String>(), previews.tokens("https://a.example/1"))
    }
}
