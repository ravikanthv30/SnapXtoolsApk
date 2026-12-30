package com.snapxtools.apk.data.cache

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Persistent SQLite cache mirroring the SnapXtools PC schema.
 * Embeddings are stored as little-endian IEEE 754 float32 BLOBs.
 */
@Entity(tableName = "photos")
data class PhotoEntity(
    @PrimaryKey val uri: String,
    val size: Long,
    @ColumnInfo(name = "date_modified_sec") val dateModifiedSec: Long,
    val sha256: String,
    val width: Int,
    val height: Int,
    @ColumnInfo(name = "capture_ts") val captureTs: Double?,
    @ColumnInfo(name = "ts_source") val tsSource: String, // exif | filename | none
    @ColumnInfo(name = "gps_lat") val gpsLat: Double?,
    @ColumnInfo(name = "gps_lon") val gpsLon: Double?,
    val sharpness: Double,
    @ColumnInfo(name = "f_number") val fNumber: Double?,
    @ColumnInfo(name = "focal_length") val focalLength: Double?,
    @ColumnInfo(name = "bg_sharpness") val bgSharpness: Double?,
    @ColumnInfo(name = "scene_model") val sceneModel: String?,
    @ColumnInfo(name = "scene_dim") val sceneDim: Int?,
    @ColumnInfo(name = "scene_emb", typeAffinity = ColumnInfo.BLOB) val sceneEmb: ByteArray?,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
)

@Entity(
    tableName = "faces",
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["uri"],
            childColumns = ["photo_uri"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("photo_uri")]
)
data class FaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "photo_uri") val photoUri: String,
    @ColumnInfo(name = "face_index") val faceIndex: Int,
    @ColumnInfo(name = "det_score") val detScore: Double,
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
    @ColumnInfo(name = "landmarks_json") val landmarksJson: String?,
    val sharpness: Double,
    @ColumnInfo(name = "eyes_open_score") val eyesOpenScore: Double?,
    @ColumnInfo(name = "eye_source") val eyeSource: String?,
    @ColumnInfo(name = "emb_model") val embModel: String?,
    @ColumnInfo(name = "emb_dim") val embDim: Int?,
    @ColumnInfo(name = "emb", typeAffinity = ColumnInfo.BLOB) val emb: ByteArray?,
)

/** Stores the latest scan/sort snapshot so opening the app shows results immediately. */
@Entity(tableName = "run_snapshots")
data class RunSnapshotEntity(
    @PrimaryKey val tool: String, // "snapsweep" | "snapsort"
    @ColumnInfo(name = "run_at_ms") val runAtMs: Long,
    @ColumnInfo(name = "elapsed_ms") val elapsedMs: Long,
    @ColumnInfo(name = "total_photos") val totalPhotos: Int,
    @ColumnInfo(name = "new_photos_processed") val newPhotosProcessed: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
    @ColumnInfo(name = "primary_count") val primaryCount: Int, // groups or albums
    @ColumnInfo(name = "secondary_count") val secondaryCount: Int, // duplicates or photos in albums
    @ColumnInfo(name = "savings_bytes") val savingsBytes: Long,
    @ColumnInfo(name = "plan_json") val planJson: String,
)

@Dao
interface PhotoCacheDao {
    @Query("SELECT * FROM photos WHERE uri = :uri AND size = :size AND date_modified_sec = :dateModifiedSec LIMIT 1")
    suspend fun getFreshPhoto(uri: String, size: Long, dateModifiedSec: Long): PhotoEntity?

    @Query("SELECT * FROM photos")
    suspend fun getAllPhotos(): List<PhotoEntity>

    @Query("SELECT uri FROM photos")
    suspend fun getAllUris(): List<String>

    @Query("SELECT COUNT(*) FROM photos")
    suspend fun countPhotos(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPhotos(photos: List<PhotoEntity>)

    @Query("DELETE FROM photos WHERE uri IN (:uris)")
    suspend fun deleteByUris(uris: List<String>)

    @Query("SELECT * FROM faces WHERE photo_uri = :photoUri ORDER BY face_index ASC")
    suspend fun getFacesForPhoto(photoUri: String): List<FaceEntity>

    @Query("DELETE FROM faces WHERE photo_uri = :photoUri")
    suspend fun deleteFacesForPhoto(photoUri: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFaces(faces: List<FaceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSnapshot(snapshot: RunSnapshotEntity)

    @Query("SELECT * FROM run_snapshots WHERE tool = :tool LIMIT 1")
    fun observeSnapshot(tool: String): Flow<RunSnapshotEntity?>

    @Query("SELECT * FROM run_snapshots WHERE tool = :tool LIMIT 1")
    suspend fun getSnapshot(tool: String): RunSnapshotEntity?
}

@Database(
    entities = [PhotoEntity::class, FaceEntity::class, RunSnapshotEntity::class],
    version = 1,
    exportSchema = false
)
abstract class PhotoCacheDb : RoomDatabase() {
    abstract fun dao(): PhotoCacheDao

    companion object {
        @Volatile
        private var INSTANCE: PhotoCacheDb? = null

        fun getInstance(context: Context): PhotoCacheDb {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PhotoCacheDb::class.java,
                    "snapxtools_cache.sqlite"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
