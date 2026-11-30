package app.dippd.rockbox.quarry

import android.os.Build
import androidx.compose.runtime.Composable
import app.dippd.rockbox.quarry.api.AuthApi
import app.dippd.rockbox.quarry.api.ClientReleaseOut
import app.dippd.rockbox.quarry.api.DiscoverMixIn
import app.dippd.rockbox.quarry.api.DiscoverSeed
import app.dippd.rockbox.quarry.api.DiscoverSourceOut
import app.dippd.rockbox.quarry.api.FeaturesOut
import app.dippd.rockbox.quarry.api.JobOut
import app.dippd.rockbox.quarry.api.LoginRequest
import app.dippd.rockbox.quarry.api.MeOut
import app.dippd.rockbox.quarry.api.MusicApi
import app.dippd.rockbox.quarry.api.QJson
import app.dippd.rockbox.quarry.api.RefreshRequest
import app.dippd.rockbox.quarry.api.SearchResultOut
import app.dippd.rockbox.quarry.api.TokenPair
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.createService
import app.dippd.rockbox.quarry.api.normalizeBaseUrl
import app.dippd.rockbox.quarry.api.userMessage
import app.dippd.rockbox.quarry.data.DeviceDownloads
import app.dippd.rockbox.quarry.data.DeviceSaver
import app.dippd.rockbox.quarry.data.EventStream
import app.dippd.rockbox.quarry.data.EventTarget
import app.dippd.rockbox.quarry.data.ListenTogether
import app.dippd.rockbox.quarry.data.Recommendations
import app.dippd.rockbox.quarry.data.SeedSong
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.quarry.data.SessionTokens
import app.dippd.rockbox.quarry.data.SharedLoad
import app.dippd.rockbox.quarry.data.StreamItem
import app.dippd.rockbox.quarry.ui.EXPIRED_HINT
import app.dippd.rockbox.quarry.ui.SIGN_IN_EXPIRED
import app.dippd.rockbox.quarry.ui.SIGN_IN_HINT
import app.dippd.rockbox.quarry.ui.artistsParam
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.ConnectionDraft
import app.dippd.rockbox.sdk.Folders
import app.dippd.rockbox.sdk.History
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.PreviewInfo
import app.dippd.rockbox.sdk.ScreenLink
import app.dippd.rockbox.sdk.StreamRequest
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.okhttp.okHttp
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

private const val DISCOVERY_TTL_MS = 30 * 60_000L

class QuarryCore(val ctx: PluginContext) {
    private val parentJob = ctx.scope.coroutineContext[Job]

    val appScope = CoroutineScope(ctx.scope.coroutineContext + SupervisorJob(parentJob) + Dispatchers.Default)

    private val togetherScope = CoroutineScope(ctx.scope.coroutineContext + SupervisorJob(parentJob) + Dispatchers.Main)

    val connection: StateFlow<Connection?> = combine(ctx.connections.all, ctx.connections.active) { all, active -> pick(all, active) }
        .stateIn(appScope, SharingStarted.Eagerly, pick(ctx.connections.all.value, ctx.connections.active.value))

    private val session = SessionTokens { id -> ctx.connections.secrets(id)["tokens"] }

    fun tokens(): TokenPair? = session.get(connection.value?.id)

    val hasService: Boolean get() = tokens() != null

    val signedIn: StateFlow<Boolean> = combine(connection, session.entry) { c, _ -> session.get(c?.id) != null }
        .distinctUntilChanged()
        .stateIn(appScope, SharingStarted.Eagerly, hasService)

    val sessionExpired: StateFlow<Boolean> = combine(connection, signedIn) { c, s -> c != null && !s }
        .stateIn(appScope, SharingStarted.Eagerly, connection.value != null && !signedIn.value)

    fun url(): String? = connection.value?.let { urlOf(it) }

    val isAdmin: Boolean get() = me.value?.user?.isAdmin ?: ((connection.value?.config?.get("isAdmin") as? JsonPrimitive)?.content == "true")

    fun navidromeConnectionId(): String? = connection.value?.linkedTo

    fun trackId(songId: String): ItemId? = navidromeConnectionId()?.let { ItemId(Kind.TRACK, NAVIDROME, it, songId) }

    fun playlistId(id: String): ItemId? = navidromeConnectionId()?.let { ItemId(Kind.PLAYLIST, NAVIDROME, it, id) }

