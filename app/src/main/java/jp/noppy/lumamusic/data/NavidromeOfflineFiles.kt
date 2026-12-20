package jp.noppy.lumamusic.data

import android.net.Network
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

internal const val NavidromeOfflineFolder = "raffison:navidrome-offline"

internal class NavidromeOfflineFiles(private val directory: File) {
    fun saved(uri: String): File? = file(uri).takeIf { it.isFile && it.length() > 0 }

    suspend fun download(uri: String, request: NavidromeRequest, trackSize: Long = 0, network: Network? = null) {
        val destination = file(uri)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create offline storage")
        val partial = File(directory, "${destination.name}.part")
        val connection = request.open(network)
        try {
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.outputStream.use { it.write(request.body) }
            val type = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
            if (connection.responseCode != 200 || type.startsWith("text/") ||
                type.contains("xml") || type.contains("json")
            ) throw IOException("Navidrome did not return an audio file")
            val expected = connection.contentLengthLong.takeIf { it >= 0 } ?: trackSize.takeIf { it > 0 }
            val coroutine = currentCoroutineContext()
            var written = 0L
            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        coroutine.ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        output.write(buffer, 0, count)
                        written += count
                    }
                    if (written == 0L || (expected != null && written != expected)) {
                        throw IOException("Incomplete Navidrome download")
                    }
                    output.fd.sync()
                }
            }
            coroutine.ensureActive()
            Files.move(partial.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            connection.disconnect()
            partial.delete()
        }
    }

    fun remove(uri: String) {
        Files.deleteIfExists(file(uri).toPath())
    }

    fun recover(): Int {
        val files = directory.listFiles().orEmpty()
        files.filter { it.name.endsWith(".part") }.forEach { it.delete() }
        return files.count { it.isFile && it.name.length == 64 && it.length() > 0 }
    }

    private fun file(uri: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(directory, name)
    }
}
