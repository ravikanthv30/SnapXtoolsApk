package com.snapxtools.apk.domain

import com.snapxtools.apk.data.config.RankingConfig
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

/** Direct Kotlin port of SnapXtools PC v0.2 ranking.py (portrait bokeh, head pose, diff-count keepers). */
object RankingEngine {

    private val SEVERE_DEFECTS = setOf("Blurry Face", "Blurry", "Eyes Closed", "Edge-Cropped", "Head Down")

    private fun primaryFace(photo: PhotoData): FaceData? =
        photo.faces.maxByOrNull { it.area * max(0.1, it.detScore) }

    private fun centerScore(face: FaceData): Pair<Double, Double> {
        val dx = face.centerX - 0.5
        val dy = face.centerY - 0.5
        val dist = (sqrt(dx * dx + dy * dy) / sqrt(0.5)).coerceIn(0.0, 1.0)
        return (1.0 - dist) to dist
    }

    private fun isEdgeCropped(face: FaceData, margin: Double): Boolean =
        face.x1 <= margin || face.y1 <= margin || face.x2 >= 1.0 - margin || face.y2 >= 1.0 - margin

    private fun estimateHeadPose5pt(face: FaceData): Triple<Double, Double, Double>? {
        val lm = face.landmarks ?: return null
        if (lm.size < 5) return null
        val (reX, reY) = lm[0]
        val (leX, leY) = lm[1]
        val (nX, nY) = lm[2]
        val (_, rmY) = lm[3]
        val (_, lmY) = lm[4]

        val eyeMidX = 0.5 * (reX + leX)
        val eyeMidY = 0.5 * (reY + leY)
        val mouthMidY = 0.5 * (rmY + lmY)
        val eyeDist = hypot(leX - reX, leY - reY)
        val vertSpan = mouthMidY - eyeMidY
        if (eyeDist < 1e-4 || vertSpan < 1e-4) return null

        val absYaw = abs(nX - eyeMidX) / eyeDist
        val pitchRatio = (nY - eyeMidY) / vertSpan
        val yawScore = (1.0 - absYaw / 0.55).coerceIn(0.0, 1.0)
        val pitchErr = max(0.0, abs(pitchRatio - 0.55) - 0.08)
        val pitchScore = (1.0 - pitchErr / 0.30).coerceIn(0.0, 1.0)
        return Triple(0.55 * yawScore + 0.45 * pitchScore, absYaw, pitchRatio)
    }

    private fun isPortraitBokeh(photo: PhotoData, pface: FaceData?, cfg: RankingConfig): Boolean {
        if (pface == null) return false
        if (photo.fNumber != null && photo.fNumber <= cfg.portraitFNumberMax) return true
        if (photo.bgSharpness != null && photo.bgSharpness > 1e-3) {
            if (pface.sharpness / photo.bgSharpness >= cfg.portraitBokehRatio) return true
        }
        return false
    }

    private fun robustSharpNorm(value: Double, values: List<Double>): Double {
        if (values.isEmpty() || value <= 0.0) return 0.0
        val sorted = values.filter { it > 0.0 }.sorted()
        if (sorted.isEmpty()) return 1.0
        val med = sorted[sorted.size / 2]
        val cap = min(sorted.last(), if (sorted.size <= 2) sorted.last() else med * 3.0)
        val clamped = min(value, cap)
        return (ln(1.0 + clamped) / ln(1.0 + max(1e-6, cap))).coerceIn(0.0, 1.0)
    }

    private fun prominentFaces(photo: PhotoData, areaRatio: Double = 0.25, minScore: Double = 0.55): List<FaceData> {
        val valid = photo.faces.filter { it.detScore >= minScore && it.area > 0.0 }
        if (valid.isEmpty()) return emptyList()
        val maxArea = valid.maxOf { it.area }
        return valid.filter { it.area >= areaRatio * maxArea }
    }