    private val refreshLock = Any()

    private suspend fun persistTokens(connectionId: String, pair: TokenPair) {
        ctx.connections.setSecrets(connectionId, mapOf("tokens" to SessionTokens.encode(pair)))
        val navidrome = ctx.connections.get(connectionId)?.linkedTo
        val creds = pair.subsonic
        if (navidrome != null && creds != null) {
            ctx.services.call(
                "navidrome.updateCredentials/1",
                JsonObject(mapOf("id" to JsonPrimitive(navidrome), "username" to JsonPrimitive(creds.username), "salt" to JsonPrimitive(creds.salt), "token" to JsonPrimitive(creds.token))),
            )
        }
    }

    private val baseClient: OkHttpClient get() = ctx.okHttp

    private val authClient: OkHttpClient by lazy { baseClient }

    private fun authApi(base: String): AuthApi = createService(base, authClient, AuthApi::class.java)

    fun accessToken(): String? = tokens()?.accessToken

    fun refreshAccess(stale: String?): String? = synchronized(refreshLock) {
        val c = connection.value ?: return null
        val base = url() ?: return null
        val current = session.get(c.id) ?: return null
        if (current.accessToken != stale) return current.accessToken
        val response = try {
            authApi(base).refresh(RefreshRequest(current.refreshToken)).execute()
        } catch (e: Exception) {
            return null
        }
        if (response.isSuccessful) {
            val body = response.body() ?: return null
            val next = body.copy(subsonic = body.subsonic ?: current.subsonic)
            session.set(c.id, next)
            runBlocking { persistTokens(c.id, next) }
            return next.accessToken
        }
        if (response.code() == 401) signedOut(c.id)
        return null
    }

    private fun signedOut(connectionId: String) {
        session.set(connectionId, null)
        runBlocking { ctx.connections.setSecrets(connectionId, emptyMap()) }
        tell(SIGNED_OUT_KEY, SIGN_IN_EXPIRED, "Sign in again in Settings › Servers.", EXPIRED_HINT)
    }

    suspend fun freshAccessToken(): String? {
        val current = tokens() ?: return null
        if (!SessionTokens.needsRefresh(current.accessExpiresAt, System.currentTimeMillis() / 1000)) return current.accessToken
        return withContext(Dispatchers.IO) { refreshAccess(current.accessToken) } ?: tokens()?.accessToken
    }

    private val bearer = Interceptor { chain ->
        val token = accessToken()
        chain.proceed(if (token == null) chain.request() else chain.request().withBearer(token))
    }

    private val authenticator = object : Authenticator {
        override fun authenticate(route: Route?, response: Response): Request? {
            val sent = response.request.header("Authorization")?.removePrefix("Bearer ")?.trim() ?: return null
            if (response.priorResponse != null) return null
            val fresh = refreshAccess(sent) ?: return null
            return response.request.withBearer(fresh)
        }
    }

    val musicClient: OkHttpClient by lazy { baseClient.newBuilder().addInterceptor(bearer).authenticator(authenticator).build() }

    private var cachedApi: Pair<String, MusicApi>? = null

    val musicApi: MusicApi
        get() {
            val base = normalizeBaseUrl(url() ?: throw IllegalStateException(SIGN_IN_HINT))
            if (tokens() == null) throw IllegalStateException(EXPIRED_HINT)
            cachedApi?.takeIf { it.first == base }?.let { return it.second }
            return createService(base, musicClient, MusicApi::class.java).also { cachedApi = base to it }
        }

    val me = MutableStateFlow<MeOut?>(null)
    val features = MutableStateFlow<FeaturesOut?>(null)
    private val _meFailed = MutableStateFlow(false)
    val meFailed: StateFlow<Boolean> = _meFailed.asStateFlow()
    val phone = PhoneSettings(ctx.settings)
    private val refreshing = Mutex()

    suspend fun refreshMe(): Result<Unit> {
        val result = refreshing.withLock {
            if (!hasService) {
                me.value = null
                features.value = null
                _meFailed.value = false
                return@withLock Result.failure(IllegalStateException(if (connection.value == null) SIGN_IN_HINT else EXPIRED_HINT))
            }
            val who = apiCall { musicApi.me() }.onSuccess { me.value = it }
            val what = apiCall { musicApi.features() }.onSuccess { features.value = it }
            val failure = who.exceptionOrNull() ?: what.exceptionOrNull()
            _meFailed.value = failure != null
            if (failure != null) Result.failure(failure) else Result.success(Unit)
        }
        if (result.isSuccess) apiCall { musicApi.clientUpdate() }.getOrNull()?.let { clientRelease(it) }?.let { tellRockbox(it) }
        return result
    }

