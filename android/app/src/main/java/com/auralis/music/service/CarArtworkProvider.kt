package com.auralis.music.service

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import java.io.FileNotFoundException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Only the car receives read permission. Never accept a caller-supplied URL or file path. */
class CarArtworkProvider : ContentProvider() {
    companion object {
        const val AUTO = "com.google.android.projection.gearhead"
        private val covers = LruCache<String, String>(2000)
        private fun root(context: Context) = Uri.parse("content://${context.packageName}.carart/covers")

        fun grantRead(context: Context) {
            context.grantUriPermission(AUTO, root(context),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        }

        fun cover(context: Context, source: String?): Uri? {
            if (source.isNullOrBlank()) return null
            val key = UUID.nameUUIDFromBytes(source.toByteArray()).toString()
            covers.put(key, source)
            return root(context).buildUpon().appendPath(key).build()
        }
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/jpeg"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val app = requireNotNull(context)
        val source = if (mode == "r") uri.lastPathSegment?.let(covers::get) else null
        if (source == null) throw FileNotFoundException()
        return openPipeHelper(uri, getType(uri), null, source) { pipe, _, _, _, model ->
            // The image loader shares the phone's disk and memory cache. Only decode visible rows.
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe).use { output ->
                    val request = ImageRequest.Builder(app).data(model).size(320).allowHardware(false).build()
                    val drawable = runBlocking { withTimeoutOrNull(8000) { app.imageLoader.execute(request).drawable } }
                    drawable?.toBitmap()?.compress(Bitmap.CompressFormat.JPEG, 88, output)
                }
            }
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
