package app.dippd.rockbox.quarry

import android.os.Build
import androidx.compose.runtime.Composable
import app.dippd.rockbox.quarry.api.DiscoverSeed
import app.dippd.rockbox.quarry.api.DiscoverSourceOut
import app.dippd.rockbox.quarry.api.DiscoverMixIn
import app.dippd.rockbox.quarry.api.AuthApi
import app.dippd.rockbox.quarry.api.ClientReleaseOut
import app.dippd.rockbox.quarry.api.FeaturesOut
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
import app.dippd.rockbox.quarry.api.parseApiError
import app.dippd.rockbox.quarry.data.DeviceDownloads
import app.dippd.rockbox.quarry.data.DeviceSaver
import app.dippd.rockbox.quarry.data.EventStream
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.History
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.ConnectionDraft
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.StreamRequest
import app.dippd.rockbox.sdk.okhttp.okHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.net.URLEncoder

private const val DISCOVERY_TTL_MS = 30 * 60_000L

class QuarryCore(val ctx: PluginContext) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val connection: StateFlow<Connection?> = combine(ctx.connections.all, ctx.connections.active) { all, active ->
        active?.let { a -> all.firstOrNull { it.type == TYPE && it.linkedTo == a.id } }
    }.stateIn(appScope, SharingStarted.Eagerly, null)

    val hasService: Boolean get() = connection.value != null && tokens() != null

    fun url(): String? = (connection.value?.config?.get("url") as? JsonPrimitive)?.content

    val isAdmin: Boolean get() = me.value?.user?.isAdmin ?: ((connection.value?.config?.get("isAdmin") as? JsonPrimitive)?.content == "true")

    fun navidromeConnectionId(): String? = connection.value?.linkedTo

    fun trackId(songId: String): ItemId? = navidromeConnectionId()?.let { ItemId(Kind.TRACK, "navidrome", it, songId) }

    fun playlistId(id: String): ItemId? = navidromeConnectionId()?.let { ItemId(Kind.PLAYLIST, "navidrome", it, id) }

    private val refreshLock = Any()

    fun tokens(): TokenPair? {
        val c = connection.value ?: return null
        val json = ctx.connections.secrets(c.id)["tokens"] ?: return null
        return runCatching { QJson.decodeFromString(TokenPair.serializer(), json) }.getOrNull()
    }

    private suspend fun saveTokens(connectionId: String, pair: TokenPair) {
        ctx.connections.setSecrets(connectionId, mapOf("tokens" to QJson.encodeToString(TokenPair.serializer(), pair)))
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

    fun refreshAfter401(failed: String?): String? = synchronized(refreshLock) {
        val c = connection.value ?: return null
        val base = url() ?: return null
        val tokens = tokens() ?: return null
        if (tokens.accessToken != failed) return tokens.accessToken
        val response = try {
            authApi(base).refresh(RefreshRequest(tokens.refreshToken)).execute()
        } catch (e: IOException) {
            return null
        }
        if (response.isSuccessful) {
            val body = response.body() ?: return null
            val next = body.copy(subsonic = body.subsonic ?: tokens.subsonic)
            kotlinx.coroutines.runBlocking { saveTokens(c.id, next) }
            return next.accessToken
        }
        if (response.code() == 401) {
            val error = parseApiError(401, response.errorBody()?.string())
            ctx.ui.showMessage("Quarry: ${error.message.takeIf { error.code != "http_401" } ?: "please sign in again"} (Settings › Connections)")
            kotlinx.coroutines.runBlocking { ctx.connections.setSecrets(c.id, emptyMap()) }
        }
        return null
    }

    private val bearer = Interceptor { chain ->
        val token = accessToken()
        chain.proceed(if (token == null) chain.request() else chain.request().withBearer(token))
    }

    private val authenticator = object : Authenticator {
        override fun authenticate(route: Route?, response: Response): Request? {
            val sent = response.request.header("Authorization")?.removePrefix("Bearer ")?.trim() ?: return null
            if (response.priorResponse != null) return null
            val fresh = refreshAfter401(sent) ?: return null
            return response.request.withBearer(fresh)
        }
    }

    val musicClient: OkHttpClient by lazy { baseClient.newBuilder().addInterceptor(bearer).authenticator(authenticator).build() }

    private var cachedApi: Pair<String, MusicApi>? = null

    val musicApi: MusicApi
        get() {
            val base = normalizeBaseUrl(url() ?: throw IOException("Not signed in to Quarry"))
            cachedApi?.takeIf { it.first == base }?.let { return it.second }
            return createService(base, musicClient, MusicApi::class.java).also { cachedApi = base to it }
        }

    val me = MutableStateFlow<MeOut?>(null)
    val features = MutableStateFlow<FeaturesOut?>(null)
    val phone = PhoneSettings(ctx.settings)

    suspend fun refreshMe() {
        if (!hasService) {
            me.value = null
            features.value = null
            return
        }
        apiCall { musicApi.me() }.onSuccess { me.value = it }
        apiCall { musicApi.features() }.onSuccess { features.value = it }
        apiCall { musicApi.clientUpdate() }.getOrNull()?.let { clientRelease(it) }?.let { tellRockbox(it) }
    }

    private fun clientRelease(element: kotlinx.serialization.json.JsonElement): ClientReleaseOut? =
        if (element is kotlinx.serialization.json.JsonObject) runCatching { QJson.decodeFromJsonElement(ClientReleaseOut.serializer(), element) }.getOrNull() else null

    suspend fun tellRockbox(release: ClientReleaseOut) {
        val version = release.version.trim()
        if (version.isEmpty() || version == ctx.settings.string(TOLD_VERSION)) return
        val answer = ctx.services.call(UPDATE_CHECK, JsonObject(mapOf("version" to JsonPrimitive(version), "from" to JsonPrimitive("quarry"))))
        if (answer != null) ctx.settings.putString(TOLD_VERSION, version)
    }

    val events = EventStream(musicClient, baseUrl = { url()?.takeIf { hasService } }, json = QJson, scope = appScope)

    val deviceSaver by lazy { DeviceSaver(ctx.android) }

    val together by lazy { app.dippd.rockbox.quarry.data.ListenTogether(this, CoroutineScope(SupervisorJob() + Dispatchers.Main)) }

    val deviceDownloads by lazy { DeviceDownloads(events, api = { musicApi }, saver = deviceSaver, scope = appScope) }

    fun previewRequest(result: SearchResultOut): StreamRequest.Http {
        val base = normalizeBaseUrl(url() ?: "")
        var u = base + "v1/preview/" + enc(result.source) + "/" + enc(result.id)
        if (result.source != "youtube" && result.source != "youtube_music") u += "?url=" + enc(result.url)
        val headers = accessToken()?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()
        return StreamRequest.Http(u, headers)
    }

    private val discoveryCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Any>>()

    val discoverySources = MutableStateFlow<List<DiscoverSourceOut>?>(null)

    suspend fun loadDiscoverySources(): List<DiscoverSourceOut>? {
        discoverySources.value?.let { return it }
        val list = apiCall { musicApi.discoverSources().sources }.getOrNull() ?: return null
        discoverySources.value = list
        return list
    }

    suspend fun discoverySourcesFor(kind: String): List<String>? {
        val off = phone.sourcesOff.value + phone.chipsOff.value
        val known = loadDiscoverySources() ?: if (off.isEmpty()) return null else throw IOException("Couldn't load the discovery sources")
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

    fun forgetDiscovery() = discoveryCache.clear()

    suspend fun recommendedSongs(): List<SearchResultOut> = cachedDiscovery("recommended") {
        val seeds = ctx.history.favourites(200).distinctBy { it.artistLine }.take(5).map { DiscoverSeed(it.artistLine.ifBlank { null }, it.title) }
        val sources = discoverySourcesFor("similar")
        if (seeds.isEmpty() || sources?.isEmpty() == true) emptyList()
        else musicApi.discoverMix(DiscoverMixIn(seeds, sources = sources)).results.filter { it.inLibrary.isEmpty() }.onThisPhone()
    }

    suspend fun similarTo(artist: String?, title: String): List<SearchResultOut> {
        val sources = discoverySourcesFor("similar")
        if (sources?.isEmpty() == true) return emptyList()
        return musicApi.discoverMix(DiscoverMixIn(listOf(DiscoverSeed(artist, title)), sources = sources)).results.onThisPhone()
    }

    fun List<SearchResultOut>.onThisPhone(): List<SearchResultOut> = filter { phone.discoveryUses(it.source) }

    fun preview(result: SearchResultOut) {
        ctx.player.playStream(
            previewRequest(result),
            result.title,
            result.artists.joinToString(", ").ifBlank { result.uploader.orEmpty() },
            result.thumbnail,
        )
    }

    fun navidromeConnection(): Connection? {
        val all = ctx.connections.all.value.filter { it.type == "navidrome" }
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
            throw IllegalStateException("Quarry didn't return Navidrome credentials for this account")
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
        ) ?: throw IllegalStateException("The Navidrome plugin is needed for Quarry. Turn it on in Settings › Plugins.")
        val linked = (result["id"] as JsonPrimitive).content
        val host = base.substringAfter("://").trimEnd('/')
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
                secrets = mapOf("tokens" to QJson.encodeToString(TokenPair.serializer(), pair)),
                linkedTo = linked,
                id = existing?.id ?: "$linked-quarry",
            ),
        )
        ctx.connections.activate(linked)
        appScope.launch { refreshMe() }
        return connection
    }

    init {
        appScope.launch {
            connection.map { it?.id }.distinctUntilChanged().collect { refreshMe() }
        }
        appScope.launch {
            events.events.collect { event -> if (event is ServerEvent.ClientUpdate) tellRockbox(event.release) }
        }
    }

    companion object {
        const val TYPE = "quarry"
        const val UPDATE_CHECK = "rockbox.updates.check/1"
        private const val TOLD_VERSION = "client_update.told"
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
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

suspend fun History.favourites(limit: Int): List<Track> {
    val combined = runCatching { listening() }.getOrNull()
        ?: return runCatching { topTracks(0, limit) }.getOrDefault(emptyList()).map { it.first }
    return combined
        .filter { (it.stats.plays ?: 0) > 0 || it.stats.liked == true }
        .sortedWith(compareByDescending<Track> { it.stats.plays ?: 0 }.thenByDescending { if (it.stats.liked == true) 1 else 0 })
        .take(limit)
}

suspend fun History.favouriteArtists(limit: Int): List<String> =
    favourites(2000)
        .groupBy { t -> t.artists.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: t.artistLine }
        .filterKeys { it.isNotBlank() }
        .mapValues { (_, ts) -> ts.sumOf { (it.stats.plays ?: 0) + if (it.stats.liked == true) 3 else 0 } }
        .entries.sortedByDescending { it.value }
        .take(limit)
        .map { it.key }
