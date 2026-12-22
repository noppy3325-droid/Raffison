package jp.noppy.lumamusic.data

import android.net.Network
import com.google.gson.JsonParser
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

internal const val NavidromeOfflineFolder = "raffison:navidrome-offline"
private val contentRange = Regex("""bytes (\d+)-(\d+)/(\d+)""")
private const val MaxCoverBytes = 12L * 1024 * 1024

private data class DownloadResume(val total: Long, val validator: String)

internal class NavidromeOfflineFiles(private val directory: File) {
    fun saved(uri: String): File? = file(uri).takeIf { it.isFile && it.length() > 0 }

    suspend fun download(uri: String, request: NavidromeRequest, trackSize: Long = 0, network: Network? = null) {
        val destination = file(uri)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create offline storage")
        val partial = File(directory, "${destination.name}.part")
        val resumeFile = File(directory, "${destination.name}.resume")
        val resume = readResume(partial, resumeFile)
        val offset = if (resume != null) partial.length() else 0L
        val connection = request.open(network)
        try {
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (resume != null) {
                connection.setRequestProperty("Range", "bytes=$offset-")
                connection.setRequestProperty("If-Range", resume.validator)
            }
            connection.outputStream.use { it.write(request.body) }
            val status = connection.responseCode
            val type = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
            if (status == 416) resumeFile.delete()
            if (status !in listOf(HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_PARTIAL) ||
                type.startsWith("text/") || type.contains("xml") || type.contains("json")) {
                throw IOException("Navidrome did not return an audio file")
            }
            val append = status == HttpURLConnection.HTTP_PARTIAL
            val start = if (append) offset else 0L
            val responseSize = if (append) {
                val range = connection.getHeaderField("Content-Range")?.let(contentRange::matchEntire)
                val first = range?.groupValues?.get(1)?.toLongOrNull()
                val last = range?.groupValues?.get(2)?.toLongOrNull()
                val total = range?.groupValues?.get(3)?.toLongOrNull()
                val validator = connection.validator()
                if (resume == null || first != offset || total != resume.total || last == null ||
                    last !in offset until resume.total || (validator != null && validator != resume.validator)) {
                    resumeFile.delete()
                    throw IOException("Invalid range in Navidrome download")
                }
                last - offset + 1
            } else {
                // A server returning a full body may have replaced the song or ignored Range.
                resumeFile.delete()
                connection.contentLengthLong.takeIf { it >= 0 } ?: trackSize.takeIf { it > 0 }
            }
            val total = if (append) checkNotNull(resume).total else responseSize
            val coroutine = currentCoroutineContext()
            var written = 0L
            connection.inputStream.use { input ->
                java.io.FileOutputStream(partial, append).use { output ->
                    if (!append && total != null && total > 0) connection.validator()?.let { validator ->
                        resumeFile.writeText("$total\n$validator")
                    }
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        coroutine.ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        written += count
                        if (responseSize != null && written > responseSize) {
                            resumeFile.delete()
                            throw IOException("Unexpected length in Navidrome download")
                        }
                        output.write(buffer, 0, count)
                    }
                    if (written == 0L || (responseSize != null && written != responseSize)) {
                        throw IOException("Incomplete Navidrome download")
                    }
                    output.fd.sync()
                }
            }
            if (total != null && start + written != total) throw IOException("Incomplete Navidrome download")
            coroutine.ensureActive()
            Files.move(partial.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            connection.disconnect()
            if (readResume(partial, resumeFile) == null) {
                partial.delete()
                resumeFile.delete()
            }
        }
    }

    suspend fun downloadArtwork(uri: String, request: NavidromeRequest, network: Network? = null) {
        val destination = file(uri)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create offline storage")
        val partial = File(directory, "${destination.name}.part")
        val connection = request.open(network)
        try {
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.outputStream.use { it.write(request.body) }
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_NOT_FOUND || status == HttpURLConnection.HTTP_NO_CONTENT) return
            if (status != HttpURLConnection.HTTP_OK) throw NavidromeApiException(status)
            val type = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
            if (!type.startsWith("image/")) {
                val error = if (type == "application/json") connection.inputStream.bufferedReader().use { reader ->
                    runCatching {
                        JsonParser.parseReader(reader).asJsonObject.getAsJsonObject("subsonic-response")
                            ?.getAsJsonObject("error")?.get("code")?.asInt
                    }.getOrNull()
                } else null
                if (error == 70) return
                throw NavidromeApiException(error ?: 0)
            }
            val length = connection.contentLengthLong
            if (length > MaxCoverBytes) throw IOException("Navidrome cover art exceeds the size limit")
            val coroutine = currentCoroutineContext()
            var written = 0L
            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        coroutine.ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        written += count
                        if (written > MaxCoverBytes) throw IOException("Navidrome cover art exceeds the size limit")
                        output.write(buffer, 0, count)
                    }
                    if (written == 0L || (length >= 0 && written != length)) throw IOException("Incomplete Navidrome cover art")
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
        val destination = file(uri)
        Files.deleteIfExists(destination.toPath())
        File(directory, "${destination.name}.part").delete()
        File(directory, "${destination.name}.resume").delete()
    }

    fun recover(): Int {
        val files = directory.listFiles().orEmpty()
        files.filter { it.name.endsWith(".part") }.forEach { partial ->
            val resumeFile = File(directory, "${partial.nameWithoutExtension}.resume")
            if (readResume(partial, resumeFile) == null) {
                partial.delete()
                resumeFile.delete()
            }
        }
        files.filter { it.name.endsWith(".resume") && !File(directory, "${it.nameWithoutExtension}.part").exists() }
            .forEach { it.delete() }
        return files.count { it.isFile && it.name.length == 64 && it.length() > 0 }
    }

    private fun readResume(partial: File, metadata: File): DownloadResume? {
        if (!partial.isFile || !metadata.isFile || metadata.length() !in 1..1024) return null
        return try {
            val lines = metadata.readLines()
            val total = lines.firstOrNull()?.toLongOrNull() ?: return null
            val validator = lines.getOrNull(1)?.takeIf { lines.size == 2 && it.isNotBlank() } ?: return null
            if (partial.length() in 1 until total) DownloadResume(total, validator) else null
        } catch (_: IOException) {
            null
        }
    }

    private fun file(uri: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(directory, name)
    }
}

private fun HttpURLConnection.validator(): String? =
    getHeaderField("ETag")?.takeIf { it.startsWith('"') && it.endsWith('"') }
        ?: getHeaderField("Last-Modified")?.takeIf(String::isNotBlank)
