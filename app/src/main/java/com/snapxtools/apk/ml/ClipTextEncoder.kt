package com.snapxtools.apk.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.Closeable
import java.io.File
import java.nio.LongBuffer
import kotlin.math.sqrt

/**
 * Lightweight 100% offline CLIP text encoder using tokenizer.json vocab + text_model_quantized.onnx.
 * Zero Rust/native tokenizer dependency required.
 */
class ClipTextEncoder(modelManager: OnnxModelManager) : Closeable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val sess: OrtSession = modelManager.openSession(modelManager.clipTextFile, useNnapi = false)
    private val vocab: Map<String, Int> = loadVocab(modelManager.tokenizerFile)
    private val bosId: Int = vocab["<|startoftext|>"] ?: 49406
    private val eosId: Int = vocab["<|endoftext|>"] ?: 49407
    private val wordRegex = Regex("[a-z0-9]+")

    private fun loadVocab(tokFile: File): Map<String, Int> {
        val out = HashMap<String, Int>()
        runCatching {
            val root = Json.parseToJsonElement(tokFile.readText()).jsonObject
            val modelVocab = root["model"]?.jsonObject?.get("vocab")?.jsonObject
            modelVocab?.forEach { (k, v) -> out[k] = v.jsonPrimitive.content.toInt() }
            root["added_tokens"]?.jsonArray?.forEach { el ->
                val obj = el.jsonObject
                val content = obj["content"]?.jsonPrimitive?.content ?: return@forEach
                val id = obj["id"]?.jsonPrimitive?.content?.toIntOrNull() ?: return@forEach
                out[content] = id
            }
        }
        return out
    }

    private fun encodePromptToIds(prompt: String, ctxLen: Int = 77): Pair<LongArray, LongArray> {
        val ids = ArrayList<Long>(ctxLen)
        ids += bosId.toLong()
        for (m in wordRegex.findAll(prompt.lowercase())) {
            val w = m.value
            val endTok = "$w</w>"
            val id = vocab[endTok] ?: vocab[w]
            if (id != null) {
                ids += id.toLong()
                if (ids.size >= ctxLen - 1) break
            }
        }
        ids += eosId.toLong()
        val inputIds = LongArray(ctxLen) { if (it < ids.size) ids[it] else 0L }
        val attnMask = LongArray(ctxLen) { if (it < ids.size) 1L else 0L }
        return inputIds to attnMask
    }

    fun encode(prompt: String): FloatArray {
        val (ids, mask) = encodePromptToIds(prompt, 77)
        val shape = longArrayOf(1L, 77L)
        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), shape).use { idT ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(mask), shape).use { maskT ->
                val inputs = HashMap<String, OnnxTensor>()
                for (name in sess.inputNames) {
                    inputs[name] = if ("mask" in name) maskT else idT
                }
                sess.run(inputs).use { res ->
                    val outOpt = res.get("text_embeds")
                    val raw = if (outOpt.isPresent) outOpt.get().value else res[0].value
                    val row = (raw as? Array<*>)?.firstOrNull() as? FloatArray
                        ?: error("Unexpected CLIP text output type: ${raw?.javaClass}")
                    val vec = row.copyOf()
                    var normSq = 0.0
                    for (v in vec) normSq += v * v
                    val norm = sqrt(normSq).toFloat()
                    if (norm > 1e-12f) for (i in vec.indices) vec[i] /= norm
                    return vec
                }
            }
        }
    }

    override fun close() {
        runCatching { sess.close() }
    }
}
