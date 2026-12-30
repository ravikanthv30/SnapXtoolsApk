package com.snapxtools.apk.domain

import android.app.PendingIntent
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Safe, reversible photo actions matching SnapXtools PC v0.2:
 * - Trash: native Android 11+ MediaStore.createTrashRequest() (Recycle Bin)
 * - Cleanup folder: creates .nomedia inside _CleanupFolder/ so Gallery hides moved duplicates
 */
object SafeActions {

    fun createTrashIntent(context: Context, uris: List<Uri>): PendingIntent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || uris.isEmpty()) return null
        return MediaStore.createTrashRequest(context.contentResolver, uris, true)
    }

    /** Android 11+ one-tap confirmation to move photos in place inside DCIM/Camera/<AlbumName>/ (zero extra disk). */
    fun createWriteIntent(context: Context, uris: List<Uri>): PendingIntent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || uris.isEmpty()) return null
        return MediaStore.createWriteRequest(context.contentResolver, uris)
    }

    /** Moves photos into <baseFolder>/<folderName>/ (default DCIM/Camera/<AlbumName>/) by updating RELATIVE_PATH in place. */
    fun movePhotosInPlace(
        context: Context,
        baseFolder: String,
        folderName: String,
        items: List<AlbumPhotoItem>,
    ): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || items.isEmpty()) return 0
        var moved = 0
        val resolver = context.contentResolver
        val base = baseFolder.trim().trim('/')
        val cleanAlbum = folderName.trim().trim('/')
        val relPath = "$base/$cleanAlbum/"
        for (item in items) {
            runCatching {
                val values = android.content.ContentValues().apply {
                    put(MediaStore.Images.Media.RELATIVE_PATH, relPath)
                }
                val rows = resolver.update(Uri.parse(item.uri), values, null, null)
                if (rows > 0) moved++
            }
        }
        return moved
    }

    fun ensureCleanupNoMedia(): File {
        val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val cleanupDir = File(pictures, "_CleanupFolder").apply { mkdirs() }
        val noMedia = File(cleanupDir, ".nomedia")
        if (!noMedia.exists()) {
            runCatching { noMedia.createNewFile() }
        }
        return cleanupDir
    }

    /** Safely copies selected photos into Pictures/Albums/<folderName>/ via MediaStore (originals untouched). */
    fun copyPhotosToAlbum(context: Context, folderName: String, items: List<AlbumPhotoItem>): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || items.isEmpty()) return 0
        var copied = 0
        val resolver = context.contentResolver
        val relPath = "Pictures/Albums/${folderName.trim().trim('/')}"
        for (item in items) {
            runCatching {
                val values = android.content.ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, item.displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, guessMimeType(item.displayName))
                    put(MediaStore.Images.Media.RELATIVE_PATH, relPath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val dst = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching
                resolver.openInputStream(Uri.parse(item.uri))?.use { inp ->
                    resolver.openOutputStream(dst)?.use { out ->
                        inp.copyTo(out)
                    }
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(dst, values, null, null)
                copied++
            }
        }
        return copied
    }

    private fun guessMimeType(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".heic") || lower.endsWith(".heif") -> "image/heif"
            else -> "image/jpeg"
        }
    }
}
