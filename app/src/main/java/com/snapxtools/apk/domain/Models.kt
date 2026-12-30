package com.snapxtools.apk.domain

import kotlinx.serialization.Serializable

@Serializable
data class FaceData(
    val faceIndex: Int,
    val detScore: Double,
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
    val landmarks: List<List<Double>>? = null,
    val sharpness: Double,
    val eyesOpenScore: Double? = null,
    val eyeSource: String = "none",
    val embModel: String? = null,
    val emb: FloatArray? = null,
) {
    val area: Double get() = ((x2 - x1).coerceAtLeast(0.0)) * ((y2 - y1).coerceAtLeast(0.0))
    val centerX: Double get() = 0.5 * (x1 + x2)
    val centerY: Double get() = 0.5 * (y1 + y2)

    override fun equals(other: Any?): Boolean = other is FaceData && faceIndex == other.faceIndex && x1 == other.x1 && y1 == other.y1
    override fun hashCode(): Int = faceIndex * 31 + x1.hashCode()
}

data class PhotoData(
    val uri: String,
    val displayName: String,
    val size: Long,
    val dateModifiedSec: Long,
    val sha256: String,
    val width: Int,
    val height: Int,
    val captureTs: Double?,
    val tsSource: String,
    val gpsLat: Double?,
    val gpsLon: Double?,
    val sharpness: Double,
    val fNumber: Double? = null,
    val focalLength: Double? = null,
    val bgSharpness: Double? = null,
    val sceneModel: String? = null,
    val sceneEmb: FloatArray? = null,
    val faces: List<FaceData> = emptyList(),
)

@Serializable
data class PlanPhotoItem(
    val uri: String,
    val displayName: String,
    val size: Long,
    val width: Int,
    val height: Int,
    val captureTs: Double? = null,
    val tsSource: String = "none",
    val score: Double = 0.0,
    val isKeeper: Boolean = false,
    val faceCount: Int = 0,
    val sharpnessFull: Double = 0.0,
    val badges: List<String> = emptyList(),
)

@Serializable
data class PlanGroup(
    val groupId: String,
    val lowMetadataConfidence: Boolean = false,
    val matchTiers: List<String> = emptyList(),
    val avgSceneSim: Double = 0.0,
    val maxFaceSim: Double? = null,
    val photos: List<PlanPhotoItem> = emptyList(),
)

@Serializable
data class SweepPlan(
    val totalPhotos: Int = 0,
    val inGroupsCount: Int = 0,
    val excludedCount: Int = 0,
    val totalGroups: Int = 0,
    val duplicateCount: Int = 0,
    val totalBytes: Long = 0L,
    val potentialSavingsBytes: Long = 0L,
    val elapsedMs: Long = 0L,
    val cacheHits: Int = 0,
    val newAnalyzed: Int = 0,
    val sceneModel: String = "",
    val groups: List<PlanGroup> = emptyList(),
    val flaggedUnique: List<PlanPhotoItem> = emptyList(),
    val noFaceUnique: List<PlanPhotoItem> = emptyList(),
)
