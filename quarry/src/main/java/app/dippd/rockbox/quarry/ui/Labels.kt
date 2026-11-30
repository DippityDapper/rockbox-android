package app.dippd.rockbox.quarry.ui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

fun readable(raw: String): String = raw.replace('_', ' ').trim().replaceFirstChar { it.uppercase() }

private val FIELD_LABELS = mapOf(
    "title" to "Title",
    "artist" to "Artist",
    "artists" to "Artists",
    "album" to "Album",
    "albumartist" to "Album artist",
    "genre" to "Genre",
    "date" to "Year",
    "year" to "Year",
    "tracknumber" to "Track",
    "discnumber" to "Disc",
    "compilation" to "Compilation",
    "composer" to "Composer",
    "cover" to "Cover",
)

fun fieldLabel(field: String): String = FIELD_LABELS[field.lowercase()] ?: readable(field)

private val ENTRY_SOURCES = mapOf(
    "ai" to "AI",
    "alias" to "Learned",
    "platform" to "Site",
    "title" to "From title",
    "uploader" to "Uploader",
    "current" to "Current tags",
    "rule" to "Rules",
    "rules" to "Rules",
    "user" to "Person",
    "musicbrainz" to "MusicBrainz",
)

fun entrySourceLabel(source: String): String = ENTRY_SOURCES[source] ?: providerNames[source] ?: readable(source)

private val ORIGINS = mapOf(
    "download" to "Download",
    "cleanup" to "Cleanup",
    "manual" to "Requested",
    "merge" to "Merge",
)

fun originLabel(origin: String): String = ORIGINS[origin] ?: readable(origin)

val SUGGESTION_STATUSES = listOf("pending", "applied", "partially_applied", "dismissed", "obsolete", "all")

fun suggestionStatusLabel(status: String): String = when (status) {
    "pending" -> "Pending"
    "applied" -> "Applied"
    "partially_applied" -> "Partly applied"
    "dismissed" -> "Ignored"
    "obsolete" -> "Outdated"
    "all" -> "All"
    else -> readable(status)
}

fun jobStatusLabel(status: String): String = when (status) {
    "done" -> "Done"
    "failed" -> "Failed"
    "running" -> "Downloading"
    "queued" -> "Queued"
    "cancelled" -> "Cancelled"
    else -> readable(status)
}

fun errorKindLabel(kind: String?): String? = when (kind) {
    "drm" -> "Protected"
    "auth" -> "Needs a login"
    "unavailable" -> "Unavailable"
    "network" -> "Network problem"
    else -> null
}

val AI_PROVIDERS = listOf("ollama", "openai_compatible", "anthropic")
val AI_MODES = listOf("off", "when_unsure", "every_song")

fun aiProviderLabel(provider: String): String = when (provider) {
    "ollama" -> "Ollama"
    "openai_compatible" -> "OpenAI-compatible"
    "anthropic" -> "Anthropic"
    else -> readable(provider)
}

fun aiModeLabel(mode: String): String = when (mode) {
    "off" -> "Off"
    "when_unsure" -> "When unsure"
    "every_song" -> "Every song"
    else -> readable(mode)
}

fun fixesSuggested(n: Int): String = if (n == 1) "1 fix suggested" else "$n fixes suggested"

fun tagsApplied(n: Int): String = if (n == 1) "Applied 1 tag" else "Applied $n tags"

fun artistsParam(names: List<String>): String =
    names.map { it.replace(',', ' ').replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")

fun JsonElement?.tagText(): String = when (this) {
    null, JsonNull -> "Empty"
    is JsonPrimitive -> content.ifBlank { "Empty" }
    is JsonArray -> joinToString(", ") { it.tagText() }.ifEmpty { "Empty" }
    is JsonObject -> entries.joinToString(", ") { "${fieldLabel(it.key)}: ${it.value.tagText()}" }
}
