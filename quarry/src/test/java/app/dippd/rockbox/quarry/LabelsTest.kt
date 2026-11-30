package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.ui.SUGGESTION_STATUSES
import app.dippd.rockbox.quarry.ui.aiModeLabel
import app.dippd.rockbox.quarry.ui.aiProviderLabel
import app.dippd.rockbox.quarry.ui.artistsParam
import app.dippd.rockbox.quarry.ui.entrySourceLabel
import app.dippd.rockbox.quarry.ui.errorKindLabel
import app.dippd.rockbox.quarry.ui.fieldLabel
import app.dippd.rockbox.quarry.ui.fixesSuggested
import app.dippd.rockbox.quarry.ui.jobStatusLabel
import app.dippd.rockbox.quarry.ui.originLabel
import app.dippd.rockbox.quarry.ui.suggestionStatusLabel
import app.dippd.rockbox.quarry.ui.tagText
import app.dippd.rockbox.quarry.ui.tagsApplied
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LabelsTest {
    @Test
    fun pluralsAreRight() {
        assertEquals("1 fix suggested", fixesSuggested(1))
        assertEquals("2 fixes suggested", fixesSuggested(2))
        assertEquals("Applied 1 tag", tagsApplied(1))
        assertEquals("Applied 3 tags", tagsApplied(3))
    }

    @Test
    fun artistNamesWithCommasStayOneArtist() {
        assertEquals("Tyler The Creator,Björk", artistsParam(listOf("Tyler, The Creator", "Björk", " ", "Björk")))
        assertEquals("", artistsParam(emptyList()))
    }

    @Test
    fun rawKeysBecomeWords() {
        assertEquals("Album artist", fieldLabel("albumartist"))
        assertEquals("Year", fieldLabel("date"))
        assertEquals("Track", fieldLabel("tracknumber"))
        assertEquals("Disc", fieldLabel("discnumber"))
        assertEquals("Mood", fieldLabel("mood"))
        assertEquals("AI", entrySourceLabel("ai"))
        assertEquals("Rules", entrySourceLabel("rule"))
        assertEquals("Download", originLabel("download"))
        assertEquals("Something new", originLabel("something_new"))
        assertEquals(listOf("Pending", "Applied", "Partly applied", "Ignored", "Outdated", "All"), SUGGESTION_STATUSES.map { suggestionStatusLabel(it) })
        assertEquals(listOf("Done", "Failed", "Downloading", "Queued", "Cancelled"), listOf("done", "failed", "running", "queued", "cancelled").map { jobStatusLabel(it) })
        assertEquals("OpenAI-compatible", aiProviderLabel("openai_compatible"))
        assertEquals("When unsure", aiModeLabel("when_unsure"))
    }

    @Test
    fun onlyErrorKindsPeopleUnderstandGetATag() {
        assertEquals("Protected", errorKindLabel("drm"))
        assertEquals("Needs a login", errorKindLabel("auth"))
        assertNull(errorKindLabel("extractor"))
        assertNull(errorKindLabel("other"))
        assertNull(errorKindLabel(null))
    }

    @Test
    fun tagValuesReadNaturally() {
        assertEquals("Empty", null.tagText())
        assertEquals("Empty", JsonNull.tagText())
        assertEquals("Empty", JsonPrimitive("").tagText())
        assertEquals("A, B", JsonArray(listOf(JsonPrimitive("A"), JsonPrimitive("B"))).tagText())
        assertEquals("Album artist: X, Year: 1999", JsonObject(mapOf("albumartist" to JsonPrimitive("X"), "date" to JsonPrimitive(1999))).tagText())
    }
}
