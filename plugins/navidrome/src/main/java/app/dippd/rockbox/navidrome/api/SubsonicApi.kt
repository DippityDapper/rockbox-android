package app.dippd.rockbox.navidrome.api

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import retrofit2.http.GET
import retrofit2.http.Query

interface SubsonicApi {
    @GET("rest/ping")
    suspend fun ping(): SubsonicEnvelope

    @GET("rest/getMusicFolders")
    suspend fun getMusicFolders(): SubsonicEnvelope

    @GET("rest/getArtists")
    suspend fun getArtists(@Query("musicFolderId") folder: String? = null): SubsonicEnvelope

    @GET("rest/getArtist")
    suspend fun getArtist(@Query("id") id: String): SubsonicEnvelope

    @GET("rest/getArtistInfo2")
    suspend fun getArtistInfo2(@Query("id") id: String, @Query("count") count: Int = 12): SubsonicEnvelope

    @GET("rest/getTopSongs")
    suspend fun getTopSongs(@Query("artist") artistName: String, @Query("count") count: Int = 20): SubsonicEnvelope

    @GET("rest/getSimilarSongs2")
    suspend fun getSimilarSongs2(@Query("id") id: String, @Query("count") count: Int = 50): SubsonicEnvelope

    @GET("rest/getAlbum")
    suspend fun getAlbum(@Query("id") id: String): SubsonicEnvelope

    @GET("rest/getAlbumInfo2")
    suspend fun getAlbumInfo2(@Query("id") id: String): SubsonicEnvelope

    @GET("rest/getAlbumList2")
    suspend fun getAlbumList2(
        @Query("type") type: String,
        @Query("size") size: Int = 30,
        @Query("offset") offset: Int = 0,
        @Query("fromYear") fromYear: Int? = null,
        @Query("toYear") toYear: Int? = null,
        @Query("genre") genre: String? = null,
        @Query("musicFolderId") folder: String? = null,
    ): SubsonicEnvelope

    @GET("rest/getSong")
    suspend fun getSong(@Query("id") id: String): SubsonicEnvelope

    @GET("rest/getRandomSongs")
    suspend fun getRandomSongs(
        @Query("size") size: Int = 50,
        @Query("genre") genre: String? = null,
        @Query("fromYear") fromYear: Int? = null,
        @Query("toYear") toYear: Int? = null,
    ): SubsonicEnvelope

    @GET("rest/getSongsByGenre")
    suspend fun getSongsByGenre(@Query("genre") genre: String, @Query("count") count: Int = 100, @Query("offset") offset: Int = 0): SubsonicEnvelope

    @GET("rest/getGenres")
    suspend fun getGenres(): SubsonicEnvelope

    @GET("rest/getStarred2")
    suspend fun getStarred2(): SubsonicEnvelope

    @GET("rest/search3")
    suspend fun search3(
        @Query("query") query: String,
        @Query("artistCount") artistCount: Int = 10,
        @Query("albumCount") albumCount: Int = 10,
        @Query("songCount") songCount: Int = 30,
        @Query("songOffset") songOffset: Int = 0,
    ): SubsonicEnvelope

    @GET("rest/getPlaylists")
    suspend fun getPlaylists(): SubsonicEnvelope

    @GET("rest/getPlaylist")
    suspend fun getPlaylist(@Query("id") id: String): SubsonicEnvelope

    @GET("rest/createPlaylist")
    suspend fun createPlaylist(@Query("name") name: String, @Query("songId") songIds: List<String> = emptyList()): SubsonicEnvelope

    @GET("rest/updatePlaylist")
    suspend fun updatePlaylist(
        @Query("playlistId") id: String,
        @Query("name") name: String? = null,
        @Query("comment") comment: String? = null,
        @Query("public") public: Boolean? = null,
        @Query("songIdToAdd") add: List<String> = emptyList(),
        @Query("songIndexToRemove") removeIndexes: List<Int> = emptyList(),
    ): SubsonicEnvelope

    @GET("rest/deletePlaylist")
    suspend fun deletePlaylist(@Query("id") id: String): SubsonicEnvelope

    @GET("rest/star")
    suspend fun star(
        @Query("id") ids: List<String> = emptyList(),
        @Query("albumId") albumIds: List<String> = emptyList(),
        @Query("artistId") artistIds: List<String> = emptyList(),
    ): SubsonicEnvelope

    @GET("rest/unstar")
    suspend fun unstar(
        @Query("id") ids: List<String> = emptyList(),
        @Query("albumId") albumIds: List<String> = emptyList(),
        @Query("artistId") artistIds: List<String> = emptyList(),
    ): SubsonicEnvelope

    @GET("rest/setRating")
    suspend fun setRating(@Query("id") id: String, @Query("rating") rating: Int): SubsonicEnvelope

    @GET("rest/scrobble")
    suspend fun scrobble(
        @Query("id") id: String,
        @Query("submission") submission: Boolean,
        @Query("time") time: Long? = null,
    ): SubsonicEnvelope

    @GET("rest/getNowPlaying")
    suspend fun getNowPlaying(): SubsonicEnvelope

    @GET("rest/getLyricsBySongId")
    suspend fun getLyricsBySongId(@Query("id") id: String): SubsonicEnvelope

    @GET("rest/getLyrics")
    suspend fun getLyrics(@Query("artist") artist: String?, @Query("title") title: String?): SubsonicEnvelope

    @GET("rest/getPlayQueue")
    suspend fun getPlayQueue(): SubsonicEnvelope

    @GET("rest/savePlayQueue")
    suspend fun savePlayQueue(
        @Query("id") ids: List<String>,
        @Query("current") current: String?,
        @Query("position") positionMs: Long?,
    ): SubsonicEnvelope

    @GET("rest/getShares")
    suspend fun getShares(): SubsonicEnvelope

    @GET("rest/createShare")
    suspend fun createShare(
        @Query("id") ids: List<String>,
        @Query("description") description: String? = null,
        @Query("expires") expires: Long? = null,
    ): SubsonicEnvelope

    @GET("rest/deleteShare")
    suspend fun deleteShare(@Query("id") id: String): SubsonicEnvelope

    @GET("rest/getScanStatus")
    suspend fun getScanStatus(): SubsonicEnvelope

    @GET("rest/startScan")
    suspend fun startScan(): SubsonicEnvelope

    @GET("rest/getUser")
    suspend fun getUser(@Query("username") username: String): SubsonicEnvelope
}

class SubsonicAuthInterceptor(private val credentials: () -> SubsonicCredentials?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val creds = credentials() ?: return chain.proceed(chain.request())
        val request = chain.request()
        return chain.proceed(request.newBuilder().url(withAuth(request.url, creds)).build())
    }

    companion object {
                fun withAuth(url: HttpUrl, creds: SubsonicCredentials): HttpUrl {
            val builder = url.newBuilder()
            for ((name, value) in SubsonicAuth.params(creds)) builder.setQueryParameter(name, value)
            return builder.build()
        }
    }
}

class SubsonicUrls(private val baseUrl: () -> String) {
    fun stream(songId: String, maxBitRate: Int = 0, format: String? = null): String =
        "${base()}rest/stream?id=${enc(songId)}" +
            (if (maxBitRate > 0) "&maxBitRate=$maxBitRate" + (format?.let { "&format=${enc(it)}" } ?: "") else "")

        fun download(songId: String): String = "${base()}rest/download?id=${enc(songId)}"

        fun coverArt(coverArtId: String, size: Int = 300): String = "${base()}rest/getCoverArt?id=${enc(coverArtId)}&size=$size"

    private fun base() = baseUrl().trimEnd('/') + "/"
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
}