    private fun needsMe(): Boolean = hasService && (_meFailed.value || me.value == null || features.value == null)

    private fun clientRelease(element: JsonElement): ClientReleaseOut? =
        if (element is JsonObject) runCatching { QJson.decodeFromJsonElement(ClientReleaseOut.serializer(), element) }.getOrNull() else null

    suspend fun tellRockbox(release: ClientReleaseOut) {
        val version = release.version.trim()
        if (version.isEmpty() || version == ctx.settings.string(TOLD_VERSION)) return
        val answer = ctx.services.call(UPDATE_CHECK, JsonObject(mapOf("version" to JsonPrimitive(version), "from" to JsonPrimitive("quarry"))))
        if (answer != null) ctx.settings.putString(TOLD_VERSION, version)
    }

    fun tell(key: String, title: String, text: String, message: String = "$title: $text") {
        if (ctx.ui.appVisible) ctx.ui.showMessage(message) else ctx.ui.notify(key, title, text)
    }

    private val eventTarget = combine(connection, session.entry, ctx.network.online, ctx.network.offlineMode) { c, _, online, offlineMode ->
        val base = c?.let { urlOf(it) }
        val user = session.get(c?.id)?.user?.id
        if (c == null || base == null || user == null || !online || offlineMode) null else EventTarget(base, "${c.id}:$user")
    }

    val events = EventStream(musicClient, eventTarget, QJson, appScope)

    val deviceSaver by lazy { DeviceSaver(ctx.android) }

    val deviceDownloads = DeviceDownloads(
        items = events.items,
        fetch = { id -> musicApi.download(id) },
        saveFile = { job -> deviceSaver.save(musicApi, job) },
        settings = ctx.settings,
        scope = appScope,
        report = { job, error -> reportDeviceSave(job, error) },
        onSaved = { job, file -> file.mediaId?.let { previewReady(job, ItemId(Kind.TRACK, LOCAL_SOURCE, LOCAL_DEVICE, it.toString())) } },
    )

    private fun reportDeviceSave(job: JobOut, error: Throwable?) {
        val name = job.title ?: "Download"
        if (error == null) {
            tell("device-${job.id}", "Saved to this phone", name)
        } else {
            val title = "Couldn't save “$name”"
            tell("device-${job.id}", title, error.userMessage, "$title. ${error.userMessage}")
        }
    }

    private val togetherDelegate = lazy { ListenTogether(this, togetherScope) }

    val together: ListenTogether by togetherDelegate

    private val _plugins = MutableStateFlow<Set<String>>(emptySet())

    val plugins: StateFlow<Set<String>> = _plugins.asStateFlow()

    fun pluginOn(id: String, on: Boolean) = _plugins.update { if (on) it + id else it - id }

    fun leaveRoom() {
        if (togetherDelegate.isInitialized()) together.abandon()
    }

    suspend fun previewRequest(result: SearchResultOut): StreamRequest.Http {
        val base = normalizeBaseUrl(url() ?: throw IllegalStateException(SIGN_IN_HINT))
        var u = base + "v1/preview/" + enc(result.source) + "/" + enc(result.id)
        if (result.source != "youtube" && result.source != "youtube_music") u += "?url=" + enc(result.url)
        val token = freshAccessToken() ?: throw IllegalStateException(EXPIRED_HINT)
        return StreamRequest.Http(u, mapOf("Authorization" to "Bearer $token"))
    }

    private val discoveryCache = ConcurrentHashMap<String, Pair<Long, Any>>()

    private val sourcesLoad = SharedLoad<String, List<DiscoverSourceOut>>()

    val discoverySources = MutableStateFlow<List<DiscoverSourceOut>?>(null)

    suspend fun loadDiscoverySources(): List<DiscoverSourceOut>? {
        val id = connection.value?.id ?: return null
        if (!hasService) return null
        val list = sourcesLoad.get(id) { apiCall { musicApi.discoverSources().sources }.getOrNull() } ?: return null
        if (connection.value?.id == id) discoverySources.value = list
        return list
    }

