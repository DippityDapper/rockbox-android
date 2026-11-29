package app.dippd.rockbox.quarry.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class HealthOut(
    val ok: Boolean = false,
    @SerialName("navidrome_url") val navidromeUrl: String? = null,
)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
        val device: String? = null,
)

@Serializable
data class RefreshRequest(@SerialName("refresh_token") val refreshToken: String)

@Serializable
data class TokenPair(
    @SerialName("access_token") val accessToken: String,
        @SerialName("access_expires_at") val accessExpiresAt: Long,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("token_type") val tokenType: String = "Bearer",
    val user: UserOut,
        val subsonic: SubsonicCredentials? = null,
)

@Serializable
data class NewSessionRequest(val device: String? = null)

@Serializable
data class SessionOut(
    val id: String,
    val device: String? = null,
    @SerialName("created_at") val createdAt: Double,
    @SerialName("last_used_at") val lastUsedAt: Double? = null,
    @SerialName("expires_at") val expiresAt: Double,
        val current: Boolean = false,
)

@Serializable
data class UserOut(
    val id: String,
    val username: String,
    @SerialName("is_admin") val isAdmin: Boolean,
)

@Serializable
data class LibraryOut(
    val id: Int,
    val name: String,
        val writable: Boolean,
    val managed: Boolean,
)

@Serializable
data class MeOut(
    val user: UserOut,
    val libraries: List<LibraryOut>,
    @SerialName("ai_mode") val aiMode: String,
        val sources: List<String>,
)

@Serializable
data class SearchOut(
    val results: List<SearchResultOut>,
        val errors: Map<String, String> = emptyMap(),
)

@Serializable
data class SearchResultOut(
        val source: String,
        val kind: String,
    val id: String,
    val url: String,
    val title: String,
    val artists: List<String> = emptyList(),
    val album: String? = null,
        val duration: Double? = null,
    val thumbnail: String? = null,
    val uploader: String? = null,
    val year: Int? = null,
        val snippet: Boolean = false,
        @SerialName("in_library") val inLibrary: List<Int> = emptyList(),
        val unplayable: String? = null,
    @SerialName("track_count") val trackCount: Int? = null,
) {
    val isCollection: Boolean get() = kind == "album" || kind == "playlist"
}

@Serializable
data class ResolveOut(
        val kind: String,
    val track: SearchResultOut? = null,
    val title: String? = null,
    val uploader: String? = null,
    val url: String? = null,
    val entries: List<SearchResultOut> = emptyList(),
)

@Serializable
data class DownloadRequest(
        val url: String? = null,
        val source: String? = null,
    val id: String? = null,
        @SerialName("library_id") val libraryId: Int? = null,
        val target: String = "library",
        @SerialName("create_playlist") val createPlaylist: Boolean = true,
)

@Serializable
data class JobOut(
    val id: String,
    @SerialName("parent_id") val parentId: String? = null,
        val kind: String,
        val status: String,
        val stage: String? = null,
        val progress: Double? = null,
        val speed: Double? = null,
        val eta: Double? = null,
    val title: String? = null,
    val artist: String? = null,
    val source: String? = null,
    val url: String,
    @SerialName("library_id") val libraryId: Int? = null,
    val target: String,
    val error: String? = null,
        @SerialName("error_kind") val errorKind: String? = null,
    @SerialName("created_at") val createdAt: Double? = null,
    @SerialName("started_at") val startedAt: Double? = null,
    @SerialName("finished_at") val finishedAt: Double? = null,
        @SerialName("navidrome_song_id") val navidromeSongId: String? = null,
    @SerialName("suggestion_id") val suggestionId: String? = null,
    val position: Int? = null,
    val username: String? = null,
    @SerialName("ytdlp_version") val ytdlpVersion: String? = null,
    @SerialName("expires_at") val expiresAt: Double? = null,
    @SerialName("create_playlist") val createPlaylist: Boolean = false,
    @SerialName("file_name") val fileName: String? = null,
        @SerialName("file_available") val fileAvailable: Boolean = false,
        @SerialName("suggestions_pending") val suggestionsPending: Int = 0,
        val playlist: PlaylistProgress? = null,
        @SerialName("navidrome_playlist_id") val navidromePlaylistId: String? = null,
    val warning: String? = null,
        val children: List<JobOut> = emptyList(),
) {
    val isActive: Boolean get() = status == "queued" || status == "running"
    val canRetry: Boolean get() = status == "failed" || status == "cancelled"
}

