package jp.noppy.lumamusic.data

import android.net.Network
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import jp.noppy.lumamusic.core.LyricLine
import jp.noppy.lumamusic.core.formatLyricTime
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

internal const val NavidromeScheme = "navidrome"
internal const val NavidromeArtworkAuthority = "jp.noppy.lumamusic.navidrome"
internal const val NavidromeCoverSize = "768"
internal val String.isNavidromeUri get() = startsWith("$NavidromeScheme://")
internal val Track.isNavidrome get() = uri.isNavidromeUri

internal class NavidromeServer(val address: String, val username: String, val password: String) {
    val source = UUID.nameUUIDFromBytes("$address\n$username".toByteArray()).toString()
    val folderUri = "$NavidromeScheme://$source"
}

internal fun navidromeAddress(input: String): String? {
    val url = runCatching { URI(input.trim()) }.getOrNull() ?: return null
    val scheme = url.scheme?.lowercase()
    if (scheme !in setOf("http", "https") || url.host == null || url.userInfo != null ||
        url.rawQuery != null || url.rawFragment != null || url.port == 0 || url.port > 65535
    ) return null
    return "$scheme://${url.rawAuthority.lowercase()}${url.rawPath.trimEnd('/')}"
}

internal suspend fun navidromeIsLocal(address: String): Boolean = withContext(Dispatchers.IO) {
    val host = navidromeAddress(address)?.let { URI(it).host } ?: return@withContext false
    if (host.trimEnd('.').endsWith(".local") || ('.' !in host && ':' !in host)) return@withContext true
    runCatching { InetAddress.getAllByName(host) }.getOrNull()?.any {
        it.isSiteLocalAddress || it.isLinkLocalAddress || it.isLoopbackAddress ||
            (it is Inet6Address && (it.address[0].toInt() and 0xfe) == 0xfc)
    } == true
}

internal class NavidromeApiException(val code: Int = 0) : IOException()

internal class NavidromeRequest(val url: String, val body: ByteArray) {
    fun open(network: Network? = null): HttpURLConnection {
        val target = URI(url).toURL()
        return ((network?.openConnection(target) ?: target.openConnection()) as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setFixedLengthStreamingMode(body.size)
        }
    }
}

internal class NavidromeApi(private val server: NavidromeServer) {
    fun request(method: String, vararg options: Pair<String, String>): NavidromeRequest {
        val salt = UUID.randomUUID().toString().replace("-", "")
        val token = MessageDigest.getInstance("MD5").digest((server.password + salt).toByteArray())
            .joinToString("") { "%02x".format(it) }
        val form = listOf("u" to server.username, "t" to token, "s" to salt, "v" to "1.16.1", "c" to "Raffison") + options
        val body = form.joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
        return NavidromeRequest("${server.address}/rest/$method.view", body.toByteArray())
    }

    suspend fun tracks(): List<Track> {
        json("ping")
        val tracks = LinkedHashMap<String, Track>()
        var offset = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val result = json(
                "search3", "query" to "", "artistCount" to "0", "albumCount" to "0",
                "songCount" to "500", "songOffset" to offset.toString(),
            ).getAsJsonObject("searchResult3") ?: throw NavidromeApiException()
            val songs = result.getAsJsonArray("song") ?: break
            if (songs.isEmpty) break
            val previousSize = tracks.size
            for (song in songs) {
                val track = song.asJsonObject.toTrack()
                tracks[track.uri] = track
            }
            if (tracks.size == previousSize) throw NavidromeApiException()
            offset += songs.size()
        }
        return tracks.values.toList()
    }

    suspend fun lyrics(songId: String, artist: String, title: String): String {
        val response = try {
            json("getLyricsBySongId", "id" to songId)
        } catch (failure: NavidromeApiException) {
            if (failure.code != HttpURLConnection.HTTP_NOT_FOUND && failure.code != HttpURLConnection.HTTP_NOT_IMPLEMENTED) {
                throw failure
            }
            currentCoroutineContext().ensureActive()
            if (artist.isBlank() || title.isBlank()) return ""
            return (json("getLyrics", "artist" to artist, "title" to title).get("lyrics") as? JsonObject)
                ?.text("value").orEmpty()
        }
        val lyrics = (response.get("lyricsList") as? JsonObject)?.get("structuredLyrics") as? JsonArray
        return lyrics?.firstNotNullOfOrNull { entry ->
            entry.takeIf { it.isJsonObject }?.asJsonObject?.toLyricsText()
        }.orEmpty()
    }

    private fun json(method: String, vararg options: Pair<String, String>): JsonObject {
        val request = request(method, "f" to "json", *options)
        val connection = request.open()
        try {
            connection.outputStream.use { it.write(request.body) }
            if (connection.responseCode != 200) throw NavidromeApiException(connection.responseCode)
            val result = connection.inputStream.bufferedReader().use { reader ->
                JsonParser.parseReader(reader).asJsonObject.getAsJsonObject("subsonic-response")
            } ?: throw NavidromeApiException()
            if (result.text("status") != "ok") {
                throw NavidromeApiException(result.getAsJsonObject("error")?.number("code") ?: 0)
            }
            return result
        } finally {
            connection.disconnect()
        }
    }

    private fun JsonObject.toTrack(): Track {
        val id = text("id") ?: throw NavidromeApiException()
        val artwork = text("coverArt")?.let {
            "content://$NavidromeArtworkAuthority/${server.source}/${URLEncoder.encode(it, "UTF-8").replace("+", "%20")}"
        }
        return Track(
            uri = "${server.folderUri}/${URLEncoder.encode(id, "UTF-8").replace("+", "%20")}",
            title = text("title") ?: id,
            artist = text("displayArtist") ?: text("artist").orEmpty(),
            album = text("album").orEmpty(),
            albumArtist = text("displayAlbumArtist") ?: text("albumArtist").orEmpty(),
            genre = text("genre").orEmpty(),
            year = text("year").orEmpty(),
            trackNumber = number("track") ?: 0,
            discNumber = number("discNumber") ?: 0,
            duration = (number("duration") ?: 0).coerceAtLeast(0) * 1000L,
            mime = text("contentType").orEmpty(),
            sampleRate = number("samplingRate"),
            bitDepth = number("bitDepth"),
            channels = number("channelCount"),
            size = text("size")?.toLongOrNull() ?: 0,
            artwork = artwork,
            metadataState = "READY",
            detailState = "READY",
        )
    }
}

private fun JsonObject.text(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)

private fun JsonObject.number(key: String): Int? = text(key)?.toIntOrNull()

private fun JsonObject.toLyricsText(): String? {
    val synced = text("synced").toBoolean()
    // OpenSubsonic defines a positive offset as displaying the lyrics earlier.
    val offset = number("offset")?.toLong() ?: 0L
    val lines = (get("line") as? JsonArray)?.mapNotNull { item ->
        val line = item.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val value = line.get("value")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString ?: return@mapNotNull null
        val time = line.number("start")?.takeIf { synced && it >= 0 }?.let { (it.toLong() - offset).coerceAtLeast(0L) }
        LyricLine(time, value)
    }.orEmpty()
    if (lines.none { it.text.isNotBlank() }) return null
    if (lines.any { it.timeMs == null && it.text.isNotBlank() }) return lines.joinToString("\n") { it.text }
    return lines.filter { it.timeMs != null }.joinToString("\n") { line ->
        val timestamp = "[${formatLyricTime(requireNotNull(line.timeMs))}]"
        line.text.lineSequence().joinToString("\n") { timestamp + it }
    }
}
