package jp.noppy.lumamusic.data

import android.content.Context
import android.net.Network
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.withTransaction
import jp.noppy.lumamusic.R
import jp.noppy.lumamusic.localizedText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class NavidromeAccount(val source: String, val address: String?, val username: String?)
internal data class NavidromeSaveProgress(val total: Int, val processed: Int = 0, val failed: Int = 0)

internal class NavidromeLibrary(private val context: Context, private val database: LibraryDatabase) {
    private val dao = database.library()
    private val credentials = NavidromeCredentials(context)
    private val changes = Mutex()
    private val offlineChanges = Mutex()
    private val batches = Mutex()
    private val offlineFiles = NavidromeOfflineFiles(File(context.filesDir, "navidrome-offline"))
    private val offlineArt = NavidromeOfflineFiles(File(context.filesDir, "navidrome-offline-artwork"))
    @Volatile private var offlineIndexReady = false
    val offlineTrackIds = flow {
        restoreOfflineIndex()
        emitAll(dao.trackIdsForFolder(NavidromeOfflineFolder).map { it.toSet() })
    }

    val account = dao.folders().map { folders ->
        withContext(Dispatchers.IO) {
            folders.firstOrNull { it.uri.isNavidromeUri }?.let { folder ->
                val source = Uri.parse(folder.uri).host ?: return@let null
                val server = credentials.read(source)
                NavidromeAccount(source, server?.address, server?.username)
            }
        }
    }.onStart {
        withContext(Dispatchers.IO) {
            changes.withLock {
                val activeSources = dao.folderList().asSequence().filter { it.uri.isNavidromeUri }
                    .mapNotNull { Uri.parse(it.uri).host }.toSet()
                credentials.retain(activeSources)
            }
        }
    }

    suspend fun connect(address: String, username: String, password: String): Int = change {
        val normalized = navidromeAddress(address) ?: fail(R.string.navidrome_invalid_address)
        val server = NavidromeServer(normalized, username.trim(), password)
        sync(server, saveCredentials = true)
    }

    suspend fun refresh(source: String): Int = change {
        if (!dao.hasFolder("$NavidromeScheme://$source")) fail(R.string.navidrome_sign_in_again)
        val server = credentials.read(source) ?: fail(R.string.navidrome_sign_in_again)
        sync(server, saveCredentials = false)
    }

    suspend fun disconnect() = change {
        val previous = dao.folderList().filter { it.uri.isNavidromeUri }
        database.withTransaction {
            previous.forEach {
                dao.clearRefs(it.uri)
                dao.deleteFolder(it.uri)
            }
        }
        previous.mapNotNull { Uri.parse(it.uri).host }.forEach(credentials::remove)
    }

    suspend fun hasTrack(track: Track): Boolean {
        if (offlineFile(track.uri) != null) return true
        val source = Uri.parse(track.uri).host ?: return false
        return credentials.read(source) != null && dao.hasTrackFolder(track.uri, "$NavidromeScheme://$source")
    }

    fun offlineFile(uri: String): File? = offlineFiles.saved(uri)
    fun offlineArtwork(uri: Uri): File? = offlineArt.saved(uri.toString())

    fun audioCacheKey(uri: Uri): String {
        val source = uri.host ?: throw IOException("Navidrome track is unavailable")
        val revision = dao.trackCacheRevision(uri.toString(), "$NavidromeScheme://$source")
            ?: throw IOException("Navidrome track is unavailable")
        return "$uri|$revision"
    }

    suspend fun restoreOfflineIndex() {
        if (offlineIndexReady) return
        withContext(Dispatchers.IO) {
            offlineChanges.withLock {
                if (offlineIndexReady) return@withLock
                val fileCount = offlineFiles.recover()
                offlineArt.recover()
                val indexed = dao.trackIdsForFolder(NavidromeOfflineFolder).first().toSet()
                val missing = indexed.filter { offlineFile(it) == null }
                // A process can stop between the filesystem update and the Room commit.
                val recovered = if (fileCount > indexed.size - missing.size) {
                    dao.navidromeTrackIds().filter { it !in indexed && offlineFile(it) != null }
                } else emptyList()
                if (missing.isNotEmpty() || recovered.isNotEmpty()) database.withTransaction {
                    missing.forEach { dao.removeRef(NavidromeOfflineFolder, it) }
                    dao.refs(recovered.map { TrackFolder(it, NavidromeOfflineFolder) })
                }
                offlineIndexReady = true
            }
        }
    }

    suspend fun saveOffline(track: Track, network: Network? = null) = withContext(Dispatchers.IO) {
        require(track.isNavidrome)
        restoreOfflineIndex()
        offlineChanges.withLock {
            if (offlineFile(track.uri) == null) {
                offlineFiles.download(track.uri, request(Uri.parse(track.uri), "download"), track.size, network)
            }
            withContext(NonCancellable) {
                dao.refs(listOf(TrackFolder(track.uri, NavidromeOfflineFolder)))
            }
            val artwork = track.artwork
            if (artwork != null && offlineArt.saved(artwork) == null) {
                val request = request(Uri.parse(artwork), "getCoverArt", "size" to NavidromeCoverSize, "f" to "json")
                offlineArt.downloadArtwork(artwork, request, network)
            }
        }
    }