@Serializable
data class PlaylistProgress(
    val title: String? = null,
    val uploader: String? = null,
    val total: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
)

@Serializable
data class JobListOut(val items: List<JobOut>, val total: Int)

@Serializable
data class TagsOut(
    val id: String,
    @SerialName("library_id") val libraryId: Int? = null,
        val tags: JsonObject,
    val writable: Boolean? = null,
        @SerialName("change_id") val changeId: String? = null,
)

@Serializable
data class TagsPatch(
        val tags: Map<String, JsonElement>,
)

@Serializable
data class SuggestionOut(
    val id: String,
    @SerialName("library_id") val libraryId: Int? = null,
    @SerialName("file_name") val fileName: String,
    @SerialName("song_id") val songId: String? = null,
    @SerialName("job_id") val jobId: String? = null,
    @SerialName("scan_id") val scanId: String? = null,
    @SerialName("group_key") val groupKey: String? = null,
        val origin: String,
        val status: String,
    val fields: List<SuggestionEntryOut>,
        @SerialName("ai_status") val aiStatus: String? = null,
    @SerialName("ai_error") val aiError: String? = null,
    @SerialName("raw_title") val rawTitle: String? = null,
    val uploader: String? = null,
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("created_at") val createdAt: Double,
    @SerialName("decided_at") val decidedAt: Double? = null,
    @SerialName("decided_by") val decidedBy: String? = null,
)

