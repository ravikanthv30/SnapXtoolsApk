package com.snapxtools.apk.data.config

import android.content.Context
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AppConfig(
    @SerialName("supported_extensions") val supportedExtensions: List<String> = emptyList(),
    val clustering: ClusteringConfig = ClusteringConfig(),
    val ranking: RankingConfig = RankingConfig(),
    val albums: AlbumsConfig = AlbumsConfig(),
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun loadFromAssets(context: Context): AppConfig {
            val raw = context.assets.open("config.json").bufferedReader().use { it.readText() }
            return json.decodeFromString(raw)
        }
    }
}

@Serializable
data class ClusteringConfig(
    @SerialName("time_window_minutes") val timeWindowMinutes: Double = 5.0,
    @SerialName("gps_radius_meters") val gpsRadiusMeters: Double = 150.0,
    @SerialName("require_same_orientation") val requireSameOrientation: Boolean = true,
    @SerialName("require_same_face_count") val requireSameFaceCount: Boolean = false,
    @SerialName("prominent_face_area_ratio") val prominentFaceAreaRatio: Double = 0.25,
    @SerialName("prominent_face_min_score") val prominentFaceMinScore: Double = 0.55,
    @SerialName("max_group_span_seconds") val maxGroupSpanSeconds: Double = 120.0,
    @SerialName("require_face_match_when_both_have_faces") val requireFaceMatchWhenBothHaveFaces: Boolean = true,
    @SerialName("min_same_person_face_sim") val minSamePersonFaceSim: Double = 0.58,
    @SerialName("burst_tight_window_seconds") val burstTightWindowSeconds: Double = 10.0,
    @SerialName("scene_threshold_tier1") val sceneThresholdTier1: Double = 0.87,
    @SerialName("scene_threshold_tier1_non_burst") val sceneThresholdTier1NonBurst: Double = 0.922,
    @SerialName("scene_threshold_tier2") val sceneThresholdTier2: Double = 0.89,
    @SerialName("scene_threshold_tier2_non_burst") val sceneThresholdTier2NonBurst: Double = 0.935,
    @SerialName("face_threshold") val faceThreshold: Double = 0.72,
    @SerialName("face_scene_floor_tier1") val faceSceneFloorTier1: Double = 0.81,
    @SerialName("face_scene_floor_tier1_non_burst") val faceSceneFloorTier1NonBurst: Double = 0.925,
    @SerialName("face_scene_floor_tier2") val faceSceneFloorTier2: Double = 0.84,
    @SerialName("enable_no_exif_fallback") val enableNoExifFallback: Boolean = true,
    @SerialName("strict_scene_threshold") val strictSceneThreshold: Double = 0.93,
    @SerialName("strict_face_threshold") val strictFaceThreshold: Double = 0.75,
    @SerialName("strict_face_scene_floor") val strictFaceSceneFloor: Double = 0.86,
)

@Serializable
data class RankingConfig(
    @SerialName("weight_sharpness_full") val weightSharpnessFull: Double = 0.25,
    @SerialName("weight_sharpness_face") val weightSharpnessFace: Double = 0.25,
    @SerialName("weight_sharpness_full_with_face") val weightSharpnessFullWithFace: Double = 0.10,
    @SerialName("weight_sharpness_face_with_face") val weightSharpnessFaceWithFace: Double = 0.34,
    @SerialName("weight_resolution") val weightResolution: Double = 0.12,
    @SerialName("weight_face_size_clarity") val weightFaceSizeClarity: Double = 0.14,
    @SerialName("weight_centering") val weightCentering: Double = 0.10,
    @SerialName("weight_head_pose") val weightHeadPose: Double = 0.10,
    @SerialName("weight_eyes_open") val weightEyesOpen: Double = 0.10,
    @SerialName("eyes_closed_threshold") val eyesClosedThreshold: Double = 0.35,
    @SerialName("eyes_closed_penalty") val eyesClosedPenalty: Double = 0.35,
    @SerialName("eyes_heuristic_penalty") val eyesHeuristicPenalty: Double = 0.05,
    @SerialName("head_down_pitch_threshold") val headDownPitchThreshold: Double = 0.72,
    @SerialName("head_down_penalty") val headDownPenalty: Double = 0.16,
    @SerialName("edge_crop_margin") val edgeCropMargin: Double = 0.01,
    @SerialName("edge_crop_penalty") val edgeCropPenalty: Double = 0.18,
    @SerialName("off_center_threshold") val offCenterThreshold: Double = 0.55,
    @SerialName("blurry_ratio_threshold") val blurryRatioThreshold: Double = 0.45,
    @SerialName("blurry_face_abs_min") val blurryFaceAbsMin: Double = 18.0,
    @SerialName("portrait_bokeh_ratio") val portraitBokehRatio: Double = 1.6,
    @SerialName("portrait_fnumber_max") val portraitFNumberMax: Double = 2.8,
    @SerialName("solo_blurry_sharpness_threshold") val soloBlurrySharpnessThreshold: Double = 180.0,
    @SerialName("lower_res_ratio_threshold") val lowerResRatioThreshold: Double = 0.60,
    @SerialName("multi_keeper_enabled") val multiKeeperEnabled: Boolean = true,
    @SerialName("keep_one_per_face_count") val keepOnePerFaceCount: Boolean = true,
    @SerialName("multi_keeper_min_score") val multiKeeperMinScore: Double = 0.80,
    @SerialName("max_keepers_small_group") val maxKeepersSmallGroup: Int = 1,
    @SerialName("max_keepers_medium_group") val maxKeepersMediumGroup: Int = 2,
    @SerialName("max_keepers_large_group") val maxKeepersLargeGroup: Int = 3,
)

@Serializable
data class LandmarkConfig(
    val name: String,
    val lat: Double,
    val lon: Double,
    @SerialName("radius_km") val radiusKm: Double = 1.0,
)

@Serializable
data class AlbumsConfig(
    @SerialName("home_query") val homeQuery: String? = null,
    @SerialName("home_lat") val homeLat: Double? = null,
    @SerialName("home_lon") val homeLon: Double? = null,
    @SerialName("home_radius_km") val homeRadiusKm: Double = 10.0,
    @SerialName("auto_detect_home") val autoDetectHome: Boolean = true,
    @SerialName("trip_min_distance_km") val tripMinDistanceKm: Double = 80.0,
    @SerialName("trip_max_gap_hours") val tripMaxGapHours: Double = 48.0,
    @SerialName("trip_radius_km") val tripRadiusKm: Double = 100.0,
    @SerialName("outing_max_gap_hours") val outingMaxGapHours: Double = 8.0,
    @SerialName("outing_radius_km") val outingRadiusKm: Double = 15.0,
    @SerialName("outing_min_photos") val outingMinPhotos: Int = 4,
    @SerialName("home_event_min_photos") val homeEventMinPhotos: Int = 10,
    @SerialName("trip_attach_no_gps_hours") val tripAttachNoGpsHours: Double = 6.0,
    @SerialName("label_min_score") val labelMinScore: Double = 0.25,
    @SerialName("label_min_margin") val labelMinMargin: Double = 0.025,
    @SerialName("label_min_photo_fraction") val labelMinPhotoFraction: Double = 0.30,
    @SerialName("folder_prefix") val folderPrefix: String = "Albums",
    @SerialName("metro_aliases") val metroAliases: Map<String, String> = emptyMap(),
    val landmarks: List<LandmarkConfig> = emptyList(),
    @SerialName("neutral_labels") val neutralLabels: Map<String, String> = emptyMap(),
    val labels: Map<String, String> = emptyMap(),
)