    suspend fun discoverySourcesFor(kind: String): List<String>? {
        val off = phone.sourcesOff.value + phone.chipsOff.value
        val known = loadDiscoverySources() ?: if (off.isEmpty()) return null else throw IllegalStateException("Couldn't load the discovery sources.")
        return known.filter { kind in it.discovers && it.id !in off }.map { it.id }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <T : Any> cachedDiscovery(key: String, load: suspend () -> T): T {
        val full = "${connection.value?.id}:${phone.sourcesOff.value.sorted()}:${phone.chipsOff.value.sorted()}:$key"
        discoveryCache[full]?.let { (at, value) -> if (System.currentTimeMillis() - at < DISCOVERY_TTL_MS) return value as T }
        val value = load()
        discoveryCache[full] = System.currentTimeMillis() to value
        return value
    }

    fun forgetDiscovery() {
        discoveryCache.clear()
        sourcesLoad.clear()
        discoverySources.value = null
    }

    private val picks = Any()
    private var pickRound = 0
    private var lastSeeds: Set<String> = emptySet()
    private val seenPicks = LinkedHashSet<String>()

    suspend fun recommendedSongs(): List<SearchResultOut> = cachedDiscovery("recommended") { pickRecommended() }

    fun nextRecommendations() {
        synchronized(picks) { pickRound++ }
        discoveryCache.keys.removeIf { it.endsWith(":recommended") }
    }

    suspend fun newRecommendations(): List<SearchResultOut> {
        nextRecommendations()
        return recommendedSongs()
    }

    private suspend fun pickRecommended(): List<SearchResultOut> {
        val sources = discoverySourcesFor("similar")
        if (sources?.isEmpty() == true) return emptyList()
        val favorites = ctx.history.favorites(200).map { SeedSong(it.artistLine, it.title) }
        val seeds = synchronized(picks) { Recommendations.seeds(favorites, pickRound, lastSeeds, Random.Default) }
        if (seeds.isEmpty()) return emptyList()
        val found = musicApi.discoverMix(DiscoverMixIn(seeds.map { DiscoverSeed(it.artist.ifBlank { null }, it.title) }, sources = sources))
            .results.filter { it.inLibrary.isEmpty() }.onThisPhone()
        return synchronized(picks) {
            lastSeeds = seeds.map { it.key }.toSet()
            Recommendations.freshFirst(found, seenPicks).also { Recommendations.remember(seenPicks, it.take(Recommendations.ON_SCREEN)) }
        }
    }

    suspend fun newReleases(): List<SearchResultOut> = cachedDiscovery("releases") {
        val names = ctx.history.favoriteArtists(15)
        val sources = discoverySourcesFor("releases")
        if (names.isEmpty() || sources?.isEmpty() == true) emptyList()
        else musicApi.discoverNewReleases(artistsParam(names), sources?.joinToString(",")).results.filter { it.inLibrary.isEmpty() }.onThisPhone()
    }

    suspend fun popularNow(country: String): List<SearchResultOut> = cachedDiscovery("charts") {
        val sources = discoverySourcesFor("charts")
        if (sources?.isEmpty() == true) emptyList()
        else musicApi.discoverCharts(country, sources?.joinToString(",")).songs.onThisPhone().take(20)
    }

    suspend fun similarTo(artist: String?, title: String): List<SearchResultOut> {
        val sources = discoverySourcesFor("similar")
        if (sources?.isEmpty() == true) return emptyList()
        return musicApi.discoverMix(DiscoverMixIn(listOf(DiscoverSeed(artist, title)), sources = sources)).results.onThisPhone()
    }

    fun List<SearchResultOut>.onThisPhone(): List<SearchResultOut> = filter { phone.discoveryUses(it.source) }

    fun preview(result: SearchResultOut) {
        appScope.launch {
            val request = apiCall { previewRequest(result) }.getOrElse {
                ctx.ui.showMessage(it.userMessage)
                return@launch
            }
            val download = if (DOWNLOADS in plugins.value && features.value?.downloadsEnabled != false) {
                ScreenLink(DOWNLOADS, "download", JsonObject(mapOf("result" to JsonPrimitive(QJson.encodeToString(SearchResultOut.serializer(), result)))))
            } else {
                null
            }
            val subtitle = result.artists.joinToString(", ").ifBlank { result.uploader.orEmpty() }
            withContext(Dispatchers.Main) {
                ctx.player.playPreview(request, PreviewInfo(result.url, result.title, subtitle, result.thumbnail, download))
            }
        }
    }

    private val previewJobs = ConcurrentHashMap<String, String>()

    fun watchPreview(url: String, job: JobOut) {
        if (job.kind != "track") return
        if (previewJobs.size >= MAX_PREVIEW_JOBS) previewJobs.clear()
        previewJobs[job.id] = url
    }

    private fun previewReady(job: JobOut, track: ItemId) {
        val key = previewJobs.remove(job.id) ?: return
        ctx.player.previewDownloaded(key, track)
    }

    private var foldersJob: Job? = null

    fun songsChanged(songIds: Collection<String> = emptyList()) {
        val nav = navidromeConnectionId() ?: return
        songIds.forEach { ctx.library.changed(ItemId(Kind.TRACK, NAVIDROME, nav, it)) }
        synchronized(this) {
            foldersJob?.cancel()
            foldersJob = appScope.launch {
                delay(1_500)
                CHANGED_FOLDERS.forEach { ctx.library.changed(ItemId(Kind.FOLDER, NAVIDROME, nav, it)) }
            }
        }
    }

    fun playlistChanged(id: String) {
        playlistId(id)?.let { ctx.library.changed(it) }
    }

    fun navidromeConnection(): Connection? {
        val all = ctx.connections.all.value.filter { it.type == NAVIDROME }
        return all.firstOrNull { it.id == ctx.connections.active.value?.id } ?: all.firstOrNull()
    }

    suspend fun serverNavidromeUrl(quarryUrl: String): String? = runCatching {
        authApi(normalizeBaseUrl(quarryUrl.trim())).health().navidromeUrl?.trim()?.trimEnd('/')
    }.getOrNull()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

    suspend fun signIn(
        existing: Connection?,
        quarryUrl: String,
        navidromeUrl: String,
        username: String,
        password: String,
        reuseNavidromeId: String? = null,
    ): Connection {
        val base = normalizeBaseUrl(quarryUrl.trim())
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL} (Rockbox)"
        val pair = authApi(base).login(LoginRequest(username.trim(), password, deviceName))
        val creds = pair.subsonic ?: run {
            runCatching { authApi(base).logout("Bearer ${pair.accessToken}") }
            throw IllegalStateException("Quarry didn't send Navidrome sign-in details for this account.")
        }
        val navUrl = navidromeUrl.trim().trimEnd('/')
        val navidromeId = existing?.linkedTo ?: reuseNavidromeId
        val result = ctx.services.call(
            "navidrome.connect/1",
            JsonObject(
                listOfNotNull(
                    "url" to JsonPrimitive(navUrl),
                    "username" to JsonPrimitive(pair.user.username),
                    "subsonicUsername" to JsonPrimitive(creds.username),
                    "salt" to JsonPrimitive(creds.salt),
                    "token" to JsonPrimitive(creds.token),
                    navidromeId?.let { "id" to JsonPrimitive(it) },
                ).toMap(),
            ),
        ) ?: throw IllegalStateException("Quarry needs the Navidrome plugin. Turn it on in Settings › Plugins.")
        val linked = (result["id"] as JsonPrimitive).content
        val host = base.substringAfter("://").trimEnd('/')
        val id = existing?.id ?: "$linked-quarry"
        session.set(id, pair)
        val connection = ctx.connections.save(
            TYPE,
            ConnectionDraft(
                name = "Quarry",
                config = JsonObject(
                    mapOf(
                        "url" to JsonPrimitive(base.trimEnd('/')),
                        "username" to JsonPrimitive(pair.user.username),
                        "isAdmin" to JsonPrimitive(pair.user.isAdmin),
                        "summary" to JsonPrimitive("${pair.user.username} · $host"),
                    ),
                ),
                secrets = mapOf("tokens" to SessionTokens.encode(pair)),
                linkedTo = linked,
                id = id,
            ),
        )
        session.set(connection.id, pair)
        ctx.connections.activate(linked)
        ctx.ui.cancelNotification(SIGNED_OUT_KEY)
        appScope.launch { refreshMe() }
        return connection
    }

