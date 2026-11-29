package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.parseApiError
import app.dippd.rockbox.quarry.api.QJson as AppJson
import app.dippd.rockbox.quarry.api.AiSettingsPatch
import app.dippd.rockbox.quarry.api.ApplyRequest
import app.dippd.rockbox.quarry.api.DownloadRequest
import app.dippd.rockbox.quarry.api.EvalOut
import app.dippd.rockbox.quarry.api.JobListOut
import app.dippd.rockbox.quarry.api.JobOut
import app.dippd.rockbox.quarry.api.MeOut
import app.dippd.rockbox.quarry.api.SearchOut
import app.dippd.rockbox.quarry.api.SuggestionOut
import app.dippd.rockbox.quarry.api.TokenPair
import app.dippd.rockbox.quarry.api.UpdateStartedOut
import app.dippd.rockbox.quarry.api.UpdaterStatusOut
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicModelsTest {
    private val json = AppJson

    @Test
    fun `token pair decodes with Subsonic credentials`() {
        val t = json.decodeFromString(
            TokenPair.serializer(),
            """{"access_token":"a.b.c","access_expires_at":1800000000,"refresh_token":"dmr_x","token_type":"Bearer",
               "user":{"id":"u1","username":"alice","is_admin":true},
               "subsonic":{"username":"alice","salt":"c19b2d","token":"26719a1196d2a940705a59634eb18eab"}}""",
        )
        assertEquals("dmr_x", t.refreshToken)
        assertTrue(t.user.isAdmin)
        assertEquals("c19b2d", t.subsonic!!.salt)
    }

    @Test
    fun `token pair without subsonic still decodes (nullable in the schema)`() {
        val t = json.decodeFromString(
            TokenPair.serializer(),
            """{"access_token":"a","access_expires_at":1,"refresh_token":"r","user":{"id":"u1","username":"alice","is_admin":false},"subsonic":null}""",
        )
        assertNull(t.subsonic)
    }

    @Test
    fun `me decodes libraries`() {
        val me = json.decodeFromString(
            MeOut.serializer(),
            """{"user":{"id":"u1","username":"alice","is_admin":false},
               "libraries":[{"id":1,"name":"Music Library","writable":false,"managed":false},
                            {"id":3,"name":"alice","writable":true,"managed":true}],
               "ai_mode":"when_unsure","sources":["youtube_music","youtube","soundcloud"]}""",
        )
        assertEquals(listOf(3), me.libraries.filter { it.writable }.map { it.id })
    }

    @Test
    fun `search results decode with defaults and per-source errors`() {
        val out = json.decodeFromString(
            SearchOut.serializer(),
            """{"results":[
                 {"source":"soundcloud","kind":"song","id":"123","url":"https://soundcloud.com/a/b","title":"B",
                  "artists":["A"],"duration":212.5,"snippet":true,"in_library":[3],"future_field":"ignored"},
                 {"source":"youtube_music","kind":"album","id":"MPREb_x","url":"https://music.youtube.com/browse/MPREb_x",
                  "title":"An Album","track_count":12}
               ],
               "errors":{"youtube":"HTTP 429"}}""",
        )
        val (sc, album) = out.results
        assertTrue(sc.snippet)
        assertEquals(listOf(3), sc.inLibrary)
        assertFalse(album.snippet)
        assertTrue(album.inLibrary.isEmpty())
        assertTrue(album.isCollection)
        assertEquals(12, album.trackCount)
        assertEquals("HTTP 429", out.errors["youtube"])
    }

    @Test
    fun `job decodes, including playlist progress and missing optionals`() {
        val list = json.decodeFromString(
            JobListOut.serializer(),
            """{"items":[
                 {"id":"j1","kind":"track","status":"running","stage":"downloading","progress":0.42,"speed":1048576.0,
                  "eta":12,"url":"https://youtu.be/x","target":"library","library_id":3,"suggestions_pending":0,
                  "create_playlist":false,"file_available":false,"parent_id":null,"playlist":null},
                 {"id":"j2","kind":"playlist","status":"done","url":"https://youtube.com/playlist?list=PL1","target":"library",
                  "playlist":{"title":"Mix","uploader":"me","total":10,"done":9,"failed":1},"navidrome_playlist_id":"pl9"},
                 {"id":"j3","kind":"track","status":"done","url":"u","target":"device","file_available":true,
                  "navidrome_song_id":null,"suggestion_id":"s1","suggestions_pending":3}
               ],"total":3}""",
        )
        val (running, playlist, device) = list.items
        assertTrue(running.isActive)
        assertEquals(0.42, running.progress!!, 1e-9)
        assertEquals(9, playlist.playlist!!.done)
        assertEquals("pl9", playlist.navidromePlaylistId)
        assertFalse(playlist.isActive)
        assertTrue(device.fileAvailable)
        assertEquals(3, device.suggestionsPending)
        assertTrue(device.children.isEmpty())
    }

    @Test
    fun `job detail decodes children`() {
        val job = json.decodeFromString(
            JobOut.serializer(),
            """{"id":"p","kind":"playlist","status":"running","url":"u","target":"library",
               "children":[{"id":"c1","parent_id":"p","kind":"track","status":"done","url":"u1","target":"library","position":0}]}""",
        )
        assertEquals("p", job.children.single().parentId)
    }

    @Test
    fun `suggestion entries keep any-typed values as JSON`() {
        val s = json.decodeFromString(
            SuggestionOut.serializer(),
            """{"id":"s1","library_id":3,"file_name":"x.m4a","origin":"download","status":"pending","created_at":1.5,
               "ai_status":"running",
               "fields":[
                 {"field":"artist","current":"CaravanPalace","suggested":"Caravan Palace","source":"alias","confidence":0.9,
                  "verified":true,"selected":true,"also":{"artists":["Caravan Palace"]}},
                 {"field":"artist","current":"CaravanPalace","suggested":"Caravan Palace feat. X","source":"ai","confidence":0.4,
                  "verified":false},
                 {"field":"tracknumber","current":null,"suggested":3,"source":"youtube_music","confidence":0.8}
               ]}""",
        )
        assertEquals(3, s.fields.size)
        assertEquals("Caravan Palace", s.fields[0].suggested!!.jsonPrimitive.content)
        assertTrue(s.fields[0].also["artists"] is JsonArray)
        assertFalse(s.fields[1].verified)
        assertFalse(s.fields[1].selected)
        assertEquals(JsonPrimitive(3), s.fields[2].suggested)
    }

    @Test
    fun `apply without choices sends an empty object`() {
        assertEquals("{}", json.encodeToString(ApplyRequest.serializer(), ApplyRequest()))
        assertEquals("""{"choices":[0,2]}""", json.encodeToString(ApplyRequest.serializer(), ApplyRequest(listOf(0, 2))))
    }

    @Test
    fun `download request leaves out nulls and keeps defaults`() {
        val body = json.encodeToString(DownloadRequest.serializer(), DownloadRequest(url = "https://youtu.be/x", target = "device", createPlaylist = false))
        assertEquals("""{"url":"https://youtu.be/x","target":"device","create_playlist":false}""", body)
    }

    @Test
    fun `ai settings patch only contains what changed`() {
        assertEquals("""{"mode":"every_song"}""", json.encodeToString(AiSettingsPatch.serializer(), AiSettingsPatch(mode = "every_song")))
        assertEquals("""{"api_key":""}""", json.encodeToString(AiSettingsPatch.serializer(), AiSettingsPatch(apiKey = "")))
    }

    @Test
    fun `ytdlp status decodes UpdaterStatusOut`() {
        val s = json.decodeFromString(
            UpdaterStatusOut.serializer(),
            """{"config":{"enabled":true,"channel":"nightly","interval_hours":6,"deno_interval_hours":168},
               "ytdlp":{"version":"2026.11.25.233412","last_check":{"id":7,"component":"yt-dlp","checked_at":1.0,
                        "from_version":"a","to_version":"b","result":"updated","message":"a -> b"}},
               "deno":{"version":"2.5.0","last_check":null},
               "history":[{"id":7,"component":"yt-dlp","checked_at":1.0,"from_version":"a","to_version":"b","result":"updated","message":"a -> b"}],
               "running":true}""",
        )
        assertEquals("updated", s.ytdlp.lastCheck!!.result)
        assertNull(s.deno.lastCheck)
        assertEquals(6, s.config.intervalHours)
        assertTrue(s.running)
    }

    @Test
    fun `update now answers 202 started or already_running`() {
        val started = json.decodeFromString(UpdateStartedOut.serializer(), """{"component":"yt-dlp","status":"already_running"}""")
        assertEquals("already_running", started.status)
        assertEquals("started", json.decodeFromString(UpdateStartedOut.serializer(), """{"component":"deno"}""").status)
    }

    @Test
    fun `eval run decodes the summary`() {
        val run = json.decodeFromString(
            EvalOut.serializer(),
            """{"id":"e1","provider":"ollama","model":"qwen3:1.7b","status":"done","progress":1,
               "report":{"summary":{"provider":"ollama","model":"qwen3:1.7b","cases":40,"errors":1,
                 "accuracy":{"artist":0.95,"featured":0.8,"title":0.9,"remixer":1.0,"version_type":0.85,"album":0.5},
                 "all_fields_right":0.4,"rejected_by_checks":3,"invented_album_ids":0,"seconds_per_song":2.31},
                 "results":[{"id":"x"}]},
               "error":null,"created_at":1.0,"finished_at":2.0}""",
        )
        val summary = run.report!!.summary!!
        assertEquals(0.95, summary.accuracy.getValue("artist"), 1e-9)
        assertEquals(3, summary.rejectedByChecks)
        assertEquals(2.31, summary.secondsPerSong!!, 1e-9)
    }

    @Test
    fun `error bodies become ApiException with code and message`() {
        val e = parseApiError(409, """{"error":{"code":"already_decided","message":"this suggestion is already applied"}}""")
        assertEquals("already_decided", e.code)
        assertEquals("this suggestion is already applied", e.message)

        val v = parseApiError(422, """{"error":{"code":"invalid_request","message":"request is invalid","details":[{"field":"q","message":"Field required"}]}}""")
        assertEquals("request is invalid (q: Field required)", v.message)

        val limited = parseApiError(429, """{"error":{"code":"too_many_attempts","message":"too many failed logins, try again later","retry_after":300}}""")
        assertEquals(300, limited.retryAfterSeconds)

        val nullDetails = parseApiError(404, """{"error":{"code":"not_found","message":"song not found","details":null,"retry_after":null}}""")
        assertEquals("song not found", nullDetails.message)

        val html = parseApiError(502, "<html>Bad Gateway</html>", "HTTP 502 Bad Gateway")
        assertEquals("http_502", html.code)
        assertEquals("HTTP 502 Bad Gateway", html.message)
    }
}
