package app.dippd.rockbox.quarry.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class UpdaterStatusOut(
    val config: UpdaterConfigOut = UpdaterConfigOut(),
    val ytdlp: ComponentStatusOut = ComponentStatusOut(),
    val deno: ComponentStatusOut = ComponentStatusOut(),
        val history: List<UpdateRecordOut> = emptyList(),
        val running: Boolean = false,
)

@Serializable
data class UpdaterConfigOut(
    val enabled: Boolean = true,
        val channel: String = "nightly",
    @SerialName("interval_hours") val intervalHours: Int? = null,
    @SerialName("deno_interval_hours") val denoIntervalHours: Int? = null,
)

@Serializable
data class ComponentStatusOut(
    val version: String? = null,
    @SerialName("last_check") val lastCheck: UpdateRecordOut? = null,
)

@Serializable
data class UpdateRecordOut(
        val component: String? = null,
        val result: String? = null,
    val message: String? = null,
    @SerialName("from_version") val fromVersion: String? = null,
    @SerialName("to_version") val toVersion: String? = null,
    @SerialName("checked_at") val checkedAt: Double? = null,
)

@Serializable
data class UpdateNowRequest(
        val component: String = "yt-dlp",
        val force: Boolean = false,
)

@Serializable
data class UpdateStartedOut(
    val component: String,
        val status: String = "started",
)

@Serializable
data class CookiesOut(
    val youtube: CookieStatusOut = CookieStatusOut(),
    @SerialName("soundcloud_token") val soundcloudToken: Boolean = false,
)

@Serializable
data class CookieStatusOut(
    val present: Boolean = false,
        @SerialName("updated_at") val updatedAt: Double? = null,
        @SerialName("uploaded_at") val uploadedAt: Double? = null,
)

@Serializable
data class AiSettingsOut(
        val provider: String = "ollama",
    val model: String = "",
    @SerialName("base_url") val baseUrl: String? = null,
        val mode: String = "off",
    @SerialName("timeout_s") val timeoutS: Int? = null,
    @SerialName("daily_cloud_cap") val dailyCloudCap: Int? = null,
    @SerialName("keep_alive") val keepAlive: String? = null,
    @SerialName("num_ctx") val numCtx: Int? = null,
        @SerialName("api_keys") val apiKeys: Map<String, Boolean> = emptyMap(),
)

@Serializable
data class AiSettingsPatch(
    val provider: String? = null,
    val model: String? = null,
    @SerialName("base_url") val baseUrl: String? = null,
    val mode: String? = null,
    @SerialName("timeout_s") val timeoutS: Int? = null,
    @SerialName("daily_cloud_cap") val dailyCloudCap: Int? = null,
    @SerialName("keep_alive") val keepAlive: String? = null,
    @SerialName("num_ctx") val numCtx: Int? = null,
        @SerialName("api_key") val apiKey: String? = null,
)

@Serializable
data class ModelsOut(
    val reachable: Boolean = false,
    val error: String? = null,
    val models: List<LocalModelOut> = emptyList(),
        val loaded: List<LoadedModelOut> = emptyList(),
)

@Serializable
data class LocalModelOut(
    val name: String? = null,
        val size: Long? = null,
        val parameters: String? = null,
        val quantization: String? = null,
)

@Serializable
data class LoadedModelOut(
    val name: String? = null,
    val size: Long? = null,
    @SerialName("size_vram") val sizeVram: Long? = null,
        @SerialName("expires_at") val expiresAt: String? = null,
)

@Serializable
data class ModelPullRequest(val name: String)

@Serializable
data class PullStartedOut(val model: String, val status: String = "pulling")

@Serializable
data class ModelPullEvent(
    val model: String,
    val status: String? = null,
    val total: Long? = null,
    val completed: Long? = null,
    val progress: Double? = null,
    val error: String? = null,
)

@Serializable
data class EvalRequest(
    val provider: String? = null,
    val model: String? = null,
    @SerialName("base_url") val baseUrl: String? = null,
        val limit: Int? = null,
)

@Serializable
data class EvalOut(
    val id: String,
    val provider: String? = null,
    val model: String? = null,
        val status: String = "running",
        val progress: Double? = null,
    val report: EvalReport? = null,
    val error: String? = null,
    @SerialName("created_at") val createdAt: Double? = null,
    @SerialName("finished_at") val finishedAt: Double? = null,
)

@Serializable
data class EvalReport(
    val summary: EvalSummary? = null,
        val results: List<JsonElement> = emptyList(),
)

@Serializable
data class EvalSummary(
    val provider: String? = null,
    val model: String? = null,
    val cases: Int = 0,
    val errors: Int = 0,
        val accuracy: Map<String, Double> = emptyMap(),
    @SerialName("all_fields_right") val allFieldsRight: Double? = null,
        @SerialName("rejected_by_checks") val rejectedByChecks: Int = 0,
    @SerialName("invented_album_ids") val inventedAlbumIds: Int = 0,
    @SerialName("seconds_per_song") val secondsPerSong: Double? = null,
)

@Serializable
data class EvalListOut(val items: List<EvalOut> = emptyList())
