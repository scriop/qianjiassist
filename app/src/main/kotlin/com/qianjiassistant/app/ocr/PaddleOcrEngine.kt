package com.qianjiassistant.app.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Debug
import android.os.SystemClock
import com.qianjiassistant.app.core.ocr.CtcDecoder
import com.qianjiassistant.app.core.ocr.DbPostProcessor
import com.qianjiassistant.app.core.ocr.OcrPreprocess
import com.qianjiassistant.app.core.ocr.OcrSpan
import java.nio.ByteOrder
import kotlin.math.ceil

data class OcrEngineRun(
    val spans: List<OcrSpan>,
    val durationMs: Long,
    val coldLoadMs: Long,
    val coldLoadNativeHeapMb: Float,
)

class PaddleOcrEngine private constructor(private val appContext: Context) {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val detSession: OrtSession
    private val clsSession: OrtSession
    private val recSession: OrtSession
    private val characters: List<String>
    val coldLoadMs: Long
    val coldLoadNativeHeapMb: Float

    private val runLock = Any()

    init {
        val nativeBefore = Debug.getNativeHeapAllocatedSize()
        val t0 = SystemClock.elapsedRealtime()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setInterOpNumThreads(1)
            setCPUArenaAllocator(false)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        try {
            val detBytes = appContext.assets.open("ocr/det.onnx").use { it.readBytes() }
            detSession = env.createSession(detBytes, opts)
            val clsBytes = appContext.assets.open("ocr/cls.onnx").use { it.readBytes() }
            clsSession = env.createSession(clsBytes, opts)
            val recBytes = appContext.assets.open("ocr/rec.onnx").use { it.readBytes() }
            recSession = env.createSession(recBytes, opts)
            val keys = appContext.assets.open("ocr/keys.txt").bufferedReader(Charsets.UTF_8).use { it.readLines() }
            characters = listOf("blank") + keys + " "
            require(keys.size + 2 == 6625) { "OCR dictionary mismatch: ${keys.size}" }
            coldLoadMs = SystemClock.elapsedRealtime() - t0
            coldLoadNativeHeapMb = (Debug.getNativeHeapAllocatedSize() - nativeBefore) / (1024f * 1024f)
        } finally {
            opts.close()
        }
    }

    fun recognize(input: Bitmap): OcrEngineRun {
        synchronized(runLock) {
            val startMs = SystemClock.elapsedRealtime()
            val scaledInput = prepareDetBitmap(input)
            val detInputW = scaledInput.width
            val detInputH = scaledInput.height
            try {
                val detFloats = bitmapToNchw(scaledInput)
                val probMap: FloatArray
                val outH: Int
                val outW: Int
                val detTensor = OnnxTensor.createTensor(env, directFloatBuffer(detFloats), longArrayOf(1, 3, detInputH.toLong(), detInputW.toLong()))
                detTensor.use { tensor ->
                    detSession.run(mapOf(detSession.inputNames.first() to tensor)).use { result ->
                        val out = result.get(0) as OnnxTensor
                        val shape = (out.info as TensorInfo).shape
                        outH = shape[shape.size - 2].toInt()
                        outW = shape[shape.size - 1].toInt()
                        val fb = out.floatBuffer
                        probMap = FloatArray(fb.remaining())
                        fb.get(probMap)
                    }
                }

                val boxes = DbPostProcessor.detect(probMap, outW, outH, input.width, input.height)
                if (boxes.isEmpty()) {
                    return OcrEngineRun(emptyList(), SystemClock.elapsedRealtime() - startMs, coldLoadMs, coldLoadNativeHeapMb)
                }

                val crops = ArrayList<Bitmap>()
                try {
                    for (box in boxes) {
                        val padV = (box.b - box.t) / 10
                        val padH = (box.r - box.l) / 25
                        val l = (box.l - padH).coerceIn(0, (input.width - 2).coerceAtLeast(0))
                        val t = (box.t - padV).coerceIn(0, (input.height - 2).coerceAtLeast(0))
                        val r = (box.r + padH).coerceIn(l + 1, input.width)
                        val b = (box.b + padV).coerceIn(t + 1, input.height)
                        crops.add(Bitmap.createBitmap(input, l, t, r - l, b - t))
                    }

                    val oriented = classifyOrientation(crops)
                    val recognized = recognizeBatch(oriented)
                    val spans = ArrayList<OcrSpan>()
                    for (i in boxes.indices) {
                        val (text, conf) = recognized[i]
                        val clean = text.trim()
                        if (clean.isNotEmpty()) {
                            val b = boxes[i]
                            spans.add(OcrSpan(clean, conf.coerceIn(0f, 1f), b.l, b.t, b.r, b.b))
                        }
                    }
                    return OcrEngineRun(spans, SystemClock.elapsedRealtime() - startMs, coldLoadMs, coldLoadNativeHeapMb)
                } finally {
                    crops.forEach { if (!it.isRecycled) it.recycle() }
                }
            } finally {
                if (!scaledInput.isRecycled) scaledInput.recycle()
            }
        }
    }

