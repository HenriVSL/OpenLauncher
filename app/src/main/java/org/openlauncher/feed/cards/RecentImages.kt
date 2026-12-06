package org.openlauncher.feed.cards

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size

/**
 * Recent images from MediaStore for the Photos and Screenshots cards. Blocking: call off the main
 * thread. Without read access every query returns an empty list.
 */
object RecentImages {
    private const val SCREENSHOTS = "Screenshots"

    /** The runtime permission the Photos/Screenshots cards request when added. */
    val permission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasAccess(context: Context): Boolean {
        if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return true
        // Android 14 "Select photos": partial access still lists the chosen images.
        return Build.VERSION.SDK_INT >= 34 &&
            context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
    }

    fun query(context: Context, screenshots: Boolean, limit: Int): List<Uri> {
        if (limit <= 0 || !hasAccess(context)) return emptyList()
        val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val bucket = MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        val (selection, args) = if (Build.VERSION.SDK_INT >= 29) {
            val path = MediaStore.Images.Media.RELATIVE_PATH
            if (screenshots) "($bucket = ? OR $path LIKE ?)" to arrayOf(SCREENSHOTS, "%$SCREENSHOTS%")
            else "(IFNULL($bucket, '') != ? AND IFNULL($path, '') NOT LIKE ?)" to arrayOf(SCREENSHOTS, "%$SCREENSHOTS%")
        } else {
            if (screenshots) "$bucket = ?" to arrayOf(SCREENSHOTS) else "IFNULL($bucket, '') != ?" to arrayOf(SCREENSHOTS)
        }
        val qargs = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.Images.Media.DATE_ADDED} DESC")
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val out = ArrayList<Uri>()
        try {
            context.contentResolver.query(base, arrayOf(MediaStore.Images.Media._ID), qargs, null)?.use { c ->
                while (c.moveToNext() && out.size < limit) out += ContentUris.withAppendedId(base, c.getLong(0))
            }
        } catch (e: SecurityException) {
            return emptyList()
        } catch (e: IllegalArgumentException) {
            return emptyList()
        }
        return out
    }

    @Suppress("DEPRECATION")
    fun thumbnail(context: Context, uri: Uri, sizePx: Int): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            context.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
        } else {
            MediaStore.Images.Thumbnails.getThumbnail(context.contentResolver, ContentUris.parseId(uri), MediaStore.Images.Thumbnails.MINI_KIND, null)
        }
    } catch (e: Exception) {
        null
    }
}
