package com.snapxtools.apk.domain

import com.snapxtools.apk.data.config.ClusteringConfig
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

data class MatchEdge(
    var idxA: Int,
    var idxB: Int,
    val tier: String,
    val sceneSim: Double,
    val faceSim: Double?,
    val timeDeltaSec: Double?,
    val gpsDistanceM: Double?,
    val reason: String,
)

data class PhotoCluster(
    val groupId: String,
    val photos: List<PhotoData>,
    val matchTiers: List<String>,
    val lowMetadataConfidence: Boolean,
    val avgSceneSim: Double,
    val maxFaceSim: Double?,
)

private class UnionFind(size: Int) {
    private val parent = IntArray(size) { it }
    private val rank = IntArray(size)

    fun find(x: Int): Int {
        var root = x
        while (parent[root] != root) root = parent[root]
        var cur = x
        while (parent[cur] != root) {
            val nxt = parent[cur]
            parent[cur] = root
            cur = nxt
        }
        return root
    }

    fun union(a: Int, b: Int): Boolean {
        var ra = find(a)
        var rb = find(b)
        if (ra == rb) return false
        if (rank[ra] < rank[rb]) {
            val t = ra; ra = rb; rb = t
        }
        parent[rb] = ra
        if (rank[ra] == rank[rb]) rank[ra]++
        return true
    }
}

