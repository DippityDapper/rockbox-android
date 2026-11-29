package app.dippd.rockbox.quarry.ui

import app.dippd.rockbox.quarry.api.SuggestionEntryOut

object SuggestionSelection {
    fun initial(entries: List<SuggestionEntryOut>): Set<Int> {
        val picked = mutableSetOf<Int>()
        val fields = mutableSetOf<String>()
        entries.forEachIndexed { i, e ->
            if (e.selected && fields.add(e.field)) picked += i
        }
        return picked
    }

    fun toggle(entries: List<SuggestionEntryOut>, checked: Set<Int>, index: Int): Set<Int> {
        if (index in checked) return checked - index
        val field = entries[index].field
        val sameField = entries.indices.filter { entries[it].field == field }.toSet()
        return (checked - sameField) + index
    }

    fun merge(old: Set<Int>, oldCount: Int, entries: List<SuggestionEntryOut>): Set<Int> {
        val kept = old.filter { it < entries.size }.toMutableSet()
        val fields = kept.map { entries[it].field }.toMutableSet()
        for (i in oldCount until entries.size) {
            if (entries[i].selected && fields.add(entries[i].field)) kept += i
        }
        return kept
    }
}
