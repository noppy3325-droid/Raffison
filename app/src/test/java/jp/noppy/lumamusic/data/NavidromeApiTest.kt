package jp.noppy.lumamusic.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import jp.noppy.lumamusic.core.LyricLine
import jp.noppy.lumamusic.core.parseLrc
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.MessageDigest

class NavidromeApiTest {
    @Test
    fun acceptsReverseProxyPathAndRejectsCredentialsInUrl() {
        assertEquals("https://music.example.test:8443/music", navidromeAddress(" HTTPS://Music.Example.Test:8443/music/ "))
        assertEquals("http://192.168.1.5:4533", navidromeAddress("http://192.168.1.5:4533/"))
        assertNull(navidromeAddress("https://user:password@music.example.test"))
        assertNull(navidromeAddress("https://music.example.test/music?key=secret"))
        assertNull(navidromeAddress("file:///tmp/music"))
    }

    @Test
    fun syncAuthenticatesAndPagesSongsWithStableIds() = runBlocking {
        withServer { server, exchanges ->
            val tracks = NavidromeApi(server).tracks()
            assertEquals(listOf("First track", "Second track"), tracks.map(Track::title))
            assertEquals(180_000L, tracks.first().duration)
            assertTrue(tracks.first().artwork.orEmpty().startsWith("content://$NavidromeArtworkAuthority/"))
            assertTrue(tracks.first().uri.endsWith("/song%2F1"))
            assertEquals(listOf(null, "0", "1", "2"), exchanges.map { it["songOffset"] })
            exchanges.forEach { form ->
                assertEquals("J. 日本", form["u"])
                val token = MessageDigest.getInstance("MD5").digest(("p&+ " + form.getValue("s")).toByteArray())
                    .joinToString("") { "%02x".format(it) }
                assertEquals(token, form["t"])
                assertEquals("json", form["f"])
                assertFalse(form.containsKey("p"))
            }
            assertEquals(exchanges.size, exchanges.map { it["s"] }.distinct().size)
            val stream = NavidromeApi(server).request("stream", "id" to "song/1", "format" to "raw")
            assertTrue(stream.url.endsWith("/music/rest/stream.view"))
            assertFalse(stream.url.contains("?"))
            assertEquals("song/1", fields(stream.body)["id"])
        }
    }

    @Test
    fun loadsSyncedLyricsByExactSongIdAndAppliesServerOffset() = runBlocking {
        val lyrics = """{"subsonic-response":{"status":"ok","lyricsList":{"structuredLyrics":[
            {"line":[{"value":" "}]},
            {"synced":true,"offset":250,"line":[{"start":0,"value":"はじめ"},{"start":2250,"value":"次の行"}]}
        ]}}}"""
        withServer(mapOf("getLyricsBySongId.view" to (200 to lyrics))) { server, exchanges ->
            val text = NavidromeApi(server).lyrics("song/1 + 日本", "Artist", "Title")
            assertEquals(listOf(LyricLine(0L, "はじめ"), LyricLine(2000L, "次の行")), parseLrc(text))
            assertEquals("song/1 + 日本", exchanges.single()["id"])
            assertEquals("json", exchanges.single()["f"])
            assertFalse(exchanges.single().containsKey("artist"))
        }
    }

    @Test
    fun displaysUnsyncedLyricsAndHandlesMissingLyrics() = runBlocking {
        val plain = """{"subsonic-response":{"status":"ok","lyricsList":{"structuredLyrics":[
            {"synced":false,"line":[{"value":"一行目"},{"value":"二行目"}]}
        ]}}}"""
        withServer(mapOf("getLyricsBySongId.view" to (200 to plain))) { server, _ ->
            assertEquals("一行目\n二行目", NavidromeApi(server).lyrics("song2", "Artist", "Title"))
        }
        val empty = """{"subsonic-response":{"status":"ok","lyricsList":{"structuredLyrics":null}}}"""
        withServer(mapOf("getLyricsBySongId.view" to (200 to empty))) { server, exchanges ->
            assertEquals("", NavidromeApi(server).lyrics("song2", "Artist", "Title"))
            assertEquals(1, exchanges.size)
        }
    }

    @Test
    fun usesLegacyLyricsOnlyWhenTheSongIdEndpointIsUnavailable() = runBlocking {
        val legacy = """{"subsonic-response":{"status":"ok","lyrics":{"value":"Old server lyric"}}}"""
        withServer(mapOf("getLyricsBySongId.view" to (404 to ""), "getLyrics.view" to (200 to legacy))) { server, exchanges ->
            assertEquals("Old server lyric", NavidromeApi(server).lyrics("song2", "Artist", "Title"))
            assertEquals("Artist", exchanges.last()["artist"])
            assertEquals("Title", exchanges.last()["title"])
        }
        val denied = """{"subsonic-response":{"status":"failed","error":{"code":40}}}"""
        withServer(mapOf("getLyricsBySongId.view" to (200 to denied))) { server, exchanges ->
            val failure = runCatching { NavidromeApi(server).lyrics("song2", "Artist", "Title") }.exceptionOrNull()
            assertEquals(40, (failure as? NavidromeApiException)?.code)
            assertEquals(1, exchanges.size)
        }
    }

    private suspend fun withServer(
        replies: Map<String, Pair<Int, String>> = emptyMap(),
        block: suspend (NavidromeServer, List<Map<String, String>>) -> Unit,
    ) {
        val exchanges = java.util.concurrent.CopyOnWriteArrayList<Map<String, String>>()
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/music/rest/") { exchange ->
            val fields = fields(exchange.requestBody.use { it.readBytes() })
            exchanges.add(fields)
            val endpoint = exchange.requestURI.path.substringAfterLast('/')
            replies[endpoint]?.let { (status, response) ->
                exchange.reply(response, status)
                return@createContext
            }
            val data = when (endpoint) {
                "ping.view" -> ""
                "search3.view" -> when (fields["songOffset"]) {
                    "0" -> ""","searchResult3":{"song":[{"id":"song/1","title":"First track","duration":180,"coverArt":"cover 1"}]}"""
                    "1" -> ""","searchResult3":{"song":[{"id":"song2","title":"Second track"}]}"""
                    else -> ""","searchResult3":{}"""
                }
                else -> error("Unexpected endpoint")
            }
            exchange.reply("""{"subsonic-response":{"status":"ok"$data}}""")
        }
        http.start()
        try {
            block(NavidromeServer("http://127.0.0.1:${http.address.port}/music", "J. 日本", "p&+ "), exchanges)
        } finally {
            http.stop(0)
        }
    }

    private fun HttpExchange.reply(response: String, status: Int = 200) {
        val bytes = response.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun fields(body: ByteArray): Map<String, String> = body.toString(Charsets.UTF_8).split('&').associate {
        it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }
}
