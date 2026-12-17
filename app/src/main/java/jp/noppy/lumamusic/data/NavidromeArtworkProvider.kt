package jp.noppy.lumamusic.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import jp.noppy.lumamusic.LumaApp
import java.io.FileNotFoundException

class NavidromeArtworkProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        val app = context?.applicationContext as? LumaApp ?: throw FileNotFoundException()
        return openPipeHelper<Unit>(uri, "image/*", null, null) { output, artwork, _, _, _ ->
            ParcelFileDescriptor.AutoCloseOutputStream(output).use { target ->
                // A missing image is handled by the same placeholder as a local track without cover art.
                runCatching {
                    val request = app.navidrome.request(artwork, "getCoverArt", "size" to "768")
                    val connection = request.open()
                    try {
                        connection.outputStream.use { it.write(request.body) }
                        if (connection.responseCode == 200 && connection.contentType?.startsWith("image/") == true) {
                            connection.inputStream.use { it.copyTo(target) }
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
            }
        }
    }

    override fun getType(uri: Uri) = "image/*"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
