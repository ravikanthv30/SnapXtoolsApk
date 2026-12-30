package com.snapxtools.apk.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.snapxtools.apk.data.metadata.ImageOps
import com.snapxtools.apk.domain.FaceData
import java.io.Closeable
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Kotlin + ONNX Runtime Android inference pipeline (CLIP Vision + YuNet + SFace).
 * Mirrors SnapXtools PC v0.2 preprocessing and outputs exactly.
 */
class OnnxPipeline(modelManager: OnnxModelManager, useNnapi: Boolean = false) : Closeable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val clipSess: OrtSession = modelManager.openSession(modelManager.clipVisionFile, useNnapi)
    private val yunetSess: OrtSession = modelManager.openSession(modelManager.yunetFile, useNnapi)
    private val sfaceSess: OrtSession = modelManager.openSession(modelManager.sfaceFile, useNnapi)

    val sceneModelName = "clip-vit-base-patch32-vision-int8"
    val faceModelName = "sface-2021dec"

    private val clipMean = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
    private val clipStd = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)

    private fun l2Normalize(vec: FloatArray): FloatArray {
        var normSq = 0.0
        for (v in vec) normSq += v * v
        val norm = sqrt(normSq).toFloat()
        if (norm > 1e-12f) {
            for (i in vec.indices) vec[i] /= norm
        }
        return vec
    }

    fun encodeScene(rgb: Bitmap): FloatArray {
        val size = 224
        val short = min(rgb.width, rgb.height)
        val left = (rgb.width - short) / 2
        val top = (rgb.height - short) / 2
        val cropped = Bitmap.createBitmap(rgb, left, top, short, short)
        val resized = Bitmap.createScaledBitmap(cropped, size, size, true)

        val pixels = IntArray(size * size)
        resized.getPixels(pixels, 0, size, 0, 0, size, size)
        val plane = size * size
        val data = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val c = pixels[i]
            data[i] = (Color.red(c) / 255f - clipMean[0]) / clipStd[0]
            data[plane + i] = (Color.green(c) / 255f - clipMean[1]) / clipStd[1]
            data[2 * plane + i] = (Color.blue(c) / 255f - clipMean[2]) / clipStd[2]
        }

        val inputName = clipSess.inputNames.first()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, size.toLong(), size.toLong())).use { tensor ->
            clipSess.run(mapOf(inputName to tensor)).use { result ->
                val outOpt = result.get("image_embeds")
                val raw = if (outOpt.isPresent) outOpt.get().value else result[0].value
                val row = (raw as? Array<*>)?.firstOrNull() as? FloatArray
                    ?: error("Unexpected CLIP vision output type: ${raw?.javaClass}")
                return l2Normalize(row.copyOf())
            }
        }
    }

    private data class DetBox(
        val x1: Float, val y1: Float, val x2: Float, val y2: Float,
        val score: Float,
        val kps: Array<FloatArray>,
    )

    private fun runYunet(rgb: Bitmap, inputSize: Int = 640, scoreThr: Float = 0.48f): List<DetBox> {
        val ow = rgb.width
        val oh = rgb.height
        val scale = min(inputSize.toFloat() / max(1, ow), inputSize.toFloat() / max(1, oh))
        val nw = max(1, (ow * scale).roundToInt())
        val nh = max(1, (oh * scale).roundToInt())

        val scaled = Bitmap.createScaledBitmap(rgb, nw, nh, true)
        val canvasBmp = Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(scaled, 0f, 0f, null)

        val pixels = IntArray(inputSize * inputSize)
        canvasBmp.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
        val plane = inputSize * inputSize
        val data = FloatArray(3 * plane)
        // YuNet expects BGR float32 [0, 255] NCHW
        for (i in 0 until plane) {
            val c = pixels[i]
            data[i] = Color.blue(c).toFloat()
            data[plane + i] = Color.green(c).toFloat()
            data[2 * plane + i] = Color.red(c).toFloat()
        }

        val inputName = yunetSess.inputNames.first()
        val dets = mutableListOf<DetBox>()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, inputSize.toLong(), inputSize.toLong())).use { tensor ->
            yunetSess.run(mapOf(inputName to tensor)).use { result ->
                for (stride in intArrayOf(8, 16, 32)) {
                    val clsOpt = result.get("cls_$stride")
                    val objOpt = result.get("obj_$stride")
                    val boxOpt = result.get("bbox_$stride")
                    val kpsOpt = result.get("kps_$stride")
                    if (!clsOpt.isPresent || !objOpt.isPresent || !boxOpt.isPresent || !kpsOpt.isPresent) continue

                    val clsArr = flattenFloats(clsOpt.get().value)
                    val objArr = flattenFloats(objOpt.get().value)
                    val boxArr = flattenFloats(boxOpt.get().value)
                    val kpsArr = flattenFloats(kpsOpt.get().value)

                    val cols = inputSize / stride
                    val rows = inputSize / stride
                    val nCells = min(clsArr.size, objArr.size)
                    for (idx in 0 until nCells) {
                        val c = clsArr[idx].coerceIn(0f, 1f)
                        val o = objArr[idx].coerceIn(0f, 1f)
                        val sc = sqrt(c * o)
                        if (sc < scoreThr) continue
                        val gx = idx % cols
                        val gy = idx / cols
                        if (gy >= rows) continue

                        val bo = idx * 4
                        val cx = (gx + boxArr[bo]) * stride
                        val cy = (gy + boxArr[bo + 1]) * stride
                        val bw = exp(boxArr[bo + 2]) * stride
                        val bh = exp(boxArr[bo + 3]) * stride

                        val x1 = (cx - 0.5f * bw) / scale
                        val y1 = (cy - 0.5f * bh) / scale
                        val x2 = (cx + 0.5f * bw) / scale
                        val y2 = (cy + 0.5f * bh) / scale

                        val ko = idx * 10
                        val kps = Array(5) { k ->
                            floatArrayOf(
                                (gx + kpsArr[ko + 2 * k]) * stride / scale,
                                (gy + kpsArr[ko + 2 * k + 1]) * stride / scale
                            )
                        }
                        dets += DetBox(x1, y1, x2, y2, sc, kps)
                    }
                }
            }
        }
        return dets
    }

    private fun nms(boxes: List<DetBox>, iouThr: Float = 0.35f): List<DetBox> {
        val sorted = boxes.sortedByDescending { it.score }
        val kept = mutableListOf<DetBox>()
        for (cand in sorted) {
            val ca = max(0f, cand.x2 - cand.x1) * max(0f, cand.y2 - cand.y1)
            var suppress = false
            for (k in kept) {
                val xx1 = max(cand.x1, k.x1)
                val yy1 = max(cand.y1, k.y1)
                val xx2 = min(cand.x2, k.x2)
                val yy2 = min(cand.y2, k.y2)
                val inter = max(0f, xx2 - xx1) * max(0f, yy2 - yy1)
                val ka = max(0f, k.x2 - k.x1) * max(0f, k.y2 - k.y1)
                val denom = ca + ka - inter
                if (denom > 0f && inter / denom > iouThr) {
                    suppress = true
                    break
                }
            }
            if (!suppress) kept += cand
        }
        return kept
    }

    private fun embedAligned(aligned: Bitmap): FloatArray {
        val size = 112
        val img = if (aligned.width == size && aligned.height == size) aligned else Bitmap.createScaledBitmap(aligned, size, size, true)
        val pixels = IntArray(size * size)
        img.getPixels(pixels, 0, size, 0, 0, size, size)
        val plane = size * size
        val data = FloatArray(3 * plane)
        // SFace expects BGR float32 [0, 255] NCHW
        for (i in 0 until plane) {
            val c = pixels[i]
            data[i] = Color.blue(c).toFloat()
            data[plane + i] = Color.green(c).toFloat()
            data[2 * plane + i] = Color.red(c).toFloat()
        }
        val inputName = sfaceSess.inputNames.first()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, size.toLong(), size.toLong())).use { tensor ->
            sfaceSess.run(mapOf(inputName to tensor)).use { result ->
                val raw = result[0].value
                val row = (raw as? Array<*>)?.firstOrNull() as? FloatArray
                    ?: error("Unexpected SFace output type: ${raw?.javaClass}")
                return l2Normalize(row.copyOf())
            }
        }
    }

    fun detectAndEmbedFaces(rgb: Bitmap): List<FaceData> {
        val ow = rgb.width
        val oh = rgb.height
        val acc = mutableListOf<DetBox>()
        val base = runYunet(rgb)
        acc += base

        // Mild high-res tile rescue when working bitmap is large and no prominent face found
        val maxAreaRatio = base.maxOfOrNull {
            max(0f, it.x2 - it.x1) * max(0f, it.y2 - it.y1) / max(1f, (ow * oh).toFloat())
        } ?: 0f
        if (max(ow, oh) >= 1200 && (base.isEmpty() || maxAreaRatio < 0.025f)) {
            val tw = (ow * 0.60f).roundToInt()
            val th = (oh * 0.60f).roundToInt()
            for (ox in intArrayOf(0, max(0, ow - tw))) {
                for (oy in intArrayOf(0, max(0, oh - th))) {
                    val tile = Bitmap.createBitmap(rgb, ox, oy, min(tw, ow - ox), min(th, oh - oy))
                    for (t in runYunet(tile)) {
                        val shifted = Array(5) { k -> floatArrayOf(t.kps[k][0] + ox, t.kps[k][1] + oy) }
                        acc += DetBox(t.x1 + ox, t.y1 + oy, t.x2 + ox, t.y2 + oy, t.score, shifted)
                    }
                }
            }
        }

        val kept = nms(acc)
        val out = mutableListOf<FaceData>()
        for (d in kept) {
            val bx1 = d.x1.coerceIn(0f, ow.toFloat())
            val by1 = d.y1.coerceIn(0f, oh.toFloat())
            val bx2 = d.x2.coerceIn(0f, ow.toFloat())
            val by2 = d.y2.coerceIn(0f, oh.toFloat())
            if (bx2 - bx1 < 12f || by2 - by1 < 12f) continue

            val aligned = ImageOps.alignFace5pt(rgb, d.kps, 112)
            val eyeBand = Bitmap.createBitmap(aligned, 18, 32, 76, 38)
            val sharp = ImageOps.tenengradSharpness(eyeBand)
            val emb = embedAligned(aligned)
            val lmNorm = d.kps.map { listOf((it[0] / ow).toDouble(), (it[1] / oh).toDouble()) }

            out += FaceData(
                faceIndex = 0,
                detScore = d.score.toDouble(),
                x1 = (bx1 / ow).toDouble(),
                y1 = (by1 / oh).toDouble(),
                x2 = (bx2 / ow).toDouble(),
                y2 = (by2 / oh).toDouble(),
                landmarks = lmNorm,
                sharpness = sharp,
                eyesOpenScore = null,
                eyeSource = "none",
                embModel = faceModelName,
                emb = emb,
            )
        }
        return out.sortedByDescending { it.area }.mapIndexed { idx, f -> f.copy(faceIndex = idx) }
    }

    private fun flattenFloats(value: Any?): FloatArray {
        val out = ArrayList<Float>()
        fun walk(v: Any?) {
            when (v) {
                is FloatArray -> for (x in v) out.add(x)
                is Array<*> -> for (item in v) walk(item)
            }
        }
        walk(value)
        return out.toFloatArray()
    }

    override fun close() {
        runCatching { clipSess.close() }
        runCatching { yunetSess.close() }
        runCatching { sfaceSess.close() }
    }
}
