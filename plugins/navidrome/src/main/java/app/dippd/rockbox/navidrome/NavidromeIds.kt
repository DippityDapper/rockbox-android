package app.dippd.rockbox.navidrome

import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Track
import okhttp3.HttpUrl
import java.math.BigInteger
import java.security.MessageDigest

object NavidromeIds {
    private const val DIGITS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private val BASE = BigInteger.valueOf(62)
    private val ART = Regex("^([a-z]{2})-(.+?)(_[0-9a-f]+)?$")
    private val PARAMS = setOf("id", "songId", "songIdToAdd", "albumId", "artistId", "playlistId")
    private val VERSION = Regex("^(\\d+)\\.(\\d+)")

    fun canonical(id: String): String = when (id.length) {
        22 -> {
            val value = decode(id)
            if (value == null || value.bitLength() <= 128) id else encode(MessageDigest.getInstance("MD5").digest(id.toByteArray()))
        }
        32 -> hexBytes(id)?.let { encode(it) } ?: id
        36 -> if (id[8] == '-' && id[13] == '-' && id[18] == '-' && id[23] == '-') hexBytes(id.replace("-", ""))?.let { encode(it) } ?: id else id
        else -> id
    }

    fun canonicalArt(key: String): String {
        val m = ART.matchEntire(key) ?: return canonical(key)
        val inner = m.groupValues[2]
        val upgraded = canonical(inner)
        return if (upgraded == inner) key else m.groupValues[1] + "-" + upgraded + m.groupValues[3]
    }

    fun canonicalKey(kind: Kind?, key: String): String = when (kind) {
        null -> canonicalArt(key)
        Kind.TRACK, Kind.ALBUM, Kind.ARTIST, Kind.PLAYLIST -> canonical(key)
        else -> key
    }

    fun upgrade(t: Track): Track {
        fun id(i: ItemId) = canonicalKey(i.kind, i.key).let { k -> if (k == i.key) i else i.copy(key = k) }
        return t.copy(
            id = id(t.id),
            artists = t.artists.map { r -> r.copy(id = r.id?.let { id(it) }) },
            album = t.album?.let { a -> a.copy(id = a.id?.let { id(it) }) },
            artwork = t.artwork?.let { a -> canonicalArt(a.key).let { k -> if (k == a.key) a else a.copy(key = k) } },
        )
    }

    fun upgrade(url: HttpUrl): HttpUrl {
        val names = url.queryParameterNames.filter { it in PARAMS }
        if (names.isEmpty()) return url
        val builder = url.newBuilder()
        var changed = false
        for (name in names) {
            val values = url.queryParameterValues(name)
            val upgraded = values.map { v -> v?.let { canonicalArt(it) } }
            if (upgraded != values) {
                changed = true
                builder.removeAllQueryParameters(name)
                upgraded.forEach { builder.addQueryParameter(name, it) }
            }
        }
        return if (changed) builder.build() else url
    }

    fun usesCanonicalIds(type: String?, serverVersion: String?): Boolean {
        if (!type.equals("navidrome", ignoreCase = true)) return false
        val m = VERSION.find(serverVersion?.trim().orEmpty()) ?: return false
        val major = m.groupValues[1].toInt()
        val minor = m.groupValues[2].toInt()
        return major > 0 || minor >= 64
    }

    private fun decode(s: String): BigInteger? {
        var value = BigInteger.ZERO
        for (c in s) {
            val digit = DIGITS.indexOf(c)
            if (digit < 0) return null
            value = value.multiply(BASE).add(BigInteger.valueOf(digit.toLong()))
        }
        return value
    }

    private fun encode(bytes: ByteArray): String {
        var value = BigInteger(1, bytes)
        val out = StringBuilder()
        while (value.signum() > 0) {
            val (q, r) = value.divideAndRemainder(BASE)
            out.append(DIGITS[r.toInt()])
            value = q
        }
        while (out.length < 22) out.append('0')
        return out.reverse().toString()
    }

    private fun hexBytes(s: String): ByteArray? {
        if (s.length % 2 != 0 || s.any { Character.digit(it, 16) < 0 }) return null
        return ByteArray(s.length / 2) { i -> ((Character.digit(s[2 * i], 16) shl 4) + Character.digit(s[2 * i + 1], 16)).toByte() }
    }
}
