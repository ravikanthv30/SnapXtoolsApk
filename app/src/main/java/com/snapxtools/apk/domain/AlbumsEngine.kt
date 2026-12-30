package com.snapxtools.apk.domain

import android.content.Context
import android.location.Geocoder
import com.snapxtools.apk.data.config.AlbumsConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Serializable
data class AlbumPhotoItem(
    val uri: String,
    val displayName: String,
    val size: Long,
    val captureTs: Double? = null,
    val tsSource: String = "none",
    val gpsLat: Double? = null,
    val gpsLon: Double? = null,
)

@Serializable
data class AlbumProposal(
    val albumId: String,
    val folderName: String,
    val albumKind: String, // trip | outing | event
    val dateLabel: String,
    val dateRangeLabel: String,
    val placeLabel: String,
    val centroidLat: Double? = null,
    val centroidLon: Double? = null,
    val eventTag: String? = null,
    val eventScore: Double? = null,
    val eventMargin: Double? = null,
    val enabled: Boolean = true,
    val photos: List<AlbumPhotoItem> = emptyList(),
)

@Serializable
data class SkippedPhotoItem(
    val uri: String,
    val displayName: String,
    val reason: String,
)

@Serializable
data class SortPlan(
    val totalPhotos: Int = 0,
    val totalAlbums: Int = 0,
    val photosInAlbums: Int = 0,
    val skippedCount: Int = 0,
    val elapsedMs: Long = 0L,
    val homeLabel: String = "none",
    val homeSource: String = "none",
    val minAlbumPhotosUsed: Int = 4,
    val textTaggingEnabled: Boolean = false,
    val albums: List<AlbumProposal> = emptyList(),
    val skipped: List<SkippedPhotoItem> = emptyList(),
)

private data class PlaceInfo(
    val city: String,
    val admin1: String = "",
    val cc: String = "",
    val display: String,
    val landmark: String? = null,
    val venue: String? = null,
)

/**
 * Upgraded SnapSort engine:
 * - Tighter same-day time gap (3h) & outing radius (3km) + centroid drift guard
 * - Tighter no-GPS attach window (1h instead of 6h) so unrelated same-day shots never bleed in
 * - Sensitivity parameter: minAlbumPhotos
 * - Smart venue naming priority: saved custom place -> config landmarks -> optional OSM Nominatim POI -> Geocoder feature/neighborhood -> city
 * - Offline CLIP event/venue labels guarded by competing neutral prompts
 */
object AlbumsEngine {

    private fun slugify(text: String): String =
        text.trim().replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').ifEmpty { "Album" }

    private fun fmtDate(tsSec: Double, pattern: String): String {
        val fmt = SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return fmt.format(Date((tsSec * 1000.0).toLong()))
    }

    private fun matchLandmark(lat: Double, lon: Double, cfg: AlbumsConfig): String? {
        var bestName: String? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (lm in cfg.landmarks) {
            val dKm = ClusteringEngine.haversineMeters(lat, lon, lm.lat, lm.lon) / 1000.0
            if (dKm <= lm.radiusKm && dKm < bestDist) {
                bestDist = dKm
                bestName = slugify(lm.name)
            }
        }
        return bestName
    }

    private fun matchSavedPlace(lat: Double, lon: Double, savedPlaces: Map<String, String>): String? {
        for ((coordKey, name) in savedPlaces) {
            val parts = coordKey.split(",")
            if (parts.size != 2) continue
            val slat = parts[0].toDoubleOrNull() ?: continue
            val slon = parts[1].toDoubleOrNull() ?: continue
            if (ClusteringEngine.haversineMeters(lat, lon, slat, slon) <= 500.0) {
                return slugify(name)
            }
        }
        return null
    }

