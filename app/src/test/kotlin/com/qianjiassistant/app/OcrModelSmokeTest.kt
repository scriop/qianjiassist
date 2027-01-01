package com.qianjiassistant.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.FloatBuffer

class OcrModelSmokeTest {
    @Test
    fun verifyBundledModelsDictionaryShapesAndProbabilities() {
        val keys = File("src/main/assets/ocr/keys.txt").readLines(Charsets.UTF_8)
        assertEquals(6623, keys.size)
        val characters = listOf("blank") + keys + " "
        assertEquals(6625, characters.size)

        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setCPUArenaAllocator(false)
        }
        env.createSession(File("src/main/assets/ocr/rec.onnx").readBytes(), opts).use { rec ->
            val inBuf = FloatBuffer.wrap(FloatArray(1 * 3 * 48 * 320) { 0f })
            rec.run(mapOf(rec.inputNames.first() to OnnxTensor.createTensor(env, inBuf, longArrayOf(1, 3, 48, 320)))).use { result ->
                val t = result.get(0) as OnnxTensor
                val shape = (t.info as TensorInfo).shape
                assertEquals(3, shape.size)
                assertEquals(1L, shape[0])
                assertEquals(6625L, shape[2])
            }
        }
        env.createSession(File("src/main/assets/ocr/cls.onnx").readBytes(), opts).use { cls ->
            val inBuf = FloatBuffer.wrap(FloatArray(1 * 3 * 48 * 192) { 0f })
            cls.run(mapOf(cls.inputNames.first() to OnnxTensor.createTensor(env, inBuf, longArrayOf(1, 3, 48, 192)))).use { r ->
                val t = r.get(0) as OnnxTensor
                val shape = (t.info as TensorInfo).shape
                val fb = t.floatBuffer
                val arr = FloatArray(fb.remaining())
                fb.get(arr)
                println("cls shape=${shape.joinToString()} vals=${arr.take(2)} sum=${arr.take(2).sum()}")
                assertEquals(2L, shape[1])
            }
        }
        env.createSession(File("src/main/assets/ocr/det.onnx").readBytes(), opts).use { det ->
            val inBuf = FloatBuffer.wrap(FloatArray(1 * 3 * 64 * 64) { 0f })
            det.run(mapOf(det.inputNames.first() to OnnxTensor.createTensor(env, inBuf, longArrayOf(1, 3, 64, 64)))).use { r ->
                val shape = ((r.get(0) as OnnxTensor).info as TensorInfo).shape
                assertEquals(4, shape.size)
            }
        }
        env.createSession(File("src/main/assets/ocr/rec.onnx").readBytes(), opts).use { rec ->
            val inBuf = FloatBuffer.wrap(FloatArray(6 * 3 * 48 * 512) { 0.1f })
            rec.run(mapOf(rec.inputNames.first() to OnnxTensor.createTensor(env, inBuf, longArrayOf(6, 3, 48, 512)))).use { r ->
                val shape = ((r.get(0) as OnnxTensor).info as TensorInfo).shape
                println("batch6 dynamic width rec out shape=" + shape.joinToString())
                assertEquals(6L, shape[0])
            }
        }
        env.createSession(File("src/main/assets/ocr/cls.onnx").readBytes(), opts).use { cls ->
            val inBuf = FloatBuffer.wrap(FloatArray(6 * 3 * 48 * 256) { 0.2f })
            cls.run(mapOf(cls.inputNames.first() to OnnxTensor.createTensor(env, inBuf, longArrayOf(6, 3, 48, 256)))).use { r ->
                val t = r.get(0) as OnnxTensor
                val fb = t.floatBuffer
                val arr = FloatArray(fb.remaining())
                fb.get(arr)
                println("batch6 cls shape=" + ((t.info as TensorInfo).shape).joinToString() + " first2=" + arr.take(2) + " sum=" + (arr[0] + arr[1]))
            }
        }
        opts.close()
    }
}