@Serializable
data class SuggestionEntryOut(
    val field: String,
    val current: JsonElement? = null,
    val suggested: JsonElement? = null,
        val source: String,
        val confidence: Double,
        val verified: Boolean = true,
        val selected: Boolean = false,
    val note: String? = null,
        val also: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class SuggestionListOut(val items: List<SuggestionOut>, val total: Int)

@Serializable
data class ApplyRequest(
        val choices: List<Int>? = null,
)

@Serializable
data class ApplyOut(
    val id: String,
    val status: String,
        @SerialName("change_id") val changeId: String? = null,
    val applied: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class UndoOut(val id: String, val undone: Boolean)

@Serializable
data class DeletedSongOut(
    val id: String,
    val title: String? = null,
    @SerialName("library_id") val libraryId: Int? = null,
)

@Serializable
data class ErrorOut(val error: ErrorBody)

@Serializable
data class ErrorBody(
        val code: String,
        val message: String,
        val details: List<ErrorDetail>? = null,
        @SerialName("retry_after") val retryAfter: Int? = null,
)

@Serializable
data class ErrorDetail(val field: String, val message: String)

@Serializable
data class FeaturesOut(
    @SerialName("server_name") val serverName: String = "",
    val version: String = "",
    @SerialName("downloads_enabled") val downloadsEnabled: Boolean = true,
    @SerialName("sources_enabled") val sourcesEnabled: List<String> = emptyList(),
    @SerialName("sources_available") val sourcesAvailable: List<String> = emptyList(),
        @SerialName("tag_cleanup") val tagCleanup: String = "basic",
    @SerialName("catalog_lookups") val catalogLookups: Boolean = false,
    @SerialName("fixes_enabled") val fixesEnabled: Boolean = true,
    @SerialName("fixes_apply_enabled") val fixesApplyEnabled: Boolean = false,
    @SerialName("uploads_enabled") val uploadsEnabled: Boolean = true,
    @SerialName("lyrics_fetch") val lyricsFetch: Boolean = false,
    @SerialName("discovery_enabled") val discoveryEnabled: Boolean = false,
    @SerialName("ai_mode") val aiMode: String = "off",
)

@Serializable
data class FeaturesPatch(
    @SerialName("downloads_enabled") val downloadsEnabled: Boolean? = null,
    @SerialName("sources_enabled") val sourcesEnabled: List<String>? = null,
    @SerialName("tag_cleanup") val tagCleanup: String? = null,
    @SerialName("catalog_lookups") val catalogLookups: Boolean? = null,
    @SerialName("fixes_enabled") val fixesEnabled: Boolean? = null,
    @SerialName("uploads_enabled") val uploadsEnabled: Boolean? = null,
    @SerialName("lyrics_fetch") val lyricsFetch: Boolean? = null,
    @SerialName("discovery_enabled") val discoveryEnabled: Boolean? = null,
)

@Serializable
data class LyricsOut(
    val found: Boolean = false,
    val synced: String? = null,
    val plain: String? = null,
    val source: String? = null,
)

@Serializable
data class DiscoverListOut(val results: List<SearchResultOut> = emptyList())

@Serializable
data class ChartArtist(val name: String, val thumbnail: String? = null)

@Serializable
data class ChartsOut(val songs: List<SearchResultOut> = emptyList(), val artists: List<ChartArtist> = emptyList())

@Serializable
data class RoomMember(val id: String, val name: String)

@Serializable
data class RoomStateOut(
    @SerialName("song_id") val songId: String? = null,
    val title: String? = null,
    val artist: String? = null,
    @SerialName("cover_art") val coverArt: String? = null,
    @SerialName("position_ms") val positionMs: Long = 0,
    val playing: Boolean = false,
        @SerialName("updated_at") val updatedAt: Double = 0.0,
)

@Serializable
data class RoomOut(
    val code: String,
    val host: RoomMember,
    val members: List<RoomMember> = emptyList(),
    val state: RoomStateOut = RoomStateOut(),
)

@Serializable
data class RoomStateIn(
    @SerialName("song_id") val songId: String?,
    val title: String?,
    val artist: String?,
    @SerialName("cover_art") val coverArt: String?,
    @SerialName("position_ms") val positionMs: Long,
    val playing: Boolean,
)

@Serializable
data class AdminUserOut(
    val id: String,
    val username: String,
    val name: String? = null,
    val email: String? = null,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("library_ids") val libraryIds: List<Int> = emptyList(),
    @SerialName("last_access_at") val lastAccessAt: String? = null,
)

@Serializable
data class AdminUserCreate(
    val username: String,
    val password: String,
    val name: String? = null,
    val email: String? = null,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("library_ids") val libraryIds: List<Int>? = null,
)

@Serializable
data class AdminUserPatch(
    val name: String? = null,
    val email: String? = null,
    @SerialName("is_admin") val isAdmin: Boolean? = null,
    val password: String? = null,
    @SerialName("library_ids") val libraryIds: List<Int>? = null,
)

@Serializable
data class AdminLibraryOut(
    val id: Int,
    val name: String,
    val path: String? = null,
    @SerialName("default_new_users") val defaultNewUsers: Boolean = false,
    val songs: Long? = null,
    val albums: Long? = null,
    val size: Long? = null,
)

@Serializable
data class UploadOut(@SerialName("library_id") val libraryId: Int, val file: String, val bytes: Long)

@Serializable
data class SmartRule(val field: String, val operator: String, val value: kotlinx.serialization.json.JsonElement)

@Serializable
data class SmartPlaylistIn(
    @SerialName("library_id") val libraryId: Int,
    val name: String,
    val match: String = "all",
    val rules: List<SmartRule>,
    val sort: String? = null,
    val order: String = "desc",
    val limit: Int? = null,
    val comment: String? = null,
)

@Serializable
data class ProviderSettingOut(
    val key: String,
    val label: String,
    val help: String = "",
    val secret: Boolean = false,
    val required: Boolean = false,
    @SerialName("is_set") val isSet: Boolean = false,
        val value: String? = null,
)

@Serializable
data class ProviderOut(
    val id: String,
    val name: String,
    val description: String = "",
        val contacts: String = "",
    val kinds: List<String> = emptyList(),
    val hosts: List<String> = emptyList(),
    val enabled: Boolean = false,
    val origin: String? = null,
    val settings: List<ProviderSettingOut> = emptyList(),
    @SerialName("missing_settings") val missingSettings: List<String> = emptyList(),
)

@Serializable
data class ProviderLoadError(val origin: String, val error: String)

@Serializable
data class AdminProvidersOut(val providers: List<ProviderOut> = emptyList(), val errors: List<ProviderLoadError> = emptyList())

@Serializable
data class ProviderPatch(val enabled: Boolean? = null, val settings: Map<String, String?>? = null)

@Serializable
data class DiscoverSeed(val artist: String?, val title: String)

@Serializable
data class DiscoverMixIn(val seeds: List<DiscoverSeed>, val limit: Int = 40, val sources: List<String>? = null)

@Serializable
data class DiscoverSourceOut(val id: String, val name: String, val discovers: List<String> = emptyList())

@Serializable
data class DiscoverSourcesOut(val sources: List<DiscoverSourceOut> = emptyList())

@Serializable
data class ClientReleaseOut(
    val app: String = "",
    val repo: String = "",
    val version: String,
    val tag: String = "",
    val url: String? = null,
)
