package app.dippd.rockbox.sdk

import app.dippd.rockbox.sdk.ui.LoadState
import app.dippd.rockbox.sdk.ui.attempt
import app.dippd.rockbox.sdk.ui.display
import app.dippd.rockbox.sdk.ui.fieldLabel
import app.dippd.rockbox.sdk.ui.friendlyMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

class FriendlyMessageTest {
    private val network = "Can't reach the server. Check your connection."
    private val generic = "Something went wrong"

    @Test
    fun `network failures read as network failures`() {
        assertEquals(network, IOException("Connection refused").friendlyMessage())
        assertEquals(network, SocketTimeoutException("timeout").friendlyMessage())
        assertEquals("Server error (502)", IOException("Server error (502)").friendlyMessage())
        assertEquals("This phone's storage may be full.", object : IOException("This phone's storage may be full.") {}.friendlyMessage())
        assertEquals("Something went wrong", java.io.FileNotFoundException("/storage/emulated/0/Music/x.mp3: open failed: ENOENT").friendlyMessage())
        assertEquals(network, java.net.UnknownHostException("music.example").friendlyMessage())
    }

    @Test
    fun `parser errors never show the parser text`() {
        val real = runCatching { Json.decodeFromString(JsonObject.serializer(), "<html><body>Sign in to the Wi-Fi</body></html>") }.exceptionOrNull()!!
        assertTrue(real is SerializationException)
        assertEquals("The server sent an unexpected answer. Check the address.", real.friendlyMessage())
        assertEquals("The server sent an unexpected answer. Check the address.", SerializationException("Unexpected JSON token at offset 0").friendlyMessage())
    }

    @Test
    fun `sign-in problems keep their own message and don't look like network errors`() {
        val e = SignInRequiredException("c1", "Signed out of music.example. Sign in again in Settings › Servers.")
        assertEquals("Signed out of music.example. Sign in again in Settings › Servers.", e.friendlyMessage())
        assertEquals("c1", e.connectionId)
        assertTrue(e is IllegalStateException)
        assertEquals("Sign in again", SignInRequiredException("c1").friendlyMessage())
    }

    @Test
    fun `readable plugin messages pass through`() {
        assertEquals("This server was removed.", NotFoundException("This server was removed.").friendlyMessage())
        assertEquals("Wrong username or password", IllegalStateException("Wrong username or password").friendlyMessage())
    }

    @Test
    fun `raw text and class names are hidden`() {
        assertEquals(generic, IllegalStateException("java.lang.IllegalStateException: boom").friendlyMessage())
        assertEquals(generic, IllegalArgumentException("Unable to create converter for class app.Foo").friendlyMessage())
        assertEquals(generic, RuntimeException("kotlinx.serialization.MissingFieldException: field 'id' is required").friendlyMessage())
        assertEquals(generic, RuntimeException("<!DOCTYPE html><html>502</html>").friendlyMessage())
        assertEquals(generic, RuntimeException("x".repeat(400)).friendlyMessage())
        assertEquals(generic, RuntimeException("   ").friendlyMessage())
        assertEquals(generic, RuntimeException().friendlyMessage())
        assertEquals(generic, NullPointerException("Attempt to invoke virtual method on a null object reference").friendlyMessage())
        assertEquals(generic, NoSuchElementException("List is empty.").friendlyMessage())
        assertEquals(generic, OutOfMemoryError("Failed to allocate").friendlyMessage())
    }

    @Test
    fun `http status text becomes a short server error`() {
        assertEquals("Server error (502)", RuntimeException("HTTP 502 Bad Gateway").friendlyMessage())
        assertEquals("Server error (404)", RuntimeException("HTTP 404 ").friendlyMessage())
    }

    @Test
    fun `certificate problems say so`() {
        assertEquals("Can't connect securely to the server. Check the address.", SSLHandshakeException("Trust anchor for certification path not found.").friendlyMessage())
    }

    @Test
    fun `timeouts and cancellations get plain text`() = runBlocking {
        val timeout = try {
            withTimeout(10) { delay(1_000) }
            null
        } catch (e: TimeoutCancellationException) {
            e
        }!!
        assertEquals("The server took too long to answer. Try again.", timeout.friendlyMessage())
        assertEquals(generic, CancellationException("StandaloneCoroutine was cancelled").friendlyMessage())
    }

    @Test
    fun `attempt turns an inner timeout into a failure`() = runBlocking {
        val result = attempt { withTimeout(10) { delay(1_000) } }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is TimeoutCancellationException)
        assertEquals(42, attempt { 42 }.getOrNull())
        assertEquals("nope", attempt<Int> { throw IllegalStateException("nope") }.exceptionOrNull()?.message)
    }

    @Test
    fun `attempt still lets its own cancellation through`() = runBlocking {
        var reachedAfter = false
        val outer = withTimeoutOrNull(50) {
            attempt { awaitCancellation() }
            reachedAfter = true
            "finished"
        }
        assertNull(outer)
        assertFalse(reachedAfter)

        coroutineScope {
            val job = launch {
                attempt { awaitCancellation() }
                reachedAfter = true
            }
            delay(20)
            job.cancel()
        }
        assertFalse(reachedAfter)
    }

    @Test
    fun `attempt treats a foreign cancellation as a failure`() = runBlocking {
        val other = async { awaitCancellation() }
        launch { delay(10); other.cancel() }
        val result = attempt { other.await() }
        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    @Test
    fun `load errors can carry their cause and old callers still work`() {
        val cause = IOException("offline")
        val withCause = LoadState.Error("Can't reach", cause)
        assertSame(cause, withCause.cause)
        val old = LoadState.Error("Failed")
        assertNull(old.cause)
        assertEquals("Failed", old.message)
    }

    @Test
    fun `display shows plain words`() {
        assertEquals("Empty", JsonNull.display())
        assertEquals("Empty", JsonPrimitive("").display())
        assertEquals("Empty", (null as JsonPrimitive?).display())
        assertEquals(
            "Album artist: Caravan Palace, Track: 3",
            JsonObject(mapOf("albumartist" to JsonPrimitive("Caravan Palace"), "tracknumber" to JsonPrimitive(3))).display(),
        )
    }

    @Test
    fun `field labels are readable`() {
        assertEquals("Title", fieldLabel("title"))
        assertEquals("Album artist", fieldLabel("albumartist"))
        assertEquals("Album artist", fieldLabel("album_artist"))
        assertEquals("Year", fieldLabel("date"))
        assertEquals("Disc", fieldLabel("discnumber"))
        assertEquals("Release type", fieldLabel("release_type"))
        assertEquals("Music brainz id", fieldLabel("musicBrainzId"))
    }
}
