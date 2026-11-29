package app.dippd.rockbox.quarry.api

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface MusicApi {
    @GET("v1/me")
    suspend fun me(): MeOut

    @GET("v1/features")
    suspend fun features(): FeaturesOut

    @GET("v1/client-update")
    suspend fun clientUpdate(): kotlinx.serialization.json.JsonElement

    @PUT("v1/admin/features")
    suspend fun putFeatures(@Body patch: FeaturesPatch): FeaturesOut

    @GET("v1/lyrics")
    suspend fun lyrics(
        @Query("song_id") songId: String,
        @Query("artist") artist: String?,
        @Query("title") title: String,
        @Query("album") album: String?,
        @Query("duration") durationSeconds: Int?,
    ): LyricsOut

    @GET("v1/discover/sources")
    suspend fun discoverSources(): DiscoverSourcesOut

    @GET("v1/discover/charts")
    suspend fun discoverCharts(@Query("country") country: String = "ZZ", @Query("sources") sources: String? = null): ChartsOut

    @GET("v1/discover/new-releases")
    suspend fun discoverNewReleases(@Query("artists") artists: String, @Query("sources") sources: String? = null): DiscoverListOut

    @POST("v1/discover/mix")
    suspend fun discoverMix(@Body body: DiscoverMixIn): DiscoverListOut

    @GET("v1/discover/radio")
    suspend fun discoverRadio(@Query("artist") artist: String?, @Query("title") title: String?): DiscoverListOut

    @POST("v1/rooms")
    suspend fun createRoom(): RoomOut

    @POST("v1/rooms/{code}/join")
    suspend fun joinRoom(@Path("code") code: String): RoomOut

    @POST("v1/rooms/{code}/leave")
    suspend fun leaveRoom(@Path("code") code: String): Response<Unit>

    @PUT("v1/rooms/{code}/state")
    suspend fun roomState(@Path("code") code: String, @Body state: RoomStateIn): RoomOut

    @GET("v1/admin/users")
    suspend fun users(): List<AdminUserOut>

    @POST("v1/admin/users")
    suspend fun createUser(@Body body: AdminUserCreate): AdminUserOut

    @PATCH("v1/admin/users/{id}")
    suspend fun updateUser(@Path("id") id: String, @Body body: AdminUserPatch): AdminUserOut

    @DELETE("v1/admin/users/{id}")
    suspend fun deleteUser(@Path("id") id: String): Response<Unit>

    @GET("v1/admin/libraries")
    suspend fun allLibraries(): List<AdminLibraryOut>

    @retrofit2.http.Multipart
    @POST("v1/uploads")
    suspend fun upload(@retrofit2.http.Part("library_id") libraryId: okhttp3.RequestBody, @retrofit2.http.Part file: okhttp3.MultipartBody.Part): UploadOut

    @POST("v1/smart-playlists")
    suspend fun saveSmartPlaylist(@Body body: SmartPlaylistIn): kotlinx.serialization.json.JsonObject

    @GET("v1/providers")
    suspend fun providers(): List<ProviderOut>

    @GET("v1/admin/providers")
    suspend fun adminProviders(): AdminProvidersOut

    @PUT("v1/admin/providers/{id}")
    suspend fun configureProvider(@Path("id") id: String, @Body body: ProviderPatch): ProviderOut

    @POST("v1/auth/logout")
    suspend fun logout(): Response<Unit>

    @POST("v1/sessions")
    suspend fun createSession(@Body body: NewSessionRequest): TokenPair

    @GET("v1/sessions")
    suspend fun sessions(): List<SessionOut>

    @DELETE("v1/sessions/{id}")
    suspend fun revokeSession(@Path("id") id: String): Response<Unit>

    @GET("v1/search")
    suspend fun search(
        @Query("q") query: String,
                @Query("sources") sources: String?,
                @Query("kind") kind: String,
        @Query("limit") limit: Int = 15,
    ): SearchOut

    @GET("v1/resolve")
    suspend fun resolve(@Query("url") url: String): ResolveOut

    @POST("v1/downloads")
    suspend fun createDownload(@Body body: DownloadRequest): JobOut

    @GET("v1/downloads")
    suspend fun downloads(
        @Query("status") status: String? = null,
        @Query("limit") limit: Int = 50,
        @Query("offset") offset: Int = 0,
    ): JobListOut

    @GET("v1/downloads/{id}")
    suspend fun download(@Path("id") id: String): JobOut

    @POST("v1/downloads/{id}/cancel")
    suspend fun cancelDownload(@Path("id") id: String): JobOut

    @POST("v1/downloads/{id}/retry")
    suspend fun retryDownload(@Path("id") id: String): JobOut

    @Streaming
    @GET("v1/downloads/{id}/file")
    suspend fun downloadFile(@Path("id") id: String): Response<ResponseBody>

    @GET("v1/songs/{id}/tags")
    suspend fun tags(@Path("id") songId: String): TagsOut

    @PATCH("v1/songs/{id}/tags")
    suspend fun patchTags(@Path("id") songId: String, @Body body: TagsPatch): TagsOut

    @DELETE("v1/songs/{id}")
    suspend fun deleteSong(@Path("id") songId: String): DeletedSongOut

    @POST("v1/songs/{id}/suggest")
    suspend fun suggestFixes(@Path("id") songId: String, @Query("ai") ai: Boolean = true): SuggestionOut

    @GET("v1/suggestions")
    suspend fun suggestions(
        @Query("status") status: String? = "pending",
        @Query("limit") limit: Int = 50,
        @Query("offset") offset: Int = 0,
    ): SuggestionListOut

    @GET("v1/suggestions/{id}")
    suspend fun suggestion(@Path("id") id: String): SuggestionOut

    @POST("v1/suggestions/{id}/apply")
    suspend fun applySuggestion(@Path("id") id: String, @Body body: ApplyRequest): ApplyOut

    @POST("v1/suggestions/{id}/dismiss")
    suspend fun dismissSuggestion(@Path("id") id: String): ApplyOut

    @POST("v1/changes/{id}/undo")
    suspend fun undoChange(@Path("id") changeId: String): UndoOut

    @GET("v1/admin/ytdlp")
    suspend fun ytdlpStatus(): UpdaterStatusOut

    @POST("v1/admin/ytdlp/update")
    suspend fun ytdlpUpdate(@Body body: UpdateNowRequest): UpdateStartedOut

    @GET("v1/admin/cookies")
    suspend fun cookies(): CookiesOut

    @GET("v1/admin/ai/settings")
    suspend fun aiSettings(): AiSettingsOut

    @PUT("v1/admin/ai/settings")
    suspend fun putAiSettings(@Body body: AiSettingsPatch): AiSettingsOut

    @GET("v1/admin/ai/models")
    suspend fun aiModels(): ModelsOut

    @POST("v1/admin/ai/models/pull")
    suspend fun pullModel(@Body body: ModelPullRequest): PullStartedOut

    @DELETE("v1/admin/ai/models/{name}")
    suspend fun deleteModel(@Path("name") name: String): Response<Unit>

    @POST("v1/admin/ai/eval")
    suspend fun startEval(@Body body: EvalRequest): EvalOut

    @GET("v1/admin/ai/eval")
    suspend fun evals(): EvalListOut

    @GET("v1/admin/ai/eval/{id}")
    suspend fun eval(@Path("id") id: String): EvalOut
}

interface AuthApi {
    @GET("health")
    suspend fun health(): HealthOut

    @POST("v1/auth/login")
    suspend fun login(@Body body: LoginRequest): TokenPair

    @POST("v1/auth/refresh")
    fun refresh(@Body body: RefreshRequest): retrofit2.Call<TokenPair>

    @POST("v1/auth/logout")
    suspend fun logout(@Header("Authorization") bearer: String): Response<Unit>
}
