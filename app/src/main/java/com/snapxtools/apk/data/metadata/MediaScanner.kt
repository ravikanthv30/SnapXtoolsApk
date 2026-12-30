package com.snapxtools.apk.data.metadata

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

data class ScannedMediaItem(
    val uri: Uri,
    val displayName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val dateModifiedSec: Long,
    val width: Int,
    val height: Int,
)

data class ExifMetadata(
    val captureTsSec: Double?,
    val tsSource: String, // exif | filename | none
    val gpsLat: Double?,
    val gpsLon: Double?,
    val fNumber: Double?,
    val focalLength: Double?,
)

object MediaScanner {

    /**
     * Queries MediaStore for photos in a relative path prefix (default: "DCIM/Camera").
     * Automatically skips app-managed "_CleanupFolder/" and "Albums/" subfolders.
     */
    fun discoverPhotos(
        context: Context,
        folderPrefix: String = "DCIM/Camera",
        topLevelOnly: Boolean = false,
    ): List<ScannedMediaItem> {
        val results = mutableListOf<ScannedMediaItem>()
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
        )

        val normPrefix = folderPrefix.trim().trim('/')
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf("$normPrefix%")
        val sortOrder = "${MediaStore.Images.Media.DATE_MODIFIED} DESC"

        context.contentResolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val relCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
            val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)

            while (cursor.moveToNext()) {
                val rel = cursor.getString(relCol) ?: ""
                val relLower = rel.lowercase(Locale.US)
                if (relLower.contains("_cleanupfolder") || relLower.contains("/albums/")) continue
                if (topLevelOnly && rel.trim('/').lowercase(Locale.US) != normPrefix.lowercase(Locale.US)) continue

                val id = cursor.getLong(idCol)
                results += ScannedMediaItem(
                    uri = ContentUris.withAppendedId(collection, id),
                    displayName = cursor.getString(nameCol) ?: "",
                    relativePath = rel,
                    sizeBytes = cursor.getLong(sizeCol),
                    dateModifiedSec = cursor.getLong(modCol),
                    width = cursor.getInt(wCol),
                    height = cursor.getInt(hCol),
                )
            }
        }
        return results
    }

    /** Extracts EXIF date, GPS (requires ACCESS_MEDIA_LOCATION on Android 10+), aperture, focal length. */
    fun readExifMetadata(context: Context, item: ScannedMediaItem): ExifMetadata {
        val originalUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { MediaStore.setRequireOriginal(item.uri) }.getOrDefault(item.uri)
        } else {
            item.uri
        }

        return runCatching {
            context.contentResolver.openInputStream(originalUri)?.use { stream ->
                val exif = ExifInterface(stream)
                val exifTs = parseExifTimestampSec(exif)
                val fnTs = if (exifTs == null) ImageOps.parseFilenameTimestampSec(item.displayName) else null
                val ts = exifTs ?: fnTs
                val tsSrc = when {
                    exifTs != null -> "exif"
                    fnTs != null -> "filename"
                    else -> "none"
                }
                val latLong = exif.latLong
                val fNum = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, Double.NaN)
                    .takeIf { !it.isNaN() && it > 0.0 }
                val focal = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, Double.NaN)
                    .takeIf { !it.isNaN() && it > 0.0 }
                ExifMetadata(
                    captureTsSec = ts,
                    tsSource = tsSrc,
                    gpsLat = latLong?.getOrNull(0),
                    gpsLon = latLong?.getOrNull(1),
                    fNumber = fNum,
                    focalLength = focal,
                )
            } ?: run {
                val fnTs = ImageOps.parseFilenameTimestampSec(item.displayName)
                ExifMetadata(fnTs, if (fnTs != null) "filename" else "none", null, null, null, null)
            }
        }.getOrElse {
            val fnTs = ImageOps.parseFilenameTimestampSec(item.displayName)
            ExifMetadata(fnTs, if (fnTs != null) "filename" else "none", null, null, null, null)
        }
    }

    /**
     * Memory-safe working-resolution decode for Samsung S23 Ultra 12/50/200 MP photos.
     * Always keeps original (width, height) from MediaStore for resolution ranking.
     */
    fun decodeWorkingBitmap(context: Context, uri: Uri, maxSide: Int = 1600): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = max(info.size.width, info.size.height)
                if (longest > maxSide) {
                    val scale = maxSide.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        max(1, (info.size.width * scale).toInt()),
                        max(1, (info.size.height * scale).toInt())
                    )
                }
            }
        }.getOrNull()
    }

    private fun parseExifTimestampSec(exif: ExifInterface): Double? {
        val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            ?: return null
        val fmt = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return runCatching { fmt.parse(raw)?.time?.div(1000.0) }.getOrNull()
    }
}
