package jp.noppy.lumamusic.data

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import com.google.gson.Gson
import jp.noppy.lumamusic.core.LyricsDraft
import jp.noppy.lumamusic.core.decodeLyricsFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

internal class LyricsDraftStore(private val context: Context) {
    private val gson = Gson()

    suspend fun load(uri: String): LyricsDraft? = withContext(Dispatchers.IO) {
        val file = draftFile(uri)
        try {
            file.openRead().bufferedReader().use { gson.fromJson(it, LyricsDraft::class.java) }
        } catch (_: java.io.FileNotFoundException) {
            null
        }
    }

    suspend fun save(uri: String, draft: LyricsDraft) = withContext(Dispatchers.IO) {
        val file = draftFile(uri)
        val output = file.startWrite()
        try {
            output.write(gson.toJson(draft).toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    suspend fun delete(uri: String) = withContext(Dispatchers.IO) { draftFile(uri).delete() }

    suspend fun import(uri: Uri): String = withContext(Dispatchers.IO) {
        requireNotNull(context.contentResolver.openInputStream(uri)).use(::decodeLyricsFile)
    }

    suspend fun export(uri: Uri, text: String) = withContext(Dispatchers.IO) {
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
            output.write(text.toByteArray(Charsets.UTF_8))
        }
    }

    private fun draftFile(uri: String): AtomicFile {
        val key = UUID.nameUUIDFromBytes(uri.toByteArray())
        return AtomicFile(File(context.filesDir, "lyrics-drafts/$key.json"))
    }
}
