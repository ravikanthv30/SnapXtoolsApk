package com.snapxtools.apk

import com.snapxtools.apk.domain.VectorMath
import org.junit.Assert.assertEquals
import org.junit.Test

class VectorMathTest {
    @Test
    fun packAndUnpackFloat32RoundTrip() {
        val original = floatArrayOf(0.5f, -0.25f, 1.0f, 0.0f)
        val packed = VectorMath.packFloat32(original)
        val unpacked = VectorMath.unpackFloat32(packed, original.size)
        assertEquals(original.size, unpacked!!.size)
        for (i in original.indices) {
            assertEquals(original[i], unpacked[i], 1e-6f)
        }
    }

    @Test
    fun cosineSimilarityMatchesExpected() {
        val a = floatArrayOf(1f, 0f, 0f)
        val b = floatArrayOf(1f, 0f, 0f)
        val c = floatArrayOf(0f, 1f, 0f)
        assertEquals(1.0, VectorMath.cosineSimilarity(a, b), 1e-6)
        assertEquals(0.0, VectorMath.cosineSimilarity(a, c), 1e-6)
    }
}
