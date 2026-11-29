package app.dippd.rockbox.quarry.data

import app.dippd.rockbox.quarry.api.JobOut
import app.dippd.rockbox.quarry.api.ModelPullEvent
import app.dippd.rockbox.quarry.api.UpdateRecordOut
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

sealed interface ServerEvent {
    data class Hello(val user: String?) : ServerEvent

    data object Ping : ServerEvent

    data class Job(val job: JobOut) : ServerEvent

    data class Suggestion(val data: SuggestionChanged) : ServerEvent

    data class Update(val record: UpdateRecordOut) : ServerEvent

    data class ModelPull(val progress: ModelPullEvent) : ServerEvent

    data class AiEval(val data: AiEvalProgress) : ServerEvent

    data class Cleanup(val data: JsonElement) : ServerEvent

    data class Room(val room: app.dippd.rockbox.quarry.api.RoomOut) : ServerEvent

    data class RoomClosed(val room: app.dippd.rockbox.quarry.api.RoomOut) : ServerEvent

    data class ClientUpdate(val release: app.dippd.rockbox.quarry.api.ClientReleaseOut) : ServerEvent

    data class Unknown(val name: String, val data: String) : ServerEvent
}

@Serializable
data class SuggestionChanged(
    val id: String,
    val status: String? = null,
    @SerialName("ai_status") val aiStatus: String? = null,
        @SerialName("job_id") val jobId: String? = null,
    @SerialName("library_id") val libraryId: Int? = null,
)

@Serializable
data class AiEvalProgress(
    val id: String,
        val status: String? = null,
        val progress: Double? = null,
)

@Serializable
private data class HelloData(val user: String? = null)

fun parseServerEvent(name: String?, data: String, json: Json): ServerEvent = runCatching {
    when (name) {
        "hello" -> ServerEvent.Hello(json.decodeFromString(HelloData.serializer(), data).user)
        "ping" -> ServerEvent.Ping
        "job" -> ServerEvent.Job(json.decodeFromString(JobOut.serializer(), data))
        "suggestion" -> ServerEvent.Suggestion(json.decodeFromString(SuggestionChanged.serializer(), data))
        "update" -> ServerEvent.Update(json.decodeFromString(UpdateRecordOut.serializer(), data))
        "model_pull" -> ServerEvent.ModelPull(json.decodeFromString(ModelPullEvent.serializer(), data))
        "ai_eval" -> ServerEvent.AiEval(json.decodeFromString(AiEvalProgress.serializer(), data))
        "cleanup" -> ServerEvent.Cleanup(json.parseToJsonElement(data))
        "room" -> ServerEvent.Room(json.decodeFromString(app.dippd.rockbox.quarry.api.RoomOut.serializer(), data))
        "room_closed" -> ServerEvent.RoomClosed(json.decodeFromString(app.dippd.rockbox.quarry.api.RoomOut.serializer(), data))
        "client_update" -> ServerEvent.ClientUpdate(json.decodeFromString(app.dippd.rockbox.quarry.api.ClientReleaseOut.serializer(), data))
        else -> ServerEvent.Unknown(name ?: "message", data)
    }
}.getOrElse { ServerEvent.Unknown(name ?: "message", data) }
