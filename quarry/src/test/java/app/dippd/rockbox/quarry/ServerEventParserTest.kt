package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.QJson as AppJson
import app.dippd.rockbox.quarry.data.DeviceSaver
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.quarry.data.parseServerEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerEventParserTest {
    private fun parse(name: String?, data: String) = parseServerEvent(name, data, AppJson)

    @Test
    fun `hello and ping`() {
        assertEquals(ServerEvent.Hello("alice"), parse("hello", """{"user":"alice"}"""))
        assertEquals(ServerEvent.Ping, parse("ping", "{}"))
    }

    @Test
    fun `job event carries a full job`() {
        val e = parse("job", """{"id":"j1","kind":"track","status":"running","stage":"downloading","progress":0.5,"url":"u","target":"library"}""")
        e as ServerEvent.Job
        assertEquals("downloading", e.job.stage)
    }

    @Test
    fun `suggestion event`() {
        val e = parse("suggestion", """{"id":"s1","status":"pending","ai_status":"done","job_id":"j1","library_id":3}""") as ServerEvent.Suggestion
        assertEquals("done", e.data.aiStatus)
        assertEquals("j1", e.data.jobId)
        assertEquals(3, e.data.libraryId)
    }

    @Test
    fun `admin events`() {
        val pull = parse("model_pull", """{"model":"qwen3:4b","status":"pulling abc","total":2000,"completed":500,"progress":0.25}""") as ServerEvent.ModelPull
        assertEquals(500L, pull.progress.completed)
        assertEquals(0.25, pull.progress.progress!!, 1e-9)
        val update = parse("update", """{"component":"yt-dlp","from_version":"a","to_version":"b","result":"updated","message":"a -> b","checked_at":1.0}""") as ServerEvent.Update
        assertEquals("yt-dlp", update.record.component)
        assertEquals("updated", update.record.result)
        val eval = parse("ai_eval", """{"id":"e1","status":"running","progress":0.4}""") as ServerEvent.AiEval
        assertEquals("running", eval.data.status)
        assertEquals(0.4, eval.data.progress!!, 1e-9)
        assertTrue(parse("cleanup", """{"id":"c","done":1,"total":9}""") is ServerEvent.Cleanup)
    }

    @Test
    fun `unknown names and broken data never throw`() {
        assertEquals(ServerEvent.Unknown("brand_new", "{}"), parse("brand_new", "{}"))
        assertEquals(ServerEvent.Unknown("job", "not json"), parse("job", "not json"))
        assertEquals(ServerEvent.Unknown("message", "x"), parse(null, "x"))
    }

    @Test
    fun `content disposition file names`() {
        assertEquals("a b.m4a", DeviceSaver.fileNameFrom("""attachment; filename="x.m4a"; filename*=utf-8''a%20b.m4a"""))
        assertEquals("Song.opus", DeviceSaver.fileNameFrom("""attachment; filename="Song.opus""""))
        assertEquals(null, DeviceSaver.fileNameFrom(null))
    }

    @Test
    fun clientUpdateCarriesTheNewVersion() {
        val e = parse("client_update", """{"app":"Rockbox","repo":"o/r","version":"0.1.7","tag":"v0.1.7","url":"https://example.org/r","published_at":"2026-11-29T20:00:00Z"}""")
        e as ServerEvent.ClientUpdate
        assertEquals("0.1.7", e.release.version)
        assertEquals("v0.1.7", e.release.tag)
        assertEquals(ServerEvent.Unknown("client_update", "{}"), parse("client_update", "{}"))
    }
}