    private fun prepareDetBitmap(src: Bitmap): Bitmap {
        val (tw, th) = OcrPreprocess.detTargetSize(src.width, src.height, limitMinSide = 640, maxLongSide = 1024)
        val argb = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(argb)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, android.graphics.Rect(0, 0, src.width, src.height), android.graphics.Rect(0, 0, tw, th), paint)
        return argb
    }

    private fun bitmapToNchw(bitmap: Bitmap): FloatArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = FloatArray(3 * w * h)
        val planeSize = w * h
        for (i in 0 until planeSize) {
            val p = pixels[i]
            val r = ((p shr 16) and 0xFF) / 255f
            val g = ((p shr 8) and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            out[i] = (r - 0.5f) / 0.5f
            out[planeSize + i] = (g - 0.5f) / 0.5f
            out[2 * planeSize + i] = (b - 0.5f) / 0.5f
        }
        return out
    }

    private fun classifyOrientation(crops: MutableList<Bitmap>): List<Bitmap> {
        val baseH = 48
        val baseW = 192
        val result = ArrayList(crops)
        val batchSize = 6
        var i = 0
        val tempResized = ArrayList<Bitmap>()
        try {
            while (i < result.size) {
                val end = minOf(i + batchSize, result.size)
                var maxRatio = baseW.toFloat() / baseH
                for (k in i until end) {
                    val bmp = result[k]
                    maxRatio = maxOf(maxRatio, bmp.width.toFloat() / bmp.height.coerceAtLeast(1))
                }
                val imgW = (baseH * maxRatio).toInt().coerceAtLeast(baseW)
                val count = end - i
                val batchArr = FloatArray(count * 3 * baseH * imgW)
                val plane = baseH * imgW
                for (j in 0 until count) {
                    val bmp = result[i + j]
                    val rw = minOf(imgW, ceil(baseH * (bmp.width.toFloat() / bmp.height.coerceAtLeast(1))).toInt()).coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bmp, rw, baseH, true)
                    tempResized.add(scaled)
                    val px = IntArray(rw * baseH)
                    scaled.getPixels(px, 0, rw, 0, 0, rw, baseH)
                    val baseOffset = j * 3 * plane
                    for (y in 0 until baseH) {
                        for (x in 0..<rw) {
                            val p = px[y * rw + x]
                            val idx = baseOffset + y * imgW + x
                            batchArr[idx] = (((p shr 16) and 0xFF) / 255f - 0.5f) / 0.5f
                            batchArr[plane + idx] = (((p shr 8) and 0xFF) / 255f - 0.5f) / 0.5f
                            batchArr[2 * plane + idx] = ((p and 0xFF) / 255f - 0.5f) / 0.5f
                        }
                    }
                }
                val tensor = OnnxTensor.createTensor(env, directFloatBuffer(batchArr), longArrayOf(count.toLong(), 3, baseH.toLong(), imgW.toLong()))
                tensor.use { t ->
                    clsSession.run(mapOf(clsSession.inputNames.first() to t)).use { res ->
                        val out = res.get(0) as OnnxTensor
                        val fb = out.floatBuffer
                        val probs = FloatArray(fb.remaining())
                        fb.get(probs)
                        for (j in 0 until count) {
                            val p0 = probs[j * 2]
                            val p1 = probs[j * 2 + 1]
                            if (p1 > p0 && p1 > 0.9f) {
                                val old = result[i + j]
                                val rotated = Bitmap.createBitmap(old, 0, 0, old.width, old.height, Matrix().apply { postRotate(180f) }, true)
                                if (rotated !== old) {
                                    result[i + j] = rotated
                                    crops[i + j] = rotated
                                    if (!old.isRecycled) old.recycle()
                                }
                            }
                        }
                    }
                }
                i = end
            }
        } finally {
            // scaled bitmaps are distinct objects from rotated result bitmaps; recycle scaled ones
            tempResized.forEach { if (!it.isRecycled) it.recycle() }
        }
        return result
    }

    private fun recognizeBatch(images: List<Bitmap>): List<Pair<String, Float>> {
        val baseH = 48
        val baseW = 320
        val out = arrayOfNulls<Pair<String, Float>>(images.size).toMutableList()
        val sortedIndices = images.indices.sortedBy { images[it].width.toFloat() / images[it].height.coerceAtLeast(1) }
        val batchSize = 6
        var i = 0
        while (i < sortedIndices.size) {
            val end = minOf(i + batchSize, sortedIndices.size)
            val batchIdxs = sortedIndices.subList(i, end)
            var maxRatio = baseW.toFloat() / baseH
            for (k in batchIdxs) {
                val bmp = images[k]
                maxRatio = maxOf(maxRatio, bmp.width.toFloat() / bmp.height.coerceAtLeast(1))
            }
            val imgW = (baseH * maxRatio).toInt().coerceAtLeast(baseW)
            val count = batchIdxs.size
            val batchArr = FloatArray(count * 3 * baseH * imgW)
            val plane = baseH * imgW
            val scaledList = ArrayList<Bitmap>(count)
            try {
                for (j in 0 until count) {
                    val bmp = images[batchIdxs[j]]
                    val ratio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                    val rw = minOf(imgW, ceil(baseH * ratio).toInt()).coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bmp, rw, baseH, true)
                    scaledList.add(scaled)
                    val px = IntArray(rw * baseH)
                    scaled.getPixels(px, 0, rw, 0, 0, rw, baseH)
                    val baseOffset = j * 3 * plane
                    for (y in 0 until baseH) {
                        for (x in 0 until rw) {
                            val p = px[y * rw + x]
                            val idx = baseOffset + y * imgW + x
                            batchArr[idx] = (((p shr 16) and 0xFF) / 255f - 0.5f) / 0.5f
                            batchArr[plane + idx] = (((p shr 8) and 0xFF) / 255f - 0.5f) / 0.5f
                            batchArr[2 * plane + idx] = ((p and 0xFF) / 255f - 0.5f) / 0.5f
                        }
                    }
                }
                val tensor = OnnxTensor.createTensor(env, directFloatBuffer(batchArr), longArrayOf(count.toLong(), 3, baseH.toLong(), imgW.toLong()))
                tensor.use { t ->
                    recSession.run(mapOf(recSession.inputNames.first() to t)).use { res ->
                        val ot = res.get(0) as OnnxTensor
                        val shape = (ot.info as TensorInfo).shape
                        val timeSteps = shape[1].toInt()
                        val numClasses = shape[2].toInt()
                        val fb = ot.floatBuffer
                        val probs = FloatArray(fb.remaining())
                        fb.get(probs)
                        for (j in 0 until count) {
                            out[batchIdxs[j]] = CtcDecoder.decode(probs, j, timeSteps, numClasses, characters)
                        }
                    }
                }
            } finally {
                scaledList.forEach { if (!it.isRecycled) it.recycle() }
            }
            i = end
        }
        return out.map { it ?: Pair("", 0f) }
    }

    private fun directFloatBuffer(arr: FloatArray) = java.nio.ByteBuffer
        .allocateDirect(arr.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply { put(arr); position(0) }

    companion object {
        @Volatile
        private var cached: PaddleOcrEngine? = null

        fun get(context: Context): PaddleOcrEngine =
            cached ?: synchronized(this) {
                cached ?: PaddleOcrEngine(context.applicationContext).also { cached = it }
            }
    }
}