    suspend fun logout(connection: Connection) {
        val base = urlOf(connection)
        val stored = SessionTokens.decode(ctx.connections.secrets(connection.id)["tokens"])
        if (base != null && stored != null) apiCall { authApi(normalizeBaseUrl(base)).logout("Bearer ${stored.accessToken}") }
        session.forget(connection.id)
        ctx.connections.setSecrets(connection.id, emptyMap())
    }

    private suspend fun onServerEvent(event: ServerEvent) {
        when (event) {
            is ServerEvent.ClientUpdate -> tellRockbox(event.release)
            is ServerEvent.Job -> {
                val job = event.job
                if (job.status == "done" && job.target == "library") {
                    job.navidromeSongId?.let { songsChanged(listOf(it)) }
                    job.navidromePlaylistId?.let { playlistChanged(it) }
                    job.navidromeSongId?.let { trackId(it) }?.let { previewReady(job, it) }
                }
                if (!job.isActive && job.status != "done") previewJobs.remove(job.id)
            }
            else -> Unit
        }
    }

    fun close() {
        leaveRoom()
        togetherScope.cancel()
        appScope.cancel()
    }

    init {
        appScope.launch {
            var lastId: String? = null
            combine(connection.map { it?.id }, signedIn) { id, s -> id to s }.distinctUntilChanged().collect { (id, s) ->
                if (id != lastId || !s) {
                    me.value = null
                    features.value = null
                    forgetDiscovery()
                }
                lastId = id
                if (s) {
                    ctx.ui.cancelNotification(SIGNED_OUT_KEY)
                    refreshMe()
                } else {
                    _meFailed.value = false
                }
            }
        }
        appScope.launch {
            ctx.network.online.drop(1).collect { online -> if (online && needsMe()) refreshMe() }
        }
        appScope.launch {
            events.items.collect { item ->
                when (item) {
                    StreamItem.Connected -> if (needsMe()) refreshMe()
                    is StreamItem.Event -> onServerEvent(item.event)
                    is StreamItem.Disconnected -> Unit
                }
            }
        }
        appScope.launch {
            phone.off.map { PhoneFeature.TOGETHER in it }.distinctUntilChanged().collect { off ->
                if (off && togetherDelegate.isInitialized()) together.leave()
            }
        }
    }