    fun rankGroup(photos: List<PhotoData>, cfg: RankingConfig): List<PlanPhotoItem> {
        if (photos.isEmpty()) return emptyList()
        val maxSharp = photos.maxOf { it.sharpness }
        val maxPixels = photos.maxOf { max(1, it.width * it.height) }
        val logMaxPx = ln(max(2, maxPixels).toDouble())
        val groupHasFaces = photos.any { it.faces.isNotEmpty() }
        val pFaces = photos.map { primaryFace(it) }
        val faceSharps = pFaces.mapNotNull { it?.sharpness }
        val maxFaceArea = pFaces.mapNotNull { it?.area }.maxOrNull() ?: 0.0

        data class Scored(val photo: PhotoData, val score: Double, val badges: MutableList<String>, var keeper: Boolean = false)

        val scored = photos.zip(pFaces).map { (photo, pface) ->
            val badges = mutableListOf<String>()
            val sharpNorm = if (maxSharp > 1e-6) (photo.sharpness / maxSharp).coerceIn(0.0, 1.0) else 1.0
            val px = max(1, photo.width * photo.height)
            val resNorm = (ln(max(2, px).toDouble()) / logMaxPx).coerceIn(0.0, 1.0)
            if (maxPixels > 1 && px.toDouble() / maxPixels.toDouble() < cfg.lowerResRatioThreshold) {
                badges += "Lower Res"
            }

            val portrait = isPortraitBokeh(photo, pface, cfg)
            val usePortraitWeights = groupHasFaces && pface != null
            val wFull = if (usePortraitWeights) cfg.weightSharpnessFullWithFace else cfg.weightSharpnessFull
            val wFace = if (usePortraitWeights) cfg.weightSharpnessFaceWithFace else cfg.weightSharpnessFace

            var weightedSum = wFull * sharpNorm + cfg.weightResolution * resNorm
            var totalWeight = wFull + cfg.weightResolution
            var penalties = 0.0
            val isFullBlurry = maxSharp > 1e-6 && sharpNorm < cfg.blurryRatioThreshold

            if (groupHasFaces) {
                if (pface != null) {
                    val fSharpNorm = robustSharpNorm(pface.sharpness, faceSharps)
                    weightedSum += wFace * fSharpNorm
                    totalWeight += wFace
                    if (fSharpNorm < cfg.blurryRatioThreshold && pface.sharpness < cfg.blurryFaceAbsMin) {
                        badges += "Blurry Face"
                    }
                    if (isFullBlurry && !portrait && fSharpNorm < 0.72) {
                        badges += "Blurry"
                    }
                    val areaNorm = if (maxFaceArea > 1e-6) (pface.area / maxFaceArea).coerceIn(0.0, 1.0) else 1.0
                    val sizeClarity = 0.6 * areaNorm + 0.4 * pface.detScore.coerceIn(0.0, 1.0)
                    weightedSum += cfg.weightFaceSizeClarity * sizeClarity
                    totalWeight += cfg.weightFaceSizeClarity

                    val (centerVal, dist) = centerScore(pface)
                    weightedSum += cfg.weightCentering * centerVal
                    totalWeight += cfg.weightCentering
                    if (dist > cfg.offCenterThreshold) badges += "Off-Center"
                    if (isEdgeCropped(pface, cfg.edgeCropMargin)) {
                        penalties += cfg.edgeCropPenalty
                        badges += "Edge-Cropped"
                    }

                    val pose = estimateHeadPose5pt(pface)
                    var headDown = false
                    val focused = prominentFaces(photo)
                    val isGroupShot = photo.faces.size >= 5 && focused.size >= 5
                    val isCrowdWithFocus = photo.faces.size >= 5 && focused.size in 1..4

                    if (isGroupShot) {
                        // True group shot (>= 5 important faces): check pose across ALL prominent faces
                        val poses = focused.mapNotNull { estimateHeadPose5pt(it) }
                        if (poses.isNotEmpty()) {
                            val downCount = poses.count { it.third > cfg.headDownPitchThreshold }
                            val avgPose = poses.sumOf { it.first } / poses.size
                            val minPose = poses.minOf { it.first }
                            val combined = 0.6 * avgPose + 0.4 * minPose
                            weightedSum += cfg.weightHeadPose * combined
                            totalWeight += cfg.weightHeadPose
                            if (downCount > 0) {
                                headDown = true
                                val frac = downCount.toDouble() / poses.size.toDouble()
                                penalties += cfg.headDownPenalty * (0.6 + 0.8 * frac)
                                badges += if (downCount == 1) "Head Down" else "$downCount Heads Down"
                            } else {
                                badges += "Group OK"
                            }
                        }
                        badges += "Group (${focused.size})"
                    } else if (isCrowdWithFocus) {
                        // Candid/crowd shot: ignore tiny background strangers, judge focused people only
                        val poses = focused.mapNotNull { estimateHeadPose5pt(it) }
                        if (poses.isNotEmpty()) {
                            val downCount = poses.count { it.third > cfg.headDownPitchThreshold }
                            val avgPose = poses.sumOf { it.first } / poses.size
                            weightedSum += cfg.weightHeadPose * avgPose
                            totalWeight += cfg.weightHeadPose
                            if (downCount > 0) {
                                headDown = true
                                penalties += cfg.headDownPenalty * (downCount.toDouble() / poses.size.toDouble())
                                badges += "Head Down"
                            }
                        }
                        badges += "Focused (${focused.size})"
                    } else if (pose != null) {
                        weightedSum += cfg.weightHeadPose * pose.first
                        totalWeight += cfg.weightHeadPose
                        if (pose.third > cfg.headDownPitchThreshold) {
                            headDown = true
                            penalties += cfg.headDownPenalty
                            badges += "Head Down"
                        }
                    }

                    // For true group shots check eyes across ALL focused faces; otherwise >= 40% primary face
                    val eyeTargets = if (isGroupShot) focused else photo.faces.filter { it.area >= 0.4 * pface.area }
                    val promEyes = eyeTargets.filter { it.eyesOpenScore != null }
                    if (promEyes.isNotEmpty()) {
                        val minEye = promEyes.minOf { it.eyesOpenScore!! }
                        val avgEye = promEyes.sumOf { it.eyesOpenScore!! } / promEyes.size
                        weightedSum += cfg.weightEyesOpen * avgEye
                        totalWeight += cfg.weightEyesOpen
                        if (minEye < cfg.eyesClosedThreshold) {
                            if (promEyes.any { it.eyeSource == "onnx" }) {
                                penalties += cfg.eyesClosedPenalty
                                badges += "Eyes Closed"
                            } else {
                                penalties += cfg.eyesHeuristicPenalty
                                badges += "Check Eyes"
                            }
                        }
                    } else if (pface.eyeSource == "occluded" && headDown) {
                        penalties += cfg.eyesHeuristicPenalty
                    }
                } else {
                    if (isFullBlurry) badges += "Blurry"
                    badges += "No Face"
                    penalties += 0.12
                }
            } else if (isFullBlurry) {
                badges += "Blurry"
            }

            val base = if (totalWeight > 0) weightedSum / totalWeight else 0.0
            val finalScore = max(0.0, round((base - penalties) * 10000.0) / 10000.0)
            Scored(photo, finalScore, badges)
        }.sortedWith(
            compareByDescending<Scored> { it.score }
                .thenByDescending { it.photo.width * it.photo.height }
                .thenByDescending { it.photo.sharpness }
                .thenBy { it.photo.displayName }
        )

        scored[0].keeper = true

        // Protect 1 keeper per distinct prominent face count UNLESS that specific photo is blurry overall!
        if (cfg.keepOnePerFaceCount) {
            val counts = scored.map { ClusteringEngine.countProminentFaces(it.photo) }
            if (counts.toSet().size > 1) {
                val seen = HashSet<Int>()
                for ((item, cnt) in scored.zip(counts)) {
                    val label = when (cnt) {
                        0 -> "No Person"
                        1 -> "1 Person"
                        else -> "$cnt People"
                    }
                    if (label !in item.badges) item.badges += label
                    val isTooBlurry = "Blurry" in item.badges || "Blurry Face" in item.badges
                    if (item === scored[0]) {
                        seen.add(cnt)
                    } else if (cnt !in seen) {
                        if (isTooBlurry) {
                            // Keep visible in group with its count badge, but leave marked for review/delete
                            if ("Blurry Alt Count" !in item.badges) item.badges += "Blurry Alt Count"
                        } else {
                            seen.add(cnt)
                            item.keeper = true
                            if ("Diff People Count" !in item.badges) item.badges += "Diff People Count"
                        }
                    }
                }
            }
        }

        // Multi-keeper support for medium/large bursts
        if (cfg.multiKeeperEnabled && scored.size >= 4) {
            val maxK = if (scored.size >= 6) cfg.maxKeepersLargeGroup else cfg.maxKeepersMediumGroup
            var kept = scored.count { it.keeper }
            for (item in scored.drop(1)) {
                if (kept >= maxK) break
                if (item.keeper) continue
                if (item.score >= cfg.multiKeeperMinScore && item.badges.none { it in SEVERE_DEFECTS }) {
                    item.keeper = true
                    kept++
                }
            }
        }

        return scored.map { s ->
            PlanPhotoItem(
                uri = s.photo.uri,
                displayName = s.photo.displayName,
                size = s.photo.size,
                width = s.photo.width,
                height = s.photo.height,
                captureTs = s.photo.captureTs,
                tsSource = s.photo.tsSource,
                score = s.score,
                isKeeper = s.keeper,
                faceCount = s.photo.faces.size,
                sharpnessFull = round(s.photo.sharpness * 10.0) / 10.0,
                badges = s.badges,
            )
        }
    }

