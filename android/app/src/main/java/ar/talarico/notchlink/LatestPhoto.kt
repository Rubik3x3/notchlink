// Sends each new photo or screenshot to the Mac's notch as soon as it is taken, ready to drag into any app. Android
// tells us when the photo library changes, so nothing runs in between. Off until the user turns it on (Setup).
// Started and stopped by NotchLinkService.
package ar.talarico.notchlink

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.util.Log

class LatestPhoto(private val context: Context) {
    private class Photo(val id: Long, val uri: Uri, val name: String, val size: Long)

    private var thread: HandlerThread? = null
    private var observer: ContentObserver? = null
    /** The newest photo already dealt with. */
    private var lastId = 0L

    /** Starts or stops watching, depending on the setting and the permission. Safe to call again at any time. */
    fun update() {
        val wanted = NotchLink.sharePhotos && allowed(context)
        if (wanted && observer == null) start() else if (!wanted) stop()
    }

    fun stop() {
        observer?.let { context.contentResolver.unregisterContentObserver(it) }
        observer = null
        thread?.quitSafely()
        thread = null
    }

    private fun start() {
        val thread = HandlerThread("notchlink-photos").apply { start() }
        val handler = Handler(thread.looper)
        this.thread = thread
        handler.post { lastId = newest()?.id ?: 0 }  // only what is taken from now on
        observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                // One photo causes several changes (created, written, rotated): act once they settle.
                handler.removeCallbacksAndMessages(this)
                handler.postDelayed({ sendNewest() }, this, 700)
            }
        }.also { context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, it) }
    }

    private fun sendNewest() {
        val photo = newest()?.takeIf { it.id > lastId } ?: return
        lastId = photo.id
        // Only to a Mac that is here now: a photo from an hour ago popping up later would be a nuisance.
        val mac = NotchLink.trustedMac()?.takeIf { known -> NotchLink.peers.toList().any { it.id == known.id } } ?: return
        runCatching { Client.photo(context, mac, photo.uri, photo.name, photo.size) }
            .onFailure { Log.w("NotchLink", "photo not sent", it) }
    }

    /** The newest finished photo from the camera or a screenshot; images saved by other apps don't count. */
    private fun newest(): Photo? {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.SIZE)
        val path = MediaStore.Images.Media.RELATIVE_PATH
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "$path LIKE 'DCIM/%' OR $path LIKE '%Screenshots%'")
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Images.Media._ID))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, 1)
        }
        return runCatching {
            context.contentResolver.query(images, columns, query, null)?.use { row ->
                if (!row.moveToFirst()) return null
                Photo(row.getLong(0), ContentUris.withAppendedId(images, row.getLong(0)), row.getString(1), row.getLong(2))
            }
        }.getOrNull()
    }

    companion object {
        /** The permission to read photos, which changed its name in Android 13. */
        val PERMISSION =
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
            else Manifest.permission.READ_EXTERNAL_STORAGE

        /** true with access to all photos. With "selected photos" Android never shows us the new ones. */
        fun allowed(context: Context) = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
    }
}
