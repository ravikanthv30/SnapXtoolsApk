package com.snapxtools.apk.worker

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.snapxtools.apk.SnapXtoolsApp
import com.snapxtools.apk.data.cache.FaceEntity
import com.snapxtools.apk.data.cache.PhotoEntity
import com.snapxtools.apk.data.cache.RunSnapshotEntity
import com.snapxtools.apk.data.config.AppConfig
import com.snapxtools.apk.data.metadata.ImageOps
import com.snapxtools.apk.data.metadata.MediaScanner
import com.snapxtools.apk.data.prefs.ScanSchedule
import com.snapxtools.apk.domain.ClusteringEngine
import com.snapxtools.apk.domain.FaceData
import com.snapxtools.apk.domain.PhotoData
import com.snapxtools.apk.domain.PlanGroup
import com.snapxtools.apk.domain.RankingEngine
import com.snapxtools.apk.domain.SweepPlan
import com.snapxtools.apk.domain.VectorMath
import com.snapxtools.apk.ml.OnnxModelManager
import com.snapxtools.apk.ml.OnnxPipeline
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit

/**
 * Full incremental SnapSweep worker:
 * 1. Discovers photos in MediaStore (default DCIM/Camera) and prunes externally deleted URIs.
 * 2. Runs on-device ONNX inference (CLIP Vision + YuNet + SFace) only for uncached/modified photos.
 * 3. Clusters & ranks with exact PC v0.2 parity (portrait-safe, Diff People Count keepers).
 * 4. Saves SweepPlan JSON into Room run_snapshots and updates progress continuously.
 * 5. Never auto-deletes or moves photos.
 */
class PeriodicScanWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun doWork(): Result {
        val startMs = System.currentTimeMillis()
        val app = applicationContext as SnapXtoolsApp
        val settings = app.prefs.settingsFlow.first()

        if (!hasImagePermission(applicationContext)) {
            setProgress(workDataOf("stage" to "error", "message" to "Photo permission not granted."))
            return Result.failure()
        }

        val modelMgr = OnnxModelManager(applicationContext)
        if (!modelMgr.allCoreModelsPresent()) {
            val missing = modelMgr.missingCoreModelNames().joinToString(", ")
            setProgress(workDataOf("stage" to "error", "message" to "Missing ONNX models: $missing"))
            return Result.failure(workDataOf("error" to "Missing models: $missing"))
        }

        val cfg = AppConfig.loadFromAssets(applicationContext)
        val dao = app.cacheDb.dao()

        setProgress(workDataOf("stage" to "discovering", "message" to "Discovering photos...", "current" to 0, "total" to 0))
        val discovered = MediaScanner.discoverPhotos(applicationContext, settings.selectedFolder)
        val liveUris = discovered.map { it.uri.toString() }.toSet()

        // Prune photos deleted outside the app (e.g. Samsung Gallery)
        val cachedUris = dao.getAllUris()
        val stale = cachedUris.filterNot { it in liveUris }
        if (stale.isNotEmpty()) {
            stale.chunked(200).forEach { dao.deleteByUris(it) }
        }

        val records = mutableListOf<PhotoData>()
        var cacheHits = 0
        var newAnalyzed = 0
        var errors = 0
        val total = discovered.size

        setProgress(workDataOf("stage" to "loading_models", "message" to "Loading local ONNX models...", "current" to 0, "total" to total))

        val pipeline = try {
            OnnxPipeline(modelMgr, useNnapi = false)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to open ONNX sessions", t)
            setProgress(workDataOf("stage" to "error", "message" to "Model load failed: ${t.message}"))
            return Result.failure(workDataOf("error" to (t.message ?: "Model load failed")))
        }