/** Direct Kotlin port of SnapXtools PC v0.2 clustering.py (3-tier + anti-chaining + crowd floor). */
object ClusteringEngine {

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2.0 * r * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
    }

    fun bestFaceSimilarity(p1: PhotoData, p2: PhotoData): Double? {
        val e1 = p1.faces.mapNotNull { it.emb }
        val e2 = p2.faces.mapNotNull { it.emb }
        if (e1.isEmpty() || e2.isEmpty()) return null
        var best = -1.0
        for (a in e1) {
            for (b in e2) {
                val sim = VectorMath.cosineSimilarity(a, b)
                if (sim > best) best = sim
            }
        }
        return best
    }

    fun countProminentFaces(photo: PhotoData, areaRatio: Double = 0.25, minScore: Double = 0.55): Int {
        val valid = photo.faces.filter { it.detScore >= minScore && it.area > 0.0 }
        if (valid.isEmpty()) return 0
        val maxArea = valid.maxOf { it.area }
        return valid.count { it.area >= areaRatio * maxArea }
    }

    private fun evaluatePair(a: PhotoData, b: PhotoData, cfg: ClusteringConfig): MatchEdge? {
        if (a.size == b.size && a.sha256 == b.sha256 && a.sha256.isNotEmpty()) {
            val td = if (a.captureTs != null && b.captureTs != null) abs(a.captureTs - b.captureTs) else null
            return MatchEdge(
                0, 0, "exact", 1.0,
                if (a.faces.isNotEmpty() && b.faces.isNotEmpty()) 1.0 else null,
                td,
                if (a.gpsLat != null && b.gpsLat != null) 0.0 else null,
                "exact_sha256"
            )
        }

        if (cfg.requireSameOrientation) {
            val oa = if (a.width > a.height) 'L' else if (a.height > a.width) 'P' else 'S'
            val ob = if (b.width > b.height) 'L' else if (b.height > b.width) 'P' else 'S'
            if (oa != ob) return null
        }

        val sceneSim = VectorMath.cosineSimilarity(a.sceneEmb, b.sceneEmb)
        val faceSim = bestFaceSimilarity(a, b)
        val bothHaveFaces = a.faces.isNotEmpty() && b.faces.isNotEmpty()

        if (cfg.requireSameFaceCount && bothHaveFaces) {
            val va = a.faces.count { it.detScore >= cfg.prominentFaceMinScore }
            val vb = b.faces.count { it.detScore >= cfg.prominentFaceMinScore }
            if (!(va >= 5 && vb >= 5)) {
                val ca = countProminentFaces(a, cfg.prominentFaceAreaRatio, cfg.prominentFaceMinScore)
                val cb = countProminentFaces(b, cfg.prominentFaceAreaRatio, cfg.prominentFaceMinScore)
                if (ca != cb) {
                    val burst = a.captureTs != null && b.captureTs != null &&
                        abs(a.captureTs - b.captureTs) <= cfg.burstTightWindowSeconds &&
                        sceneSim >= 0.93 && faceSim != null && faceSim >= 0.75 &&
                        abs(ca - cb) <= 1 && a.faces.size == b.faces.size && a.faces.size >= 3
                    if (!burst) return null
                }
            }
        }

        if (cfg.requireFaceMatchWhenBothHaveFaces && bothHaveFaces && faceSim != null && faceSim < cfg.minSamePersonFaceSim) {
            return null
        }

        val hasBothTs = a.captureTs != null && b.captureTs != null
        val hasBothGps = a.gpsLat != null && a.gpsLon != null && b.gpsLat != null && b.gpsLon != null
        val windowSec = cfg.timeWindowMinutes * 60.0

        if (hasBothTs && hasBothGps) {
            val td = abs(a.captureTs!! - b.captureTs!!)
            if (td > windowSec) return null
            val gd = haversineMeters(a.gpsLat!!, a.gpsLon!!, b.gpsLat!!, b.gpsLon!!)
            if (gd > cfg.gpsRadiusMeters) return null
            val tight = td <= cfg.burstTightWindowSeconds
            val thr = if (tight) cfg.sceneThresholdTier1 else cfg.sceneThresholdTier1NonBurst
            val faceFloor = if (tight) cfg.faceSceneFloorTier1 else cfg.faceSceneFloorTier1NonBurst
            if (sceneSim >= thr) return MatchEdge(0, 0, "tier1", sceneSim, faceSim, td, gd, "time+gps+scene")
            if (bothHaveFaces && faceSim != null && faceSim >= cfg.faceThreshold) {
                val va = a.faces.count { it.detScore >= cfg.prominentFaceMinScore }
                val vb = b.faces.count { it.detScore >= cfg.prominentFaceMinScore }
                val effFloor = if (va >= 5 && vb >= 5 && td <= 60.0) 0.85 else faceFloor
                if (sceneSim >= effFloor) return MatchEdge(0, 0, "tier1", sceneSim, faceSim, td, gd, "time+gps+face")
            }
            return null
        }

        if (hasBothTs) {
            val td = abs(a.captureTs!! - b.captureTs!!)
            if (td > windowSec) return null
            val tight = td <= cfg.burstTightWindowSeconds
            val thr = if (tight) cfg.sceneThresholdTier2 else cfg.sceneThresholdTier2NonBurst
            if (sceneSim >= thr) return MatchEdge(0, 0, "tier2", sceneSim, faceSim, td, null, "time+scene")
            if (bothHaveFaces && faceSim != null && faceSim >= cfg.faceThreshold) {
                val va = a.faces.count { it.detScore >= cfg.prominentFaceMinScore }
                val vb = b.faces.count { it.detScore >= cfg.prominentFaceMinScore }
                val effFloor = if (va >= 5 && vb >= 5 && td <= 60.0) 0.85 else cfg.faceSceneFloorTier2
                if (sceneSim >= effFloor) return MatchEdge(0, 0, "tier2", sceneSim, faceSim, td, null, "time+face")
            }
            return null
        }

        if (!cfg.enableNoExifFallback) return null
        if (sceneSim >= cfg.strictSceneThreshold) return MatchEdge(0, 0, "tier3", sceneSim, faceSim, null, null, "strict_scene_no_ts")
        if (bothHaveFaces && faceSim != null && faceSim >= cfg.strictFaceThreshold && sceneSim >= cfg.strictFaceSceneFloor) {
            return MatchEdge(0, 0, "tier3", sceneSim, faceSim, null, null, "strict_face+scene_no_ts")
        }
        return null
    }

    fun clusterPhotos(photos: List<PhotoData>, cfg: ClusteringConfig): List<PhotoCluster> {
        val n = photos.size
        if (n < 2) return emptyList()

        val uf = UnionFind(n)
        val edges = mutableListOf<MatchEdge>()
        val faceMembers = HashMap<Int, MutableList<Int>>()
        val compTsSpan = HashMap<Int, Pair<Double, Double>>()

        for (i in 0 until n) {
            if (photos[i].faces.isNotEmpty()) faceMembers[i] = mutableListOf(i)
            photos[i].captureTs?.let { compTsSpan[i] = it to it }
        }

        fun merge(ri: Int, rj: Int) {
            if (ri == rj) return
            uf.union(ri, rj)
            val newRoot = uf.find(ri)
            val oldRoot = if (newRoot == ri) rj else ri
            faceMembers.remove(oldRoot)?.let { oldList ->
                faceMembers.getOrPut(newRoot) { mutableListOf() }.addAll(oldList)
            }
            val oldSpan = compTsSpan.remove(oldRoot)
            val newSpan = compTsSpan[newRoot]
            if (oldSpan != null && newSpan != null) {
                compTsSpan[newRoot] = min(oldSpan.first, newSpan.first) to max(oldSpan.second, newSpan.second)
            } else if (oldSpan != null) {
                compTsSpan[newRoot] = oldSpan
            }
        }

        fun canMerge(i: Int, j: Int): Boolean {
            val ri = uf.find(i)
            val rj = uf.find(j)
            if (ri == rj) return false
            if (cfg.maxGroupSpanSeconds > 0) {
                val si = compTsSpan[ri]
                val sj = compTsSpan[rj]
                if (si != null && sj != null) {
                    val span = max(si.second, sj.second) - min(si.first, sj.first)
                    if (span > cfg.maxGroupSpanSeconds) return false
                }
            }
            if (!cfg.requireFaceMatchWhenBothHaveFaces) return true
            val ci = faceMembers[ri] ?: return true
            val cj = faceMembers[rj] ?: return true
            for (a in ci) {
                for (b in cj) {
                    val fs = bestFaceSimilarity(photos[a], photos[b])
                    if (fs != null && fs < cfg.minSamePersonFaceSim) return false
                }
            }
            return true
        }

        fun tryUnion(i: Int, j: Int, edge: MatchEdge) {
            val ri = uf.find(i)
            val rj = uf.find(j)
            if (ri != rj && canMerge(i, j)) {
                merge(ri, rj)
                edge.idxA = i
                edge.idxB = j
                edges += edge
            }
        }

        // 1. Exact SHA-256 duplicates
        val byHash = HashMap<Pair<Long, String>, MutableList<Int>>()
        for (i in 0 until n) {
            val p = photos[i]
            if (p.sha256.isNotEmpty()) {
                byHash.getOrPut(p.size to p.sha256) { mutableListOf() }.add(i)
            }
        }
        for (idxs in byHash.values) {
            if (idxs.size > 1) {
                val base = idxs[0]
                for (other in idxs.drop(1)) {
                    merge(uf.find(base), uf.find(other))
                    val e = evaluatePair(photos[base], photos[other], cfg) ?: continue
                    e.idxA = base
                    e.idxB = other
                    edges += e
                }
            }
        }

        // 2. Timestamped window scan
        val windowSec = cfg.timeWindowMinutes * 60.0
        val tsIndices = (0 until n).filter { photos[it].captureTs != null }.sortedBy { photos[it].captureTs!! }
        for (pos in tsIndices.indices) {
            val i = tsIndices[pos]
            val ti = photos[i].captureTs!!
            for (pos2 in pos + 1 until tsIndices.size) {
                val j = tsIndices[pos2]
                val tj = photos[j].captureTs!!
                if (tj - ti > windowSec) break
                if (photos[i].size == photos[j].size && photos[i].sha256 == photos[j].sha256 && photos[i].sha256.isNotEmpty()) continue
                val edge = evaluatePair(photos[i], photos[j], cfg)
                if (edge != null) tryUnion(i, j, edge)
            }
        }

        // 3. Tier 3 fallback for untimestamped photos
        if (cfg.enableNoExifFallback) {
            val noTs = (0 until n).filter { photos[it].captureTs == null }
            for (pA in noTs.indices) {
                val i = noTs[pA]
                for (pB in pA + 1 until noTs.size) {
                    val j = noTs[pB]
                    val edge = evaluatePair(photos[i], photos[j], cfg)
                    if (edge != null) tryUnion(i, j, edge)
                }
                for (j in tsIndices) {
                    val edge = evaluatePair(photos[i], photos[j], cfg)
                    if (edge != null) tryUnion(i, j, edge)
                }
            }
        }

        // Build ordered clusters (>= 2 photos)
        val membersByRoot = HashMap<Int, MutableList<Int>>()
        for (i in 0 until n) membersByRoot.getOrPut(uf.find(i)) { mutableListOf() }.add(i)

        val edgesByRoot = HashMap<Int, MutableList<MatchEdge>>()
        for (e in edges) edgesByRoot.getOrPut(uf.find(e.idxA)) { mutableListOf() }.add(e)

        val sortedRoots = membersByRoot.entries
            .filter { it.value.size >= 2 }
            .sortedBy { (_, idxs) ->
                idxs.minOf { photos[it].captureTs ?: Double.POSITIVE_INFINITY }
            }

        return sortedRoots.mapIndexed { idx, (root, rawIdxs) ->
            val idxs = rawIdxs.sortedWith(compareBy({ photos[it].captureTs ?: Double.POSITIVE_INFINITY }, { photos[it].displayName }))
            val grpEdges = edgesByRoot[root].orEmpty()
            val tiers = grpEdges.map { it.tier }.distinct().sorted()
            val lowConf = "tier3" in tiers || idxs.any { photos[it].tsSource == "none" }
            val avgScene = if (grpEdges.isNotEmpty()) grpEdges.sumOf { it.sceneSim } / grpEdges.size else 0.0
            val maxFace = grpEdges.mapNotNull { it.faceSim }.maxOrNull()
            PhotoCluster(
                groupId = "group_%04d".format(idx + 1),
                photos = idxs.map { photos[it] },
                matchTiers = tiers,
                lowMetadataConfidence = lowConf,
                avgSceneSim = round(avgScene * 10000.0) / 10000.0,
                maxFaceSim = maxFace?.let { round(it * 10000.0) / 10000.0 },
            )
        }
    }
}