    companion object {
        const val TYPE = "quarry"
        const val CORE = "quarry"
        const val DOWNLOADS = "quarry-downloads"
        private const val MAX_PREVIEW_JOBS = 50
        private const val LOCAL_SOURCE = "local"
        private const val LOCAL_DEVICE = "device"
        const val DISCOVERY = "quarry-discovery"
        const val TOGETHER = "quarry-together"
        const val TOOLS = "quarry-tools"
        const val UPDATE_CHECK = "rockbox.updates.check/1"
        private const val NAVIDROME = "navidrome"
        private const val TOLD_VERSION = "client_update.told"
        private const val SIGNED_OUT_KEY = "signed-out"
        private val CHANGED_FOLDERS = listOf(Folders.SONGS, Folders.ALBUMS, Folders.NEWEST, Folders.LIKED)

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        private fun urlOf(c: Connection): String? = (c.config["url"] as? JsonPrimitive)?.content

        private fun pick(all: List<Connection>, active: Connection?): Connection? =
            active?.let { a -> all.firstOrNull { it.type == TYPE && it.linkedTo == a.id } }
    }
}

private fun Request.withBearer(token: String): Request = newBuilder().header("Authorization", "Bearer $token").build()

object Quarry {
    @Volatile
    lateinit var core: QuarryCore
}

fun quarry(): QuarryCore = Quarry.core

@Composable
fun rememberQuarry(): QuarryCore = Quarry.core

suspend fun History.favorites(limit: Int): List<Track> {
    val combined = runCatching { listening() }.getOrNull()
        ?: return runCatching { topTracks(0, limit) }.getOrDefault(emptyList()).map { it.first }
    return combined
        .filter { (it.stats.plays ?: 0) > 0 || it.stats.liked == true }
        .sortedWith(compareByDescending<Track> { it.stats.plays ?: 0 }.thenByDescending { if (it.stats.liked == true) 1 else 0 })
        .take(limit)
}

suspend fun History.favoriteArtists(limit: Int): List<String> =
    favorites(2000)
        .groupBy { t -> t.artists.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: t.artistLine }
        .filterKeys { it.isNotBlank() }
        .mapValues { (_, ts) -> ts.sumOf { (it.stats.plays ?: 0) + if (it.stats.liked == true) 3 else 0 } }
        .entries.sortedByDescending { it.value }
        .take(limit)
        .map { it.key }
