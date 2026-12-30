package com.snapxtools.apk.ml

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ModelSpec(
    val fileName: String,
    val label: String,
    val url: String,
    val approxBytes: Long,
)

data class ModelDownloadProgress(
    val currentFileIndex: Int,
    val totalFiles: Int,
    val fileName: String,
    val bytesDone: Long,
    val bytesTotal: Long,
)

data class ModelImportResult(
    val imported: List<String>,
    val skipped: List<String>,
)

/**
 * Downloads or imports the 5 local ONNX model files directly into app-private filesDir/models/
 * so users never need a PC, adb, or access to Android/data/.
 */
object ModelDownloader {

    val REQUIRED_MODELS = listOf(
        ModelSpec(
            fileName = "vision_model_quantized.onnx",
            label = "CLIP Vision",
            url = "https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/onnx/vision_model_quantized.onnx",
            approxBytes = 89_117_001L,
        ),
        ModelSpec(
            fileName = "text_model_quantized.onnx",
            label = "CLIP Text",
            url = "https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/onnx/text_model_quantized.onnx",
            approxBytes = 64_504_507L,
        ),
        ModelSpec(
            fileName = "tokenizer.json",
            label = "Tokenizer",
            url = "https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/tokenizer.json",
            approxBytes = 2_224_119L,
        ),
        ModelSpec(
            fileName = "face_detection_yunet_2023mar.onnx",
            label = "YuNet Face Det",
            url = "https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx",
            approxBytes = 232_589L,
        ),
        ModelSpec(
            fileName = "face_recognition_sface_2021dec.onnx",
            label = "SFace Embed",
            url = "https://github.com/opencv/opencv_zoo/raw/main/models/face_recognition_sface/face_recognition_sface_2021dec.onnx",
            approxBytes = 38_696_353L,
        ),
    )

    private val KNOWN_BY_LOWER = REQUIRED_MODELS.associateBy { it.fileName.lowercase() }

    private fun isPresent(modelMgr: OnnxModelManager, fileName: String): Boolean {
        if (File(modelMgr.internalModelsDir, fileName).exists()) return true
        val ext = modelMgr.externalModelsDir?.let { File(it, fileName) }
        return ext != null && ext.exists()
    }

    fun missingModels(modelMgr: OnnxModelManager): List<ModelSpec> =
        REQUIRED_MODELS.filterNot { isPresent(modelMgr, it.fileName) }

    suspend fun downloadMissingModels(
        modelMgr: OnnxModelManager,
        onProgress: (ModelDownloadProgress) -> Unit,
    ): Result<Int> = withContext(Dispatchers.IO) {
        val missing = missingModels(modelMgr)
        if (missing.isEmpty()) return@withContext Result.success(0)

        var downloaded = 0
        for ((idx, spec) in missing.withIndex()) {
            val dest = File(modelMgr.internalModelsDir, spec.fileName)
            val part = File(modelMgr.internalModelsDir, "${spec.fileName}.part")
            var lastErr: Throwable? = null
            var ok = false
            for (attempt in 1..2) {
                try {
                    streamUrlToFile(spec.url, part) { done, total ->
                        onProgress(
                            ModelDownloadProgress(
                                currentFileIndex = idx + 1,
                                totalFiles = missing.size,
                                fileName = spec.label,
                                bytesDone = done,
                                bytesTotal = if (total > 0) total else spec.approxBytes,
                            )
                        )
                    }
                    if (part.length() < 1024L) error("Downloaded file unexpectedly small: ${spec.fileName}")
                    if (dest.exists()) dest.delete()
                    if (!part.renameTo(dest)) {
                        part.copyTo(dest, overwrite = true)
                        part.delete()
                    }
                    ok = true
                    downloaded++
                    break
                } catch (t: Throwable) {
                    lastErr = t
                    runCatching { part.delete() }
                }
            }
            if (!ok) {
                return@withContext Result.failure(lastErr ?: IllegalStateException("Failed downloading ${spec.fileName}"))
            }
        }
        Result.success(downloaded)
    }

    private fun streamUrlToFile(
        startUrl: String,
        target: File,
        onBytes: (Long, Long) -> Unit,
    ) {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects < 8) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "SnapXtoolsApk/0.2.0")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val next = conn.getHeaderField("Location") ?: error("Redirect missing Location header")
                conn.disconnect()
                currentUrl = URL(URL(currentUrl), next).toString()
                redirects++
                continue
            }
            if (code != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                error("HTTP $code downloading $currentUrl")
            }
            val contentLen = conn.contentLengthLong
            var totalRead = 0L
            var lastEmit = 0L
            conn.inputStream.use { inp ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        totalRead += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L || totalRead == contentLen) {
                            onBytes(totalRead, contentLen)
                            lastEmit = now
                        }
                    }
                }
            }
            conn.disconnect()
            onBytes(totalRead, if (contentLen > 0) contentLen else totalRead)
            return
        }
        error("Too many redirects for $startUrl")
    }

    suspend fun importFromUris(
        context: Context,
        modelMgr: OnnxModelManager,
        uris: List<Uri>,
    ): ModelImportResult = withContext(Dispatchers.IO) {
        val imported = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val resolver = context.contentResolver

        for (uri in uris) {
            val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: ""

            val spec = KNOWN_BY_LOWER[displayName.trim().lowercase()]
            if (spec == null) {
                skipped += displayName.ifEmpty { uri.toString() }
                continue
            }
            val dest = File(modelMgr.internalModelsDir, spec.fileName)
            val part = File(modelMgr.internalModelsDir, "${spec.fileName}.part")
            val ok = runCatching {
                resolver.openInputStream(uri)?.use { inp ->
                    part.outputStream().use { out -> inp.copyTo(out) }
                } ?: error("Cannot open stream")
                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) {
                    part.copyTo(dest, overwrite = true)
                    part.delete()
                }
            }.isSuccess
            if (ok) imported += spec.fileName else {
                runCatching { part.delete() }
                skipped += displayName
            }
        }
        ModelImportResult(imported, skipped)
    }
}
