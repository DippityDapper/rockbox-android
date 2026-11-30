package app.dippd.rockbox.navidrome.api

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.http.Body
import retrofit2.http.POST

@Serializable
data class NavidromeLoginRequest(val username: String, val password: String)

@Serializable
data class NavidromeLoginResponse(
    val id: String? = null,
    val username: String? = null,
    val isAdmin: Boolean = false,
    val subsonicSalt: String? = null,
    val subsonicToken: String? = null,
    val token: String? = null,
)

interface NavidromeAuthApi {
    @POST("auth/login")
    suspend fun login(@Body body: NavidromeLoginRequest): NavidromeLoginResponse
}

class NavidromeAuth(private val client: OkHttpClient) {
    suspend fun login(url: String, username: String, password: String): NavidromeLogin? {
        val api = createService(url, client, NavidromeAuthApi::class.java)
        val res = try {
            api.login(NavidromeLoginRequest(username, password))
        } catch (e: HttpException) {
            when (e.code()) {
                401, 403 -> throw ApiException(e.code(), "bad_credentials", "Wrong username or password")
                429 -> throw ApiException(429, "too_many_attempts", "Too many tries. Wait a minute and try again.")
                else -> return null
            }
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        val salt = res.subsonicSalt ?: return null
        val token = res.subsonicToken ?: return null
        return NavidromeLogin(SubsonicCredentials(res.username ?: username, salt, token), res.isAdmin, res.token?.takeIf { it.isNotBlank() })
    }
}
