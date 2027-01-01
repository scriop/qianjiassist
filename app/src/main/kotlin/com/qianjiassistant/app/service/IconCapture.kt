package com.qianjiassistant.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.core.graphics.get
import android.os.Handler
import android.os.Looper
import android.view.Display
import com.qianjiassistant.app.core.NodeSnapshot
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class IconTarget(
    val key: String,
    val fileName: String,
    val bounds: Rect,
)

object IconCapture {
    fun findIconBoundsAbove(root: NodeSnapshot, label: NodeSnapshot): Rect? {
        val labelCenterX = (label.left + label.right) / 2
        val candidates = root.flatten().filter { node ->
            node !== label && node.label.isEmpty() &&
                node.right > node.left && node.bottom > node.top &&
                valWidthOk(node.right - node.left, node.bottom - node.top) &&
                node.bottom <= label.top + 12 && label.top - node.bottom < 60 &&
                kotlin.math.abs((node.left + node.right) / 2 - labelCenterX) < 48
        }
        val best = candidates.maxByOrNull { it.bottom } ?: return null
        return Rect(best.left, best.top, best.right, best.bottom)
    }

    private fun valWidthOk(w: Int, h: Int): Boolean =
        w in 20..180 && h in 20..180 && w * 0.6f <= h && h * 0.6f <= w

    fun captureCrops(
        service: AccessibilityService,
        targets: List<IconTarget>,
        onComplete: (savedFileByKey: Map<String, String>) -> Unit,
    ) {
        val validTargets = targets.filter { t ->
            val w = t.bounds.width()
            val h = t.bounds.height()
            w in 12..200 && h in 12..200
        }.distinctBy { it.key }
        if (validTargets.isEmpty()) {
            onComplete(emptyMap())
            return
        }

        val executor = java.util.concurrent.Executor { runnable -> Handler(Looper.getMainLooper()).post(runnable) }
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onFailure(errorCode: Int) {
                    Handler(Looper.getMainLooper()).post { onComplete(emptyMap()) }
                }

                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    var softwareBitmap: Bitmap? = null
                    val saved = mutableMapOf<String, String>()
                    try {
                        val hwBuffer = result.hardwareBuffer ?: throw IllegalStateException("empty hardware buffer")
                        try {
                            val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, result.colorSpace)
                            try {
                                softwareBitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                            } finally {
                                hwBitmap?.recycle()
                            }
                        } finally {
                            hwBuffer.close()
                        }

                        val source = softwareBitmap
                        if (source != null && !source.isRecycled) {
                            val iconsDir = File(service.filesDir, "icons").apply { mkdirs() }
                            for (target in validTargets) {
                                try {
                                    val left = target.bounds.left.coerceIn(0, source.width - 1)
                                    val top = target.bounds.top.coerceIn(0, source.height - 1)
                                    val right = target.bounds.right.coerceIn(left + 1, source.width)
                                    val bottom = target.bounds.bottom.coerceIn(top + 1, source.height)
                                    val w = right - left
                                    val h = bottom - top
                                    if (w < 12 || h < 12) continue
                                    val cropped = Bitmap.createBitmap(source, left, top, w, h)
                                    try {
                                        val outFile = File(iconsDir, target.fileName)
                                        FileOutputStream(outFile).use { stream ->
                                            cropped.compress(Bitmap.CompressFormat.PNG, 100, stream)
                                        }
                                        saved[target.key] = target.fileName
                                    } finally {
                                        cropped.recycle()
                                    }
                                } catch (_: Exception) {
                                }
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        softwareBitmap?.recycle()
                    }
                    Handler(Looper.getMainLooper()).post { onComplete(saved) }
                }
            })
        } catch (_: Exception) {
            onComplete(emptyMap())
        }
    }

    private fun isUniformBackgroundCrop(bmp: Bitmap): Boolean {
        val w = bmp.width.coerceAtLeast(1)
        val h = bmp.height.coerceAtLeast(1)
        val samples = ArrayList<Int>(64)
        for (gy in 0 until 8) {
            val y = ((gy + 0.5) * h / 8).toInt().coerceIn(0, h - 1)
            for (gx in 0 until 8) {
                val x = ((gx + 0.5) * w / 8).toInt().coerceIn(0, w - 1)
                samples.add(bmp[x, y])
            }
        }
        var minR = 255; var maxR = 0; var minG = 255; var maxG = 0; var minB = 255; var maxB = 0
        for (c in samples) {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            minR = minOf(minR, r); maxR = maxOf(maxR, r)
            minG = minOf(minG, g); maxG = maxOf(maxG, g)
            minB = minOf(minB, b); maxB = maxOf(maxB, b)
        }
        return (maxR - minR) < 8 && (maxG - minG) < 8 && (maxB - minB) < 8
    }

    fun saveCropsFromBitmap(source: Bitmap, iconsDir: File, targets: List<IconTarget>): Map<String, String> {
        val saved = LinkedHashMap<String, String>()
        try {
            if (source.isRecycled) return saved
            iconsDir.mkdirs()
            for (target in targets) {
                val w0 = target.bounds.width()
                val h0 = target.bounds.height()
                if (w0 !in 12..200 || h0 !in 12..200) continue
                val left = target.bounds.left.coerceIn(0, source.width - 1)
                val top = target.bounds.top.coerceIn(0, source.height - 1)
                val right = target.bounds.right.coerceIn(left + 1, source.width)
                val bottom = target.bounds.bottom.coerceIn(top + 1, source.height)
                val w = right - left
                val h = bottom - top
                if (w !in 12..200 || h !in 12..200) continue
                val cropped = try { Bitmap.createBitmap(source, left, top, w, h) } catch (_: Exception) { null } ?: continue
                try {
                    if (isUniformBackgroundCrop(cropped)) continue
                    val outFile = File(iconsDir, target.fileName)
                    FileOutputStream(outFile).use { stream -> cropped.compress(Bitmap.CompressFormat.PNG, 100, stream) }
                    saved[target.key] = target.fileName
                } catch (_: Exception) {
                } finally {
                    if (!cropped.isRecycled) cropped.recycle()
                }
            }
        } finally {
            if (!source.isRecycled) source.recycle()
        }
        return saved
    }

    fun stableFileName(seed: String): String = "icon_" + UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString().replace("-", "").take(16) + ".png"
}
