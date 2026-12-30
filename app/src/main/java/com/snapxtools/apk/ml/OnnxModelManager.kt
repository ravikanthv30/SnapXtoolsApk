package com.snapxtools.apk.ml

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.File

/**
 * Manages the local ONNX model files.
 * Checks app-private filesDir/models first, then external filesDir/models (so adb push works easily).
 */
class OnnxModelManager(private val context: Context) {

    val internalModelsDir: File = File(context.filesDir, "models").apply { mkdirs() }
    val externalModelsDir: File? = context.getExternalFilesDir("models")?.apply { mkdirs() }

    private fun resolve(filename: String): File {
        val internal = File(internalModelsDir, filename)
        if (internal.exists()) return internal
        val ext = externalModelsDir?.let { File(it, filename) }
        if (ext != null && ext.exists()) return ext
        return internal
    }

    val clipVisionFile: File get() = resolve("vision_model_quantized.onnx")
    val clipTextFile: File get() = resolve("text_model_quantized.onnx")
    val tokenizerFile: File get() = resolve("tokenizer.json")
    val yunetFile: File get() = resolve("face_detection_yunet_2023mar.onnx")
    val sfaceFile: File get() = resolve("face_recognition_sface_2021dec.onnx")

    fun allCoreModelsPresent(): Boolean =
        clipVisionFile.exists() && yunetFile.exists() && sfaceFile.exists()

    fun albumTextModelsPresent(): Boolean =
        clipTextFile.exists() && tokenizerFile.exists()

    fun missingCoreModelNames(): List<String> = buildList {
        if (!clipVisionFile.exists()) add("vision_model_quantized.onnx")
        if (!yunetFile.exists()) add("face_detection_yunet_2023mar.onnx")
        if (!sfaceFile.exists()) add("face_recognition_sface_2021dec.onnx")
    }

    /**
     * Disables CPU busy-wait spinning — essential on mobile big.LITTLE CPUs
     * (and Android emulators) to avoid thread contention, battery drain & thermal throttling.
     */
    fun createOptimizedOptions(useNnapi: Boolean = false): OrtSession.SessionOptions {
        return OrtSession.SessionOptions().apply {
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            addConfigEntry("session.intra_op.allow_spinning", "0")
            addConfigEntry("session.inter_op.allow_spinning", "0")
            if (useNnapi) {
                runCatching { addNnapi() }
            }
        }
    }

    fun openSession(modelFile: File, useNnapi: Boolean = false): OrtSession {
        require(modelFile.exists()) { "ONNX model missing: ${modelFile.absolutePath}" }
        val env = OrtEnvironment.getEnvironment()
        return env.createSession(modelFile.absolutePath, createOptimizedOptions(useNnapi))
    }
}
