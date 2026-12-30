package com.snapxtools.apk.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.snapxtools.apk.SnapXtoolsApp
import com.snapxtools.apk.data.cache.PhotoEntity
import com.snapxtools.apk.data.cache.RunSnapshotEntity
import com.snapxtools.apk.data.config.AppConfig
import com.snapxtools.apk.data.metadata.ImageOps
import com.snapxtools.apk.data.metadata.MediaScanner
import com.snapxtools.apk.domain.AlbumsEngine
import com.snapxtools.apk.domain.PhotoData
import com.snapxtools.apk.domain.VectorMath
import com.snapxtools.apk.ml.ClipTextEncoder
import com.snapxtools.apk.ml.OnnxModelManager
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Standalone SnapSort worker:
 * - Reuses existing Room cache (finishes in ~1-2s after a SnapSweep scan!)
 * - Skips YuNet/SFace completely for speed
 * - Uses CLIP Text + competing neutral prompts for offline event tags
 */
class SnapSortWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun doWork(): Result {
        val startMs = System.currentTimeMillis()
        val app = applicationContext as SnapXtoolsApp
        val settings = app.prefs.settingsFlow.first()

        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(applicationContext, perm) != PackageManager.PERMISSION_GRANTED) {
            return Result.failure(workDataOf("error" to "Photo permission not granted."))
        }

        val cfg = AppConfig.loadFromAssets(applicationContext)
        val dao = app.cacheDb.dao()
        val modelMgr = OnnxModelManager(applicationContext)

        setProgress(workDataOf("stage" to "discovering", "message" to "Loading cached photo index...", "current" to 0, "total" to 0))
        val discovered = MediaScanner.discoverPhotos(applicationContext, settings.selectedFolder, topLevelOnly = true)
        // Skip photos already copied/sorted into albums or explicitly skipped by the user
        val excludedUris = settings.sortedUris + settings.skippedSortUris
        val eligible = discovered.filterNot { it.uri.toString() in excludedUris }
        val cachedByUri = dao.getAllPhotos().associateBy { it.uri }

        val photos = mutableListOf<PhotoData>()
        var clipOnlyPipeline: ai.onnxruntime.OrtSession? = null
        val env = ai.onnxruntime.OrtEnvironment.getEnvironment()

        try {
            for ((idx, item) in eligible.withIndex()) {
                if (isStopped) break
                val uriStr = item.uri.toString()
                val hit = cachedByUri[uriStr]
                if (hit != null && hit.size == item.sizeBytes && hit.dateModifiedSec == item.dateModifiedSec && hit.sceneEmb != null) {
                    photos += PhotoData(
                        uri = uriStr,
                        displayName = item.displayName,
                        size = item.sizeBytes,
                        dateModifiedSec = item.dateModifiedSec,
                        sha256 = hit.sha256,
                        width = hit.width,
                        height = hit.height,
                        captureTs = hit.captureTs,
                        tsSource = hit.tsSource,
                        gpsLat = hit.gpsLat,
                        gpsLon = hit.gpsLon,
                        sharpness = hit.sharpness,
                        sceneModel = hit.sceneModel,
                        sceneEmb = VectorMath.unpackFloat32(hit.sceneEmb, hit.sceneDim),
                    )
                    continue
                }

                // Cold photo fallback: read EXIF + encode scene embedding only (skip face detection)
                setProgress(
                    workDataOf(
                        "stage" to "indexing",
                        "current" to idx + 1,
                        "total" to discovered.size,
                        "elapsedMs" to (System.currentTimeMillis() - startMs),
                        "message" to "Indexing ${item.displayName}..."
                    )
                )
                val meta = MediaScanner.readExifMetadata(applicationContext, item)
                var sceneVec: FloatArray? = null
                if (modelMgr.clipVisionFile.exists()) {
                    runCatching {
                        if (clipOnlyPipeline == null) {
                            clipOnlyPipeline = modelMgr.openSession(modelMgr.clipVisionFile, useNnapi = false)
                        }
                        val rawBmp = MediaScanner.decodeWorkingBitmap(applicationContext, item.uri, 512)
                        if (rawBmp != null) {
                            val rgb = if (rawBmp.config != Bitmap.Config.ARGB_8888) {
                                val c = rawBmp.copy(Bitmap.Config.ARGB_8888, false)
                                rawBmp.recycle()
                                c
                            } else rawBmp
                            sceneVec = encodeClipOnly(env, clipOnlyPipeline!!, rgb)
                            rgb.recycle()
                        }
                    }
                }
                val entity = PhotoEntity(
                    uri = uriStr,
                    size = item.sizeBytes,
                    dateModifiedSec = item.dateModifiedSec,
                    sha256 = hit?.sha256 ?: "",
                    width = item.width,
                    height = item.height,
                    captureTs = meta.captureTsSec,
                    tsSource = meta.tsSource,
                    gpsLat = meta.gpsLat,
                    gpsLon = meta.gpsLon,
                    sharpness = hit?.sharpness ?: 0.0,
                    fNumber = meta.fNumber,
                    focalLength = meta.focalLength,
                    bgSharpness = hit?.bgSharpness,
                    sceneModel = if (sceneVec != null) "clip-vit-base-patch32-vision-int8" else null,
                    sceneDim = sceneVec?.size,
                    sceneEmb = sceneVec?.let { VectorMath.packFloat32(it) },
                    updatedAtMs = System.currentTimeMillis(),
                )
                dao.upsertPhotos(listOf(entity))
                photos += PhotoData(
                    uri = uriStr,
                    displayName = item.displayName,
                    size = item.sizeBytes,
                    dateModifiedSec = item.dateModifiedSec,
                    sha256 = entity.sha256,
                    width = entity.width,
                    height = entity.height,
                    captureTs = entity.captureTs,
                    tsSource = entity.tsSource,
                    gpsLat = entity.gpsLat,
                    gpsLon = entity.gpsLon,
                    sharpness = entity.sharpness,
                    sceneModel = entity.sceneModel,
                    sceneEmb = sceneVec,
                )
            }
        } finally {
            runCatching { clipOnlyPipeline?.close() }
        }

        setProgress(workDataOf("stage" to "sorting", "current" to discovered.size, "total" to discovered.size, "message" to "Grouping trips, outings & events..."))

        val eventEmbs = HashMap<String, FloatArray>()
        val neutralEmbs = HashMap<String, FloatArray>()
        if (modelMgr.albumTextModelsPresent()) {
            runCatching {
                ClipTextEncoder(modelMgr).use { enc ->
                    cfg.albums.labels.forEach { (k, v) -> eventEmbs[k] = enc.encode(v) }
                    cfg.albums.neutralLabels.forEach { (k, v) -> neutralEmbs[k] = enc.encode(v) }
                }
            }.onFailure { Log.w(TAG, "Text model unavailable: ${it.message}") }
        }

        val effAlbumsCfg = if (settings.homeCityQuery.isNotBlank()) {
            cfg.albums.copy(homeQuery = settings.homeCityQuery)
        } else cfg.albums

        val savedPlaces = app.prefs.decodeSavedPlaces(settings.savedPlaceNames)
        val elapsedMs = System.currentTimeMillis() - startMs
        val plan = AlbumsEngine.buildSmartAlbumPlan(
            photos = photos,
            cfg = effAlbumsCfg,
            context = applicationContext,
            eventEmbs = eventEmbs,
            neutralEmbs = neutralEmbs,
            minAlbumPhotos = settings.minAlbumPhotos,
            enableOnlinePoi = settings.enableOnlinePoiLookup,
            savedPlaces = savedPlaces,
            elapsedMs = elapsedMs,
        ).copy(totalPhotos = discovered.size)

        dao.saveSnapshot(
            RunSnapshotEntity(
                tool = "snapsort",
                runAtMs = System.currentTimeMillis(),
                elapsedMs = elapsedMs,
                totalPhotos = discovered.size,
                newPhotosProcessed = eligible.size,
                totalBytes = 0L,
                primaryCount = plan.totalAlbums,
                secondaryCount = plan.photosInAlbums,
                savingsBytes = 0L,
                planJson = json.encodeToString(plan),
            )
        )
        return Result.success()
    }

    private fun encodeClipOnly(env: ai.onnxruntime.OrtEnvironment, sess: ai.onnxruntime.OrtSession, rgb: Bitmap): FloatArray {
        val mean = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
        val std = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)
        val size = 224
        val short = minOf(rgb.width, rgb.height)
        val cropped = Bitmap.createBitmap(rgb, (rgb.width - short) / 2, (rgb.height - short) / 2, short, short)
        val resized = Bitmap.createScaledBitmap(cropped, size, size, true)
        val px = IntArray(size * size)
        resized.getPixels(px, 0, size, 0, 0, size, size)
        val plane = size * size
        val data = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val c = px[i]
            data[i] = (android.graphics.Color.red(c) / 255f - mean[0]) / std[0]
            data[plane + i] = (android.graphics.Color.green(c) / 255f - mean[1]) / std[1]
            data[2 * plane + i] = (android.graphics.Color.blue(c) / 255f - mean[2]) / std[2]
        }
        val inputName = sess.inputNames.first()
        ai.onnxruntime.OnnxTensor.createTensor(env, java.nio.FloatBuffer.wrap(data), longArrayOf(1, 3, 224, 224)).use { t ->
            sess.run(mapOf(inputName to t)).use { res ->
                val outOpt = res.get("image_embeds")
                val raw = if (outOpt.isPresent) outOpt.get().value else res[0].value
                val row = (raw as? Array<*>)?.firstOrNull() as? FloatArray
                    ?: error("Unexpected CLIP vision output type: ${raw?.javaClass}")
                val vec = row.copyOf()
                var ns = 0.0
                for (v in vec) ns += v * v
                val norm = kotlin.math.sqrt(ns).toFloat()
                if (norm > 1e-12f) for (i in vec.indices) vec[i] /= norm
                return vec
            }
        }
    }

    companion object {
        private const val TAG = "SnapSortWorker"
        const val UNIQUE_SORT = "snapxtools_manual_sort"

        fun runNow(context: Context) {
            val req = OneTimeWorkRequestBuilder<SnapSortWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_SORT, ExistingWorkPolicy.REPLACE, req)
        }

        fun cancelNow(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_SORT)
        }
    }
}
