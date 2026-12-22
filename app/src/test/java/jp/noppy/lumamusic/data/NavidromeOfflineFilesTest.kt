package jp.noppy.lumamusic.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.InetSocketAddress

class NavidromeOfflineFilesTest {
    @get:Rule val storage = TemporaryFolder()
    private val uri = "navidrome://test/song"

    @Test
    fun savesOriginalBytesAcrossInstancesAndRemovesThem() {
        val audio = byteArrayOf(0x49, 0x44, 0x33, 0x04)
        withResponse("audio/mpeg", audio) { request ->
            val folder = storage.newFolder()
            runBlocking { NavidromeOfflineFiles(folder).download(uri, request) }
            val reopened = NavidromeOfflineFiles(folder)
            assertArrayEquals(audio, reopened.saved(uri)?.readBytes())
            reopened.remove(uri)
            assertNull(reopened.saved(uri))
        }
    }

    @Test
    fun incompleteBodyLeavesNoPlayableFile() {
        withResponse("audio/mpeg", byteArrayOf(1, 2), declared = 50) { request ->
            val folder = storage.newFolder()
            val files = NavidromeOfflineFiles(folder)
            assertThrows(IOException::class.java) { runBlocking { files.download(uri, request) } }
            assertNull(files.saved(uri))
            assertFalse(folder.listFiles().orEmpty().any())
        }
    }

    @Test
    fun checksTrackSizeWhenServerOmitsContentLength() {
        withResponse("audio/mpeg", byteArrayOf(1, 2), declared = 0) { request ->
            val files = NavidromeOfflineFiles(storage.newFolder())
            assertThrows(IOException::class.java) { runBlocking { files.download(uri, request, trackSize = 50) } }
            assertNull(files.saved(uri))
        }
    }

    @Test
    fun subsonicErrorDoesNotReplaceAnExistingDownload() {
        val audio = byteArrayOf(0x49, 0x44, 0x33)
        val files = NavidromeOfflineFiles(storage.newFolder())
        withResponse("audio/mpeg", audio) { request -> runBlocking { files.download(uri, request) } }
        withResponse("text/xml", "<subsonic-response status='failed'/>".toByteArray()) { request ->
            assertThrows(IOException::class.java) { runBlocking { files.download(uri, request) } }
        }
        assertArrayEquals(audio, files.saved(uri)?.readBytes())
    }

    @Test
    fun keepsCoverArtAcrossInstances() {
        val artwork = "content://jp.noppy.lumamusic.navidrome/test/cover"
        val image = byteArrayOf(-1, -40, -1, -39)
        val folder = storage.newFolder()
        withResponse("image/jpeg", image) { request ->
            runBlocking { NavidromeOfflineFiles(folder).downloadArtwork(artwork, request) }
        }
        assertArrayEquals(image, NavidromeOfflineFiles(folder).saved(artwork)?.readBytes())
    }

    @Test
    fun doesNotSaveSubsonicErrorsOrTruncatedImagesAsCoverArt() {
        val artwork = "content://jp.noppy.lumamusic.navidrome/test/cover"
        val files = NavidromeOfflineFiles(storage.newFolder())
        val missing = """{"subsonic-response":{"status":"failed","error":{"code":70}}}"""
        withResponse("application/json", missing.toByteArray()) { request ->
            runBlocking { files.downloadArtwork(artwork, request) }
        }
        assertNull(files.saved(artwork))
        withResponse("image/jpeg", byteArrayOf(1, 2), declared = 50) { request ->
            assertThrows(IOException::class.java) { runBlocking { files.downloadArtwork(artwork, request) } }
        }
        assertNull(files.saved(artwork))
    }

    @Test
    fun resumesAnInterruptedDownloadAfterReopeningTheLocalStore() = runBlocking {
        val audio = byteArrayOf(1, 2, 3, 4, 5)
        val folder = storage.newFolder()
        val validator = "\"original-audio\""
        var requestedRange: String? = null
        var requestedValidator: String? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/rest/download.view") { exchange ->
            try {
                exchange.requestBody.use { it.readBytes() }
                exchange.responseHeaders.set("Content-Type", "audio/mpeg")
                exchange.responseHeaders.set("ETag", validator)
                if (exchange.requestHeaders.getFirst("Range") == null) {
                    exchange.sendResponseHeaders(200, audio.size.toLong())
                    exchange.responseBody.write(audio, 0, 2)
                    exchange.responseBody.flush()
                } else {
                    requestedRange = exchange.requestHeaders.getFirst("Range")
                    requestedValidator = exchange.requestHeaders.getFirst("If-Range")
                    exchange.responseHeaders.set("Content-Range", "bytes 2-4/5")
                    exchange.sendResponseHeaders(206, 3)
                    exchange.responseBody.write(audio, 2, 3)
                }
            } finally {
                exchange.close()
            }
        }
        server.start()
        try {
            val account = NavidromeServer("http://127.0.0.1:${server.address.port}", "test", "password")
            val request = NavidromeApi(account).request("download", "id" to "song")
            val failure = runCatching { NavidromeOfflineFiles(folder).download(uri, request) }.exceptionOrNull()
            assertEquals(true, failure is IOException)
            assertArrayEquals(audio.copyOf(2), folder.listFiles().orEmpty().singleOrNull { it.extension == "part" }?.readBytes())
            val reopened = NavidromeOfflineFiles(folder)
            reopened.recover()
            assertNull(reopened.saved(uri))
            val resumed = runCatching { reopened.download(uri, request) }
            assertEquals("bytes=2-", requestedRange)
            assertEquals(validator, requestedValidator)
            resumed.getOrThrow()
            assertArrayEquals(audio, reopened.saved(uri)?.readBytes())
        } finally {
            server.stop(0)
        }
    }

    private fun withResponse(type: String, body: ByteArray, declared: Int = body.size, verify: (NavidromeRequest) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/rest/download.view") { exchange ->
            try {
                exchange.requestBody.use { it.readBytes() }
                exchange.responseHeaders.set("Content-Type", type)
                exchange.sendResponseHeaders(200, declared.toLong())
                exchange.responseBody.write(body)
            } finally {
                exchange.close()
            }
        }
        server.start()
        try {
            val account = NavidromeServer("http://127.0.0.1:${server.address.port}", "test", "password")
            verify(NavidromeApi(account).request("download", "id" to "song"))
        } finally {
            server.stop(0)
        }
    }
}