    suspend fun saveMissingOffline(
        network: Network? = null, onProgress: (NavidromeSaveProgress) -> Unit = {},
    ): NavidromeSaveProgress = withContext(Dispatchers.IO) {
        restoreOfflineIndex()
        batches.withLock {
            val folder = dao.folderList().firstOrNull { it.uri.isNavidromeUri }
                ?: throw IOException(context.localizedText(R.string.navidrome_sign_in_again))
            val tracks = dao.tracksInFolder(folder.uri)
            var progress = NavidromeSaveProgress(tracks.size).also(onProgress)
            for (track in tracks) {
                if (offlineFile(track.uri) == null || track.artwork?.let { offlineArt.saved(it) == null } == true) {
                    try {
                        saveOffline(track, network)
                    } catch (_: IOException) {
                        progress = progress.copy(failed = progress.failed + 1)
                    }
                }
                progress = progress.copy(processed = progress.processed + 1).also(onProgress)
            }
            progress
        }
    }

    suspend fun removeOffline(track: Track) = withContext(Dispatchers.IO) {
        require(track.isNavidrome)
        restoreOfflineIndex()
        offlineChanges.withLock {
            withContext(NonCancellable) {
                database.withTransaction {
                    dao.removeRef(NavidromeOfflineFolder, track.uri)
                    offlineFiles.remove(track.uri)
                }
                track.artwork?.let { artwork ->
                    if (!dao.hasSavedArtwork(NavidromeOfflineFolder, artwork)) offlineArt.remove(artwork)
                }
            }
        }
    }

    fun request(uri: Uri, endpoint: String, vararg options: Pair<String, String>): NavidromeRequest {
        val path = uri.pathSegments
        val source = if (uri.scheme == NavidromeScheme && path.size == 1) uri.host
            else if (uri.authority == NavidromeArtworkAuthority && path.size == 2) path.first()
            else null
        return NavidromeApi(connectedServer(source)).request(endpoint, "id" to path.last(), *options)
    }

    suspend fun lyrics(track: Track): String {
        val uri = Uri.parse(track.uri)
        require(uri.scheme == NavidromeScheme)
        val id = uri.pathSegments.single()
        return NavidromeApi(connectedServer(uri.host)).lyrics(id, track.artist, track.title)
    }

    private fun connectedServer(source: String?): NavidromeServer =
        source?.takeIf { dao.hasFolder("$NavidromeScheme://$it") }?.let(credentials::read)
            ?: throw IOException("Navidrome connection unavailable")

    private suspend fun sync(server: NavidromeServer, saveCredentials: Boolean): Int {
        val tracks = NavidromeApi(server).tracks()
        val previous = dao.folderList().filter { it.uri.isNavidromeUri && it.uri != server.folderUri }
        val saved = (dao.tracksInFolder(NavidromeOfflineFolder) + dao.tracksInFolder(server.folderUri))
            .associate { it.uri to it.added }
        if (saveCredentials) credentials.write(server)
        database.withTransaction {
            previous.forEach {
                dao.clearRefs(it.uri)
                dao.deleteFolder(it.uri)
            }
            dao.folder(MusicFolder(server.folderUri, "Navidrome"))
            dao.clearRefs(server.folderUri)
            tracks.chunked(500).forEach { batch ->
                dao.upsertTracks(batch.map { track ->
                    saved[track.uri]?.let { track.copy(added = it) } ?: track
                })
                dao.refs(batch.map { TrackFolder(it.uri, server.folderUri) })
            }
        }
        previous.mapNotNull { Uri.parse(it.uri).host }.forEach(credentials::remove)
        return tracks.size
    }

    private suspend fun <T> change(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        changes.withLock {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: NavidromeUiException) {
                throw failure
            } catch (failure: NavidromeApiException) {
                fail(if (failure.code in setOf(40, 41, 43, 401, 403)) R.string.navidrome_auth_failed else R.string.navidrome_connection_failed)
            } catch (_: Exception) {
                fail(R.string.navidrome_connection_failed)
            }
        }
    }

    private fun fail(message: Int): Nothing = throw NavidromeUiException(context.localizedText(message))
}

private class NavidromeUiException(message: String) : IOException(message)

private class NavidromeCredentials(context: Context) {
    private val preferences = context.getSharedPreferences("navidrome_credentials", Context.MODE_PRIVATE)
    private val alias = "raffison.navidrome"

    fun read(source: String): NavidromeServer? = runCatching {
        val stored = preferences.getString(source, null) ?: return null
        val (iv, encrypted) = stored.split(':', limit = 2).map { Base64.decode(it, Base64.NO_WRAP) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        val data = JSONObject(cipher.doFinal(encrypted).toString(Charsets.UTF_8))
        NavidromeServer(data.getString("address"), data.getString("username"), data.getString("password"))
            .takeIf { it.source == source }
    }.getOrNull()

    fun write(server: NavidromeServer) {
        val data = JSONObject().put("address", server.address).put("username", server.username).put("password", server.password)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val stored = listOf(cipher.iv, cipher.doFinal(data.toString().toByteArray()))
            .joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
        check(preferences.edit().putString(server.source, stored).commit())
    }

    fun remove(source: String) {
        preferences.edit().remove(source).apply()
    }

    fun retain(sources: Set<String>) {
        val obsolete = preferences.all.keys - sources
        if (obsolete.isEmpty()) return
        val editor = preferences.edit()
        obsolete.forEach { editor.remove(it) }
        editor.apply()
    }

    @Synchronized
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }
}