        pipeline.use { onnx ->
            for ((idx, item) in discovered.withIndex()) {
                if (isStopped) break
                val uriStr = item.uri.toString()
                val cached = dao.getFreshPhoto(uriStr, item.sizeBytes, item.dateModifiedSec)
                if (cached != null && cached.sceneModel == onnx.sceneModelName && cached.sceneEmb != null) {
                    val faceRows = dao.getFacesForPhoto(uriStr)
                    val faces = faceRows.map { fr ->
                        FaceData(
                            faceIndex = fr.faceIndex,
                            detScore = fr.detScore,
                            x1 = fr.x1,
                            y1 = fr.y1,
                            x2 = fr.x2,
                            y2 = fr.y2,
                            landmarks = fr.landmarksJson?.let { runCatching { json.decodeFromString<List<List<Double>>>(it) }.getOrNull() },
                            sharpness = fr.sharpness,
                            eyesOpenScore = fr.eyesOpenScore,
                            eyeSource = fr.eyeSource ?: "none",
                            embModel = fr.embModel,
                            emb = VectorMath.unpackFloat32(fr.emb, fr.embDim),
                        )
                    }
                    records += PhotoData(
                        uri = uriStr,
                        displayName = item.displayName,
                        size = item.sizeBytes,
                        dateModifiedSec = item.dateModifiedSec,
                        sha256 = cached.sha256,
                        width = cached.width,
                        height = cached.height,
                        captureTs = cached.captureTs,
                        tsSource = cached.tsSource,
                        gpsLat = cached.gpsLat,
                        gpsLon = cached.gpsLon,
                        sharpness = cached.sharpness,
                        fNumber = cached.fNumber,
                        focalLength = cached.focalLength,
                        bgSharpness = cached.bgSharpness,
                        sceneModel = cached.sceneModel,
                        sceneEmb = VectorMath.unpackFloat32(cached.sceneEmb, cached.sceneDim),
                        faces = faces,
                    )
                    cacheHits++
                    if (idx == 0 || (idx + 1) % 5 == 0 || idx + 1 == total) {
                        setProgress(
                            workDataOf(
                                "stage" to "analyzing",
                                "current" to idx + 1,
                                "total" to total,
                                "file" to item.displayName,
                                "cacheHits" to cacheHits,
                                "elapsedMs" to (System.currentTimeMillis() - startMs),
                                "message" to "Cached: ${item.displayName}"
                            )
                        )
                    }
                    continue
                }

                try {
                    setProgress(
                        workDataOf(
                            "stage" to "analyzing",
                            "current" to idx,
                            "total" to total,
                            "file" to item.displayName,
                            "cacheHits" to cacheHits,
                            "elapsedMs" to (System.currentTimeMillis() - startMs),
                            "message" to "Analyzing ${item.displayName}..."
                        )
                    )
                    val meta = MediaScanner.readExifMetadata(applicationContext, item)
                    val rawBmp = MediaScanner.decodeWorkingBitmap(applicationContext, item.uri, maxSide = 1600)
                    if (rawBmp == null) {
                        errors++
                        continue
                    }
                    val rgb = if (rawBmp.config != Bitmap.Config.ARGB_8888) {
                        val copy = rawBmp.copy(Bitmap.Config.ARGB_8888, false)
                        rawBmp.recycle()
                        copy
                    } else rawBmp

                    val sha = ImageOps.computeSha256(applicationContext, item.uri)
                    val sharp = ImageOps.laplacianVariance(rgb)
                    val sceneEmb = onnx.encodeScene(rgb)
                    val faces = onnx.detectAndEmbedFaces(rgb)
                    val bgSharp = if (faces.isNotEmpty()) ImageOps.backgroundSharpness(rgb, faces) else null
                    val origW = if (item.width > 0) item.width else rgb.width
                    val origH = if (item.height > 0) item.height else rgb.height
                    rgb.recycle()

                    val entity = PhotoEntity(
                        uri = uriStr,
                        size = item.sizeBytes,
                        dateModifiedSec = item.dateModifiedSec,
                        sha256 = sha,
                        width = origW,
                        height = origH,
                        captureTs = meta.captureTsSec,
                        tsSource = meta.tsSource,
                        gpsLat = meta.gpsLat,
                        gpsLon = meta.gpsLon,
                        sharpness = sharp,
                        fNumber = meta.fNumber,
                        focalLength = meta.focalLength,
                        bgSharpness = bgSharp,
                        sceneModel = onnx.sceneModelName,
                        sceneDim = sceneEmb.size,
                        sceneEmb = VectorMath.packFloat32(sceneEmb),
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    dao.upsertPhotos(listOf(entity))
                    dao.deleteFacesForPhoto(uriStr)
                    if (faces.isNotEmpty()) {
                        dao.insertFaces(
                            faces.map { f ->
                                FaceEntity(
                                    photoUri = uriStr,
                                    faceIndex = f.faceIndex,
                                    detScore = f.detScore,
                                    x1 = f.x1,
                                    y1 = f.y1,
                                    x2 = f.x2,
                                    y2 = f.y2,
                                    landmarksJson = f.landmarks?.let { json.encodeToString(it) },
                                    sharpness = f.sharpness,
                                    eyesOpenScore = f.eyesOpenScore,
                                    eyeSource = f.eyeSource,
                                    embModel = f.embModel,
                                    embDim = f.emb?.size,
                                    emb = f.emb?.let { VectorMath.packFloat32(it) },
                                )
                            }
                        )
                    }

                    records += PhotoData(
                        uri = uriStr,
                        displayName = item.displayName,
                        size = item.sizeBytes,
                        dateModifiedSec = item.dateModifiedSec,
                        sha256 = sha,
                        width = origW,
                        height = origH,
                        captureTs = meta.captureTsSec,
                        tsSource = meta.tsSource,
                        gpsLat = meta.gpsLat,
                        gpsLon = meta.gpsLon,
                        sharpness = sharp,
                        fNumber = meta.fNumber,
                        focalLength = meta.focalLength,
                        bgSharpness = bgSharp,
                        sceneModel = onnx.sceneModelName,
                        sceneEmb = sceneEmb,
                        faces = faces,
                    )
                    newAnalyzed++
                    setProgress(
                        workDataOf(
                            "stage" to "analyzing",
                            "current" to idx + 1,
                            "total" to total,
                            "file" to item.displayName,
                            "cacheHits" to cacheHits,
                            "elapsedMs" to (System.currentTimeMillis() - startMs),
                            "message" to "Analyzed ${item.displayName} (${faces.size} face(s))"
                        )
                    )
                } catch (t: Throwable) {
                    errors++
                    Log.w(TAG, "Skipped ${item.displayName}: ${t.message}")
                }
            }
        }

        setProgress(
            workDataOf(
                "stage" to "clustering",
                "current" to total,
                "total" to total,
                "elapsedMs" to (System.currentTimeMillis() - startMs),
                "message" to "Grouping similar photos and ranking keepers..."
            )
        )

        val clusters = ClusteringEngine.clusterPhotos(records, cfg.clustering)
        val groupedUris = HashSet<String>()
        var duplicateCount = 0
        var savingsBytes = 0L

        val planGroups = clusters.map { grp ->
            val ranked = RankingEngine.rankGroup(grp.photos, cfg.ranking)
            for (r in ranked) {
                groupedUris += r.uri
                if (!r.isKeeper) {
                    duplicateCount++
                    savingsBytes += r.size
                }
            }
            PlanGroup(
                groupId = grp.groupId,
                lowMetadataConfidence = grp.lowMetadataConfidence,
                matchTiers = grp.matchTiers,
                avgSceneSim = grp.avgSceneSim,
                maxFaceSim = grp.maxFaceSim,
                photos = ranked,
            )
        }

        val uniqueRecords = records.filter { it.uri !in groupedUris }
        val flaggedUnique = uniqueRecords.mapNotNull { rec ->
            val badges = RankingEngine.flagSoloPhoto(rec, cfg.ranking)
            if (badges.isEmpty()) null else com.snapxtools.apk.domain.PlanPhotoItem(
                uri = rec.uri,
                displayName = rec.displayName,
                size = rec.size,
                width = rec.width,
                height = rec.height,
                captureTs = rec.captureTs,
                tsSource = rec.tsSource,
                faceCount = rec.faces.size,
                sharpnessFull = kotlin.math.round(rec.sharpness * 10.0) / 10.0,
                badges = badges,
            )
        }
        val noFaceUnique = uniqueRecords
            .filter { it.faces.isEmpty() }
            .map { rec ->
                val badges = (RankingEngine.flagSoloPhoto(rec, cfg.ranking) + "No Face").distinct()
                com.snapxtools.apk.domain.PlanPhotoItem(
                    uri = rec.uri,
                    displayName = rec.displayName,
                    size = rec.size,
                    width = rec.width,
                    height = rec.height,
                    captureTs = rec.captureTs,
                    tsSource = rec.tsSource,
                    faceCount = 0,
                    sharpnessFull = kotlin.math.round(rec.sharpness * 10.0) / 10.0,
                    badges = badges,
                )
            }

        val totalBytes = records.sumOf { it.size }
        val elapsedMs = System.currentTimeMillis() - startMs
        val plan = SweepPlan(
            totalPhotos = records.size,
            inGroupsCount = groupedUris.size,
            excludedCount = records.size - groupedUris.size,
            totalGroups = planGroups.size,
            duplicateCount = duplicateCount,
            totalBytes = totalBytes,
            potentialSavingsBytes = savingsBytes,
            elapsedMs = elapsedMs,
            cacheHits = cacheHits,
            newAnalyzed = newAnalyzed,
            sceneModel = "clip-vit-base-patch32-vision-int8",
            groups = planGroups,
            flaggedUnique = flaggedUnique,
            noFaceUnique = noFaceUnique,
        )

        dao.saveSnapshot(
            RunSnapshotEntity(
                tool = "snapsweep",
                runAtMs = System.currentTimeMillis(),
                elapsedMs = elapsedMs,
                totalPhotos = records.size,
                newPhotosProcessed = newAnalyzed,
                totalBytes = totalBytes,
                primaryCount = planGroups.size,
                secondaryCount = duplicateCount,
                savingsBytes = savingsBytes,
                planJson = json.encodeToString(plan),
            )
        )

        postSummaryNotification(planGroups.size, duplicateCount, savingsBytes, errors)
        return Result.success()
    }