    fun flagSoloPhoto(photo: PhotoData, cfg: RankingConfig): List<String> {
        val badges = mutableListOf<String>()
        val pface = primaryFace(photo)
        val portrait = isPortraitBokeh(photo, pface, cfg)
        if (pface != null) {
            if (isEdgeCropped(pface, cfg.edgeCropMargin)) badges += "Edge-Cropped"
            val (_, dist) = centerScore(pface)
            if (dist > cfg.offCenterThreshold) badges += "Off-Center"
            if (!portrait && photo.sharpness < cfg.soloBlurrySharpnessThreshold && pface.sharpness < cfg.blurryFaceAbsMin) {
                badges += "Blurry"
            } else if (pface.sharpness < cfg.blurryFaceAbsMin) {
                badges += "Blurry Face"
            }
            val focused = prominentFaces(photo)
            val poseTargets = if (photo.faces.size >= 5 && focused.size >= 5) focused else listOf(pface)
            val downCount = poseTargets.mapNotNull { estimateHeadPose5pt(it) }.count { it.third > cfg.headDownPitchThreshold }
            if (downCount > 0) badges += "Head Down"

            val eyeTargets = if (photo.faces.size >= 5 && focused.size >= 5) focused else photo.faces.filter { it.area >= 0.4 * pface.area }
            val minEye = eyeTargets.mapNotNull { it.eyesOpenScore }.minOrNull()
            if (minEye != null && minEye < cfg.eyesClosedThreshold) {
                badges += if (eyeTargets.any { it.eyeSource == "onnx" }) "Eyes Closed" else "Check Eyes"
            }
        } else if (photo.sharpness < cfg.soloBlurrySharpnessThreshold) {
            badges += "Blurry"
        }
        return badges
    }
}
