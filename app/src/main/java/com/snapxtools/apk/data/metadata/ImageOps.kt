package com.snapxtools.apk.data.metadata

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import com.snapxtools.apk.domain.FaceData
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object ImageOps {

    private val FILENAME_PATTERNS = listOf(
        Regex("""(\d{4})(\d{2})(\d{2})[_-](\d{2})(\d{2})(\d{2})"""),
        Regex("""(\d{4})[-_](\d{2})[-_](\d{2})[_-](\d{2})[-_](\d{2})[-_](\d{2})"""),
    )

    fun parseFilenameTimestampSec(name: String): Double? {
        for (pat in FILENAME_PATTERNS) {
            val m = pat.find(name) ?: continue
            val (y, mo, d, h, mi, s) = m.destructured
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val parsed = runCatching { fmt.parse("$y-$mo-$d $h:$mi:$s")?.time?.div(1000.0) }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    fun computeSha256(context: Context, uri: Uri): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        context.contentResolver.openInputStream(uri)?.use { stream ->
            while (true) {
                val read = stream.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun downscaleBitmap(src: Bitmap, maxSide: Int): Bitmap {
        val longest = max(src.width, src.height)
        if (longest <= maxSide) return src
        val scale = maxSide.toFloat() / longest.toFloat()
        val nw = max(1, (src.width * scale).roundToInt())
        val nh = max(1, (src.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(src, nw, nh, true)
    }

    private fun toGrayArray(bmp: Bitmap): FloatArray {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val gray = FloatArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            gray[i] = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
        }
        return gray
    }

    fun laplacianVariance(src: Bitmap, maxSide: Int = 512): Double {
        val small = downscaleBitmap(src, maxSide)
        val w = small.width
        val h = small.height
        if (w < 3 || h < 3) return 0.0
        val g = toGrayArray(small)
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val lap = g[row - w + x] + g[row + w + x] + g[row + x - 1] + g[row + x + 1] - 4f * g[row + x]
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return 0.0
        val mean = sum / count
        return max(0.0, sumSq / count - mean * mean)
    }

    fun tenengradSharpness(src: Bitmap): Double {
        val w = src.width
        val h = src.height
        if (w < 3 || h < 3) return 0.0
        val g = toGrayArray(src)
        var sum = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val up = (y - 1) * w
            val mid = y * w
            val dn = (y + 1) * w
            for (x in 1 until w - 1) {
                val gx = (g[up + x + 1] + 2f * g[mid + x + 1] + g[dn + x + 1]) -
                    (g[up + x - 1] + 2f * g[mid + x - 1] + g[dn + x - 1])
                val gy = (g[dn + x - 1] + 2f * g[dn + x] + g[dn + x + 1]) -
                    (g[up + x - 1] + 2f * g[up + x] + g[up + x + 1])
                sum += gx * gx + gy * gy
                count++
            }
        }
        return if (count > 0) (sum / count) / 16.0 else 0.0
    }

    fun backgroundSharpness(src: Bitmap, faces: List<FaceData>, maxSide: Int = 512): Double {
        val small = downscaleBitmap(src, maxSide)
        val w = small.width
        val h = small.height
        if (w < 12 || h < 12) return 0.0
        val g = toGrayArray(small)
        val mx = max(2, (w * 0.22).toInt())
        val my = max(2, (h * 0.22).toInt())

        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        var allSum = 0.0
        var allSumSq = 0.0
        var allCount = 0

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val lap = g[row - w + x] + g[row + w + x] + g[row + x - 1] + g[row + x + 1] - 4f * g[row + x]
                allSum += lap
                allSumSq += lap * lap
                allCount++
                val inBorder = y < my || x < mx || x >= w - mx
                if (!inBorder) continue
                var insideFace = false
                for (f in faces) {
                    if (x >= (f.x1 * w).toInt() - 4 && x <= (f.x2 * w).toInt() + 4 &&
                        y >= (f.y1 * h).toInt() - 4 && y <= (f.y2 * h).toInt() + 4
                    ) {
                        insideFace = true
                        break
                    }
                }
                if (!insideFace) {
                    sum += lap
                    sumSq += lap * lap
                    count++
                }
            }
        }
        if (count >= 32) {
            val mean = sum / count
            return max(0.0, sumSq / count - mean * mean)
        }
        val mean = allSum / max(1, allCount)
        return max(0.0, allSumSq / max(1, allCount) - mean * mean)
    }

    /**
     * Exact closed-form 2D Umeyama similarity alignment (src 5-pt -> ArcFace/SFace 112x112 template).
     * Requires zero OpenCV/native math libraries.
     */
    fun alignFace5pt(src: Bitmap, landmarksPx: Array<FloatArray>, outputSize: Int = 112): Bitmap {
        val scaleT = outputSize / 112f
        val dst = arrayOf(
            floatArrayOf(38.2946f * scaleT, 51.6963f * scaleT),
            floatArrayOf(73.5318f * scaleT, 51.5014f * scaleT),
            floatArrayOf(56.0252f * scaleT, 71.7366f * scaleT),
            floatArrayOf(41.5493f * scaleT, 92.3655f * scaleT),
            floatArrayOf(70.7299f * scaleT, 92.2041f * scaleT),
        )
        // Closed-form 2D similarity: dst = s * R(theta) * src + t
        var sxm = 0.0; var sym = 0.0; var dxm = 0.0; var dym = 0.0
        for (i in 0 until 5) {
            sxm += landmarksPx[i][0]; sym += landmarksPx[i][1]
            dxm += dst[i][0]; dym += dst[i][1]
        }
        sxm /= 5.0; sym /= 5.0; dxm /= 5.0; dym /= 5.0

        var numA = 0.0; var numB = 0.0; var denom = 0.0
        for (i in 0 until 5) {
            val sx = landmarksPx[i][0] - sxm
            val sy = landmarksPx[i][1] - sym
            val dx = dst[i][0] - dxm
            val dy = dst[i][1] - dym
            numA += sx * dx + sy * dy
            numB += sx * dy - sy * dx
            denom += sx * sx + sy * sy
        }
        val m = Matrix()
        if (denom > 1e-9) {
            val a = numA / denom
            val b = numB / denom
            val tx = dxm - (a * sxm - b * sym)
            val ty = dym - (b * sxm + a * sym)
            m.setValues(
                floatArrayOf(
                    a.toFloat(), (-b).toFloat(), tx.toFloat(),
                    b.toFloat(), a.toFloat(), ty.toFloat(),
                    0f, 0f, 1f
                )
            )
        }
        val out = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, m, paint)
        return out
    }
}