    private fun hasImagePermission(context: Context): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun postSummaryNotification(groups: Int, duplicates: Int, savingsBytes: Long, errors: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val mb = "%.1f MB".format(savingsBytes / (1024.0 * 1024.0))
        val errNote = if (errors > 0) " · $errors skipped" else ""
        val body = "Found $groups group(s) · $duplicates duplicate(s) · $mb to save$errNote"
        val notif = NotificationCompat.Builder(applicationContext, SnapXtoolsApp.CHANNEL_SCAN)
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setContentTitle("SnapSweep scan complete")
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        applicationContext.getSystemService(NotificationManager::class.java)?.notify(1001, notif)
    }

    companion object {
        private const val TAG = "SnapSweepWorker"
    }
}

object WorkScheduler {
    const val UNIQUE_PERIODIC = "snapxtools_periodic_scan"
    const val UNIQUE_MANUAL = "snapxtools_manual_scan"

    fun syncPeriodicSchedule(context: Context, schedule: ScanSchedule = ScanSchedule.WEEKLY, requireCharging: Boolean = true) {
        val wm = WorkManager.getInstance(context)
        val days = schedule.intervalDays
        if (days == null) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiresCharging(requireCharging)
            .setRequiresBatteryNotLow(true)
            .build()
        val req = PeriodicWorkRequestBuilder<PeriodicScanWorker>(days, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun runNow(context: Context) {
        val req = OneTimeWorkRequestBuilder<PeriodicScanWorker>().build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(UNIQUE_MANUAL, ExistingWorkPolicy.REPLACE, req)
    }

    fun cancelNow(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_MANUAL)
    }
}
