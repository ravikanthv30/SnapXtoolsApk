package com.snapxtools.apk.domain

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** Shared vector math matching Python v0.2 little-endian IEEE 754 float32 BLOB format. */
object VectorMath {
    fun unpackFloat32(blob: ByteArray?, dim: Int?): FloatArray? {
        if (blob == null || dim == null || dim <= 0 || blob.size != dim * 4) return null
        val buf = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(dim) { buf.float }
    }

    fun packFloat32(vec: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(vec.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        vec.forEach { buf.putFloat(it) }
        return buf.array()
    }

    fun cosineSimilarity(a: FloatArray?, b: FloatArray?): Double {
        if (a == null || b == null || a.size != b.size || a.isEmpty()) return 0.0
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            val x = a[i].toDouble()
            val y = b[i].toDouble()
            dot += x * y
            na += x * x
            nb += y * y
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom > 1e-12) dot / denom else 0.0
    }
}
