package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.SuggestionEntryOut
import app.dippd.rockbox.quarry.ui.SuggestionSelection
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class SuggestionSelectionTest {
    private fun entry(field: String, selected: Boolean = false) =
        SuggestionEntryOut(field = field, suggested = JsonPrimitive("x"), source = "rule", confidence = 0.9, selected = selected)

    private val entries = listOf(
        entry("artist", selected = true),
        entry("artist"),
        entry("title", selected = true),
        entry("album"),
    )

    @Test
    fun `starts from the pre-ticked entries`() {
        assertEquals(setOf(0, 2), SuggestionSelection.initial(entries))
    }

    @Test
    fun `only the first pre-ticked entry per field is used`() {
        val twice = listOf(entry("artist", true), entry("artist", true))
        assertEquals(setOf(0), SuggestionSelection.initial(twice))
    }

    @Test
    fun `ticking an alternative unticks the other entry of that field`() {
        assertEquals(setOf(1, 2), SuggestionSelection.toggle(entries, setOf(0, 2), 1))
    }

    @Test
    fun `unticking and ticking other fields`() {
        assertEquals(setOf(2), SuggestionSelection.toggle(entries, setOf(0, 2), 0))
        assertEquals(setOf(0, 2, 3), SuggestionSelection.toggle(entries, setOf(0, 2), 3))
    }

    @Test
    fun `merge keeps user ticks and pre-ticks only new fields`() {
        val withAi = entries + entry("artist", selected = true) + entry("remixer", selected = true)
        assertEquals(setOf(1, 2, 5), SuggestionSelection.merge(setOf(1, 2), oldCount = 4, entries = withAi))
    }
}