    /** Optional opt-in POI lookup (sends only album centroid lat/lon, zero photo data). */
    private fun lookupOsmPoi(lat: Double, lon: Double): String? {
        return runCatching {
            val url = URL("https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$lat&lon=$lon&zoom=18&addressdetails=1")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                setRequestProperty("User-Agent", "SnapXtoolsApk/0.1")
            }
            if (conn.responseCode != 200) return@runCatching null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = Json.parseToJsonElement(body).jsonObject
            val topName = root["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val addr = root["address"]?.jsonObject
            val candidate = topName
                ?: addr?.get("shop")?.jsonPrimitive?.content
                ?: addr?.get("amenity")?.jsonPrimitive?.content
                ?: addr?.get("leisure")?.jsonPrimitive?.content
                ?: addr?.get("tourism")?.jsonPrimitive?.content
                ?: addr?.get("retail")?.jsonPrimitive?.content
            candidate?.takeIf { it.isNotBlank() && !it.all { ch -> ch.isDigit() || ch == '-' || ch == ' ' } }?.let { slugify(it) }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun resolvePlace(
        lat: Double,
        lon: Double,
        cfg: AlbumsConfig,
        context: Context?,
        allowLandmark: Boolean,
        enableOnlinePoi: Boolean,
        savedPlaces: Map<String, String>,
        cache: MutableMap<String, PlaceInfo>,
    ): PlaceInfo {
        val savedVenue = if (allowLandmark) matchSavedPlace(lat, lon, savedPlaces) else null
        val lm = if (allowLandmark) matchLandmark(lat, lon, cfg) else null
        val key = "${"%.3f".format(lat)},${"%.3f".format(lon)}"
        val base = cache.getOrPut(key) {
            var resolved: PlaceInfo? = null
            if (context != null && Geocoder.isPresent()) {
                runCatching {
                    val geo = Geocoder(context, Locale.US)
                    val list = geo.getFromLocation(lat, lon, 1)
                    val addr = list?.firstOrNull()
                    if (addr != null) {
                        val city = addr.locality ?: addr.subAdminArea ?: addr.adminArea ?: ""
                        val admin1 = addr.adminArea ?: ""
                        val cc = addr.countryCode ?: ""
                        val feat = addr.featureName?.trim().orEmpty()
                        val usefulFeat = feat.takeIf {
                            it.length >= 3 &&
                                it.any { ch -> ch.isLetter() } &&
                                !it.equals(city, ignoreCase = true) &&
                                !it.equals(addr.thoroughfare, ignoreCase = true) &&
                                !Regex("""^\d+[A-Za-z\-]*$""").matches(it)
                        }?.let { slugify(it) }
                        val aliasKey = "$city|$admin1|$cc"
                        val display = cfg.metroAliases[aliasKey] ?: slugify(city.ifEmpty { admin1 })
                        if (display.isNotEmpty() && display != "Album") {
                            resolved = PlaceInfo(city = city, admin1 = admin1, cc = cc, display = display, venue = usefulFeat)
                        }
                    }
                }
            }
            val poi = if (allowLandmark && enableOnlinePoi) lookupOsmPoi(lat, lon) else null
            val chosen = resolved ?: run {
                val fb = "Loc_${"%.2f".format(lat)}_${"%.2f".format(lon)}".replace("-", "m")
                PlaceInfo(city = fb, display = fb)
            }
            if (poi != null) chosen.copy(venue = poi) else chosen
        }
        val preferredLandmark = savedVenue ?: lm
        return if (preferredLandmark != null) base.copy(landmark = preferredLandmark) else base
    }

    private fun detectHome(
        photos: List<PhotoData>,
        cfg: AlbumsConfig,
        context: Context?,
        placeCache: MutableMap<String, PlaceInfo>,
    ): Triple<Pair<Double, Double>?, String, String> {
        if (cfg.homeLat != null && cfg.homeLon != null) {
            val p = resolvePlace(cfg.homeLat, cfg.homeLon, cfg, context, false, false, emptyMap(), placeCache)
            return Triple(cfg.homeLat to cfg.homeLon, "config", p.display)
        }
        if (!cfg.autoDetectHome) return Triple(null, "disabled", "none")

        data class Bucket(
            val months: MutableSet<String> = mutableSetOf(),
            val days: MutableSet<String> = mutableSetOf(),
            val coords: MutableList<Pair<Double, Double>> = mutableListOf(),
        )
        val buckets = HashMap<Pair<Int, Int>, Bucket>()
        for (ph in photos) {
            if (ph.gpsLat == null || ph.gpsLon == null || ph.captureTs == null) continue
            val key = (ph.gpsLat / 0.15).roundToInt() to (ph.gpsLon / 0.15).roundToInt()
            val b = buckets.getOrPut(key) { Bucket() }
            b.months += fmtDate(ph.captureTs, "yyyy-MM")
            b.days += fmtDate(ph.captureTs, "yyyy-MM-dd")
            b.coords += ph.gpsLat to ph.gpsLon
        }
        val best = buckets.entries.maxWithOrNull(
            compareBy({ it.value.months.size }, { it.value.days.size }, { it.value.coords.size })
        ) ?: return Triple(null, "none", "none")
        if (best.value.days.size < 2) return Triple(null, "none", "none")
        val lat = best.value.coords.sumOf { it.first } / best.value.coords.size
        val lon = best.value.coords.sumOf { it.second } / best.value.coords.size
        val p = resolvePlace(lat, lon, cfg, context, false, false, emptyMap(), placeCache)
        return Triple(lat to lon, "auto", p.display)
    }

    private fun pickEventTagWithMargin(
        photos: List<PhotoData>,
        eventEmbs: Map<String, FloatArray>,
        neutralEmbs: Map<String, FloatArray>,
        cfg: AlbumsConfig,
    ): Triple<String?, Double?, Double?> {
        if (eventEmbs.isEmpty()) return Triple(null, null, null)
        val valid = photos.mapNotNull { it.sceneEmb }
        if (valid.isEmpty()) return Triple(null, null, null)
        val dim = valid[0].size
        if (valid.any { it.size != dim }) return Triple(null, null, null)

        val mean = FloatArray(dim)
        for (v in valid) for (d in 0 until dim) mean[d] += v[d]
        var normSq = 0.0
        for (d in 0 until dim) {
            mean[d] /= valid.size.toFloat()
            normSq += mean[d] * mean[d]
        }
        val norm = sqrt(normSq).toFloat()
        if (norm > 1e-12f) for (d in 0 until dim) mean[d] /= norm

        var bestLabel: String? = null
        var bestScore = -1.0
        for ((label, emb) in eventEmbs) {
            val sc = VectorMath.cosineSimilarity(mean, emb)
            if (sc > bestScore) {
                bestScore = sc
                bestLabel = label
            }
        }
        if (bestLabel == null || bestScore < cfg.labelMinScore) {
            return Triple(null, if (bestScore > -1.0) round(bestScore * 10000) / 10000 else null, null)
        }

        val bestNeutral = neutralEmbs.values.maxOfOrNull { VectorMath.cosineSimilarity(mean, it) } ?: 0.0
        val margin = bestScore - bestNeutral
        if (neutralEmbs.isNotEmpty() && margin < cfg.labelMinMargin) {
            return Triple(null, round(bestScore * 10000) / 10000, round(margin * 10000) / 10000)
        }

        val targetEmb = eventEmbs[bestLabel]!!
        var votes = 0
        for (v in valid) {
            val es = VectorMath.cosineSimilarity(v, targetEmb)
            val ns = neutralEmbs.values.maxOfOrNull { VectorMath.cosineSimilarity(v, it) } ?: 0.0
            if (es >= cfg.labelMinScore && (neutralEmbs.isEmpty() || es - ns >= cfg.labelMinMargin * 0.5)) votes++
        }
        val needed = maxOf(1, ceil(valid.size * cfg.labelMinPhotoFraction).toInt())
        return if (votes >= needed) {
            Triple(bestLabel, round(bestScore * 10000) / 10000, round(margin * 10000) / 10000)
        } else {
            Triple(null, round(bestScore * 10000) / 10000, round(margin * 10000) / 10000)
        }
    }

    /** Segments photos strictly checking both time gap AND distance against previous photo AND segment centroid (no slow drift). */
    private fun splitSegments(
        photos: List<PhotoData>,
        maxGapHours: Double,
        maxDistKm: Double,
        allowSameAdmin1: Boolean,
        cfg: AlbumsConfig,
        context: Context?,
        placeCache: MutableMap<String, PlaceInfo>,
    ): List<MutableList<PhotoData>> {
        if (photos.isEmpty()) return emptyList()
        val ordered = photos.sortedBy { it.captureTs ?: 0.0 }
        val maxGapSec = maxGapHours * 3600.0
        val segments = mutableListOf(mutableListOf(ordered[0]))

        for (ph in ordered.drop(1)) {
            val seg = segments.last()
            val prev = seg.last()
            val gap = (ph.captureTs ?: 0.0) - (prev.captureTs ?: 0.0)
            if (gap > maxGapSec) {
                segments += mutableListOf(ph)
                continue
            }
            if (ph.gpsLat != null && ph.gpsLon != null) {
                val coords = seg.filter { it.gpsLat != null && it.gpsLon != null }
                val cLat = if (coords.isNotEmpty()) coords.sumOf { it.gpsLat!! } / coords.size else null
                val cLon = if (coords.isNotEmpty()) coords.sumOf { it.gpsLon!! } / coords.size else null
                val distPrev = if (prev.gpsLat != null && prev.gpsLon != null) {
                    ClusteringEngine.haversineMeters(prev.gpsLat, prev.gpsLon, ph.gpsLat, ph.gpsLon) / 1000.0
                } else 0.0
                val distCentroid = if (cLat != null && cLon != null) {
                    ClusteringEngine.haversineMeters(cLat, cLon, ph.gpsLat, ph.gpsLon) / 1000.0
                } else 0.0

                if (distPrev > maxDistKm || (!allowSameAdmin1 && distCentroid > maxDistKm * 1.25)) {
                    var sameState = false
                    if (allowSameAdmin1 && prev.gpsLat != null && prev.gpsLon != null) {
                        val p1 = resolvePlace(prev.gpsLat, prev.gpsLon, cfg, context, false, false, emptyMap(), placeCache)
                        val p2 = resolvePlace(ph.gpsLat, ph.gpsLon, cfg, context, false, false, emptyMap(), placeCache)
                        sameState = p1.admin1.isNotEmpty() && p1.admin1 == p2.admin1 && p1.cc == p2.cc
                    }
                    if (!sameState) {
                        segments += mutableListOf(ph)
                        continue
                    }
                }
            }
            seg += ph
        }
        return segments
    }

    private fun centroidOf(photos: List<PhotoData>): Pair<Double, Double>? {
        val coords = photos.filter { it.gpsLat != null && it.gpsLon != null }
        if (coords.isEmpty()) return null
        return (coords.sumOf { it.gpsLat!! } / coords.size) to (coords.sumOf { it.gpsLon!! } / coords.size)
    }

    private fun tripPlaceName(
        photos: List<PhotoData>,
        cfg: AlbumsConfig,
        isOuting: Boolean,
        context: Context?,
        enableOnlinePoi: Boolean,
        savedPlaces: Map<String, String>,
        placeCache: MutableMap<String, PlaceInfo>,
    ): String {
        val seen = HashSet<Pair<Int, Int>>()
        val places = mutableListOf<PlaceInfo>()
        for (ph in photos) {
            if (ph.gpsLat == null || ph.gpsLon == null) continue
            val gk = (ph.gpsLat * 200).roundToInt() to (ph.gpsLon * 200).roundToInt()
            if (seen.add(gk)) {
                places += resolvePlace(ph.gpsLat, ph.gpsLon, cfg, context, isOuting, enableOnlinePoi, savedPlaces, placeCache)
            }
        }
        if (places.isEmpty()) return "Trip"
        if (isOuting) {
            val lms = places.mapNotNull { it.landmark }
            if (lms.isNotEmpty()) return lms.groupingBy { it }.eachCount().maxBy { it.value }.key
            val venues = places.mapNotNull { it.venue }
            if (venues.isNotEmpty()) return venues.groupingBy { it }.eachCount().maxBy { it.value }.key
        }
        val displays = places.map { it.display }.filter { it.isNotEmpty() }
        val uniqueDisplays = displays.toSet()
        if (uniqueDisplays.size == 1) return uniqueDisplays.first()
        val admin1s = places.map { it.admin1 }.filter { it.isNotEmpty() }.toSet()
        if (admin1s.size == 1) return slugify(admin1s.first())
        return displays.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: "Trip"
    }

    fun buildSmartAlbumPlan(
        photos: List<PhotoData>,
        cfg: AlbumsConfig,
        context: Context? = null,
        eventEmbs: Map<String, FloatArray> = emptyMap(),
        neutralEmbs: Map<String, FloatArray> = emptyMap(),
        minAlbumPhotos: Int = cfg.outingMinPhotos,
        enableOnlinePoi: Boolean = false,
        savedPlaces: Map<String, String> = emptyMap(),
        elapsedMs: Long = 0L,
    ): SortPlan {
        val placeCache = HashMap<String, PlaceInfo>()
        val (homeCoords, homeSource, homeLabel) = detectHome(photos, cfg, context, placeCache)
        if (photos.isEmpty()) {
            return SortPlan(homeLabel = homeLabel, homeSource = homeSource, minAlbumPhotosUsed = minAlbumPhotos, elapsedMs = elapsedMs)
        }

        val tripPhotos = mutableListOf<PhotoData>()
        val outingPhotos = mutableListOf<PhotoData>()
        val homePhotos = mutableListOf<PhotoData>()
        val noTsOrGps = mutableListOf<PhotoData>()

        for (ph in photos) {
            if (ph.captureTs == null || ph.gpsLat == null || ph.gpsLon == null) {
                noTsOrGps += ph
                continue
            }
            if (homeCoords == null) {
                tripPhotos += ph
                continue
            }
            val distKm = ClusteringEngine.haversineMeters(homeCoords.first, homeCoords.second, ph.gpsLat, ph.gpsLon) / 1000.0
            when {
                distKm <= cfg.homeRadiusKm -> homePhotos += ph
                distKm >= cfg.tripMinDistanceKm -> tripPhotos += ph
                else -> outingPhotos += ph
            }
        }

        // Tighter defaults prevent unrelated same-day stops from merging into one album
        val outingGapHours = minOf(cfg.outingMaxGapHours, 3.0)
        val outingRadiusKm = minOf(cfg.outingRadiusKm, 3.0)
        val attachPadSec = minOf(cfg.tripAttachNoGpsHours, 1.0) * 3600.0

        val rawAlbums = mutableListOf<Pair<String, MutableList<PhotoData>>>()
        for (seg in splitSegments(tripPhotos, cfg.tripMaxGapHours, cfg.tripRadiusKm, true, cfg, context, placeCache)) {
            if (seg.size >= maxOf(2, minAlbumPhotos - 1)) rawAlbums += "trip" to seg else noTsOrGps += seg
        }
        for (seg in splitSegments(outingPhotos, outingGapHours, outingRadiusKm, false, cfg, context, placeCache)) {
            if (seg.size >= minAlbumPhotos) rawAlbums += "outing" to seg else noTsOrGps += seg
        }

        val skipped = mutableListOf<SkippedPhotoItem>()
        for (ph in noTsOrGps) {
            var attached = false
            if (ph.captureTs != null) {
                for ((_, seg) in rawAlbums) {
                    val t0 = seg.mapNotNull { it.captureTs }.minOrNull() ?: continue
                    val t1 = seg.mapNotNull { it.captureTs }.maxOrNull() ?: continue
                    if (ph.captureTs in (t0 - attachPadSec)..(t1 + attachPadSec)) {
                        seg += ph
                        attached = true
                        break
                    }
                }
            }
            if (!attached) {
                val reason = when {
                    ph.captureTs == null -> "no_date"
                    ph.gpsLat == null -> "no_gps"
                    else -> "too_few_photos"
                }
                skipped += SkippedPhotoItem(ph.uri, ph.displayName, reason)
            }
        }

        val homeEventMin = maxOf(minAlbumPhotos, cfg.homeEventMinPhotos)
        for (seg in splitSegments(homePhotos, outingGapHours, minOf(cfg.homeRadiusKm, 2.5), false, cfg, context, placeCache)) {
            val (tag, _, _) = pickEventTagWithMargin(seg, eventEmbs, neutralEmbs, cfg)
            if ((tag != null && seg.size >= minAlbumPhotos) || seg.size >= homeEventMin) {
                rawAlbums += "event" to seg
            } else {
                for (ph in seg) skipped += SkippedPhotoItem(ph.uri, ph.displayName, "home_casual")
            }
        }

        rawAlbums.sortBy { pair -> pair.second.mapNotNull { it.captureTs }.minOrNull() ?: 0.0 }
        val usedNames = HashMap<String, Int>()
        val proposals = rawAlbums.mapIndexed { idx, (kind, seg) ->
            seg.sortWith(compareBy({ it.captureTs ?: 0.0 }, { it.displayName }))
            val tStart = seg.mapNotNull { it.captureTs }.minOrNull() ?: 0.0
            val tEnd = seg.mapNotNull { it.captureTs }.maxOrNull() ?: tStart
            val dStart = fmtDate(tStart, "yyyy-MM-dd")
            val dEnd = fmtDate(tEnd, "yyyy-MM-dd")
            val dateRange = if (dStart == dEnd) dStart else "$dStart to $dEnd"
            val monthYr = fmtDate(tStart, "MMM_yyyy")
            val centroid = centroidOf(seg)
            val place = tripPlaceName(seg, cfg, kind != "trip", context, enableOnlinePoi, savedPlaces, placeCache)
            val (tag, score, margin) = pickEventTagWithMargin(seg, eventEmbs, neutralEmbs, cfg)

            val baseName = when (kind) {
                "trip" -> "${place}_Trip_$monthYr"
                "outing" -> if (tag != null && !place.contains(tag, ignoreCase = true)) "${place}_${tag}_$monthYr" else "${place}_Event_$monthYr"
                else -> if (tag != null) "${tag}_${place}_$monthYr" else "${place}_Event_$monthYr"
            }
            val c = (usedNames[baseName] ?: 0) + 1
            usedNames[baseName] = c
            val folderName = if (c == 1) baseName else "${baseName}_%02d".format(c)

            AlbumProposal(
                albumId = "album_%04d".format(idx + 1),
                folderName = folderName,
                albumKind = kind,
                dateLabel = dStart,
                dateRangeLabel = dateRange,
                placeLabel = place,
                centroidLat = centroid?.first,
                centroidLon = centroid?.second,
                eventTag = tag,
                eventScore = score,
                eventMargin = margin,
                enabled = true,
                photos = seg.map {
                    AlbumPhotoItem(it.uri, it.displayName, it.size, it.captureTs, it.tsSource, it.gpsLat, it.gpsLon)
                }
            )
        }

        return SortPlan(
            totalPhotos = photos.size,
            totalAlbums = proposals.size,
            photosInAlbums = proposals.sumOf { it.photos.size },
            skippedCount = skipped.size,
            elapsedMs = elapsedMs,
            homeLabel = homeLabel,
            homeSource = homeSource,
            minAlbumPhotosUsed = minAlbumPhotos,
            textTaggingEnabled = eventEmbs.isNotEmpty(),
            albums = proposals,
            skipped = skipped,
        )
    }
}
