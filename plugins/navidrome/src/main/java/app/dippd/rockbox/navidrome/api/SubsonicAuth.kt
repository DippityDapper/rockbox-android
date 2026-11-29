package app.dippd.rockbox.navidrome.api

import kotlinx.serialization.Serializable
import java.security.MessageDigest

@Serializable
data class SubsonicCredentials(val username: String, val salt: String, val token: String) {
    companion object {
                fun fromPassword(username: String, password: String): SubsonicCredentials {
            val bytes = ByteArray(8).also { java.security.SecureRandom().nextBytes(it) }
            val salt = bytes.joinToString("") { "%02x".format(it) }
            return SubsonicCredentials(username, salt, SubsonicAuth.token(password, salt))
        }
    }
}

object SubsonicAuth {
    const val API_VERSION = "1.16.1"
    val CLIENT_NAME: String = "Rockbox"

    fun token(password: String, salt: String): String =
        MessageDigest.getInstance("MD5").digest((password + salt).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        fun params(credentials: SubsonicCredentials): Map<String, String> = linkedMapOf(
        "u" to credentials.username,
        "t" to credentials.token,
        "s" to credentials.salt,
        "v" to API_VERSION,
        "c" to CLIENT_NAME,
        "f" to "json",
    )
}
