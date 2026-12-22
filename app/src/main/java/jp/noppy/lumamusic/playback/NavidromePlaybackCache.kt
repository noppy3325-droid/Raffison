package jp.noppy.lumamusic.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import jp.noppy.lumamusic.data.NavidromeLibrary
import jp.noppy.lumamusic.data.NavidromeCoverSize
import jp.noppy.lumamusic.data.NavidromeScheme
import java.io.File
import java.io.IOException
import java.io.OutputStream

private const val NavidromeCacheLimitBytes = 2L * 1024 * 1024 * 1024

@OptIn(UnstableApi::class)
internal class NavidromePlaybackCache(context: Context, private val library: NavidromeLibrary) {
    private val cache by lazy {
        val instance = SimpleCache(
            File(context.cacheDir, "navidrome-playback"),
            LeastRecentlyUsedCacheEvictor(NavidromeCacheLimitBytes),
            StandaloneDatabaseProvider(context),
        )
        try {
            instance.checkInitialization()
            instance
        } catch (_: IOException) {
            instance.release()
            null
        }
    }
    private val audioSource by lazy { cached(upstream("stream", "format" to "raw")) }
    private val artworkSource by lazy { cached(upstream("getCoverArt", "size" to NavidromeCoverSize), blockOnCache = true) }

    fun audioFactory(local: DataSource.Factory): DataSource.Factory = DataSource.Factory {
        object : DataSource {
            private val listeners = mutableListOf<TransferListener>()
            private var opened: DataSource? = null
            private val localSource = lazy { local.createDataSource().also { source -> listeners.forEach(source::addTransferListener) } }
            private val cachedSource = lazy {
                audioSource.createDataSource().also { source -> listeners.forEach(source::addTransferListener) }
            }

            override fun addTransferListener(transferListener: TransferListener) {
                listeners.add(transferListener)
                if (localSource.isInitialized()) localSource.value.addTransferListener(transferListener)
                if (cachedSource.isInitialized()) cachedSource.value.addTransferListener(transferListener)
            }

            override fun open(dataSpec: DataSpec): Long {
                check(opened == null)
                val remote = dataSpec.uri.scheme == NavidromeScheme
                val saved = if (remote) library.offlineFile(dataSpec.uri.toString()) else null
                val delegate = if (remote && saved == null) cachedSource.value else localSource.value
                val spec = when {
                    saved != null -> dataSpec.withUri(Uri.fromFile(saved))
                    remote -> {
                        // Navidrome tracks are finite even behind a proxy that omits Content-Length.
                        val flags = (dataSpec.flags or DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION) and
                            DataSpec.FLAG_DONT_CACHE_IF_LENGTH_UNKNOWN.inv()
                        dataSpec.buildUpon()
                            .setFlags(flags)
                            .setKey(library.audioCacheKey(dataSpec.uri))
                            .build()
                    }
                    else -> dataSpec
                }
                opened = delegate
                return delegate.open(spec)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                checkNotNull(opened).read(buffer, offset, length)

            override fun getUri(): Uri? = opened?.uri

            override fun getResponseHeaders(): Map<String, List<String>> = opened?.responseHeaders.orEmpty()

            override fun close() {
                val delegate = opened
                opened = null
                delegate?.close()
            }
        }
    }

    fun copyArtwork(uri: Uri, destination: OutputStream) {
        library.offlineArtwork(uri)?.let { saved ->
            saved.inputStream().use { it.copyTo(destination) }
            return
        }
        DataSourceInputStream(artworkSource.createDataSource(), DataSpec(uri)).use { it.copyTo(destination) }
    }

    private fun cached(upstream: DataSource.Factory, blockOnCache: Boolean = false): DataSource.Factory {
        val local = cache ?: return upstream
        val flags = CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR or
            (if (blockOnCache) CacheDataSource.FLAG_BLOCK_ON_CACHE else 0)
        return CacheDataSource.Factory()
            .setCache(local)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(flags)
    }

    private fun upstream(endpoint: String, vararg options: Pair<String, String>): DataSource.Factory {
        val http = DefaultHttpDataSource.Factory().setContentTypePredicate { contentType ->
            val type = contentType.orEmpty().lowercase()
            if (endpoint == "getCoverArt") type.startsWith("image/")
            else !type.startsWith("text/") && "xml" !in type && "json" !in type
        }
        return ResolvingDataSource.Factory(http) { spec ->
            val request = library.request(spec.uri, endpoint, *options)
            spec.buildUpon()
                .setUri(request.url)
                .setHttpMethod(DataSpec.HTTP_METHOD_POST)
                .setHttpBody(request.body)
                .setHttpRequestHeaders(spec.httpRequestHeaders + ("Content-Type" to "application/x-www-form-urlencoded"))
                .build()
        }
    }
}
