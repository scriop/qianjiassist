package com.qianjiassistant.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.Display
import com.qianjiassistant.app.core.ocr.ImageQualityGuard
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

sealed class CaptureOutcome {
    data class Success(val fullBitmap: Bitmap) : CaptureOutcome()
    data class Failure(val errorCode: Int?, val isTimeout: Boolean, val isSecurityException: Boolean) : CaptureOutcome()
}

object OcrCapture {
    @Volatile
    var lastConvertError: String = ""
        private set

    suspend fun takeScreenshotOnce(service: AccessibilityService, timeoutMs: Long = 4000L): CaptureOutcome {
        if (android.os.Build.VERSION.SDK_INT < 30) {
            return CaptureOutcome.Failure(null, false, false)
        }
        return suspendCancellableCoroutine { cont ->
            val finished = AtomicBoolean(false)
            val handler = Handler(Looper.getMainLooper())
            val timeoutRunnable = Runnable {
                if (finished.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(CaptureOutcome.Failure(null, true, false))
                }
            }
            handler.postDelayed(timeoutRunnable, timeoutMs)
            val executor = Executor { r -> handler.post(r) }
            try {
                service.takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : AccessibilityService.TakeScreenshotCallback {
                    override fun onFailure(errorCode: Int) {
                        handler.removeCallbacks(timeoutRunnable)
                        if (finished.compareAndSet(false, true) && cont.isActive) {
                            cont.resume(CaptureOutcome.Failure(errorCode, false, false))
                        }
                    }

                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val win = finished.compareAndSet(false, true)
                        val bmp = releaseHardwareSafely(result)
                        handler.removeCallbacks(timeoutRunnable)
                        if (win && cont.isActive) {
                            if (bmp != null) cont.resume(CaptureOutcome.Success(bmp)) else cont.resume(CaptureOutcome.Failure(null, false, false))
                        } else {
                            if (bmp != null && !bmp.isRecycled) bmp.recycle()
                        }
                    }
                })
            } catch (e: SecurityException) {
                handler.removeCallbacks(timeoutRunnable)
                if (finished.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(CaptureOutcome.Failure(null, false, true))
                }
            } catch (e: Exception) {
                lastConvertError = "outer:" + e.javaClass.simpleName
                handler.removeCallbacks(timeoutRunnable)
                if (finished.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(CaptureOutcome.Failure(null, false, false))
                }
            }

            cont.invokeOnCancellation {
                finished.set(true)
                handler.removeCallbacks(timeoutRunnable)
            }
        }
    }

    private fun releaseHardwareSafely(result: AccessibilityService.ScreenshotResult): Bitmap? {
        val hwBuffer = result.hardwareBuffer ?: return null
        return try {
            try {
                val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, result.colorSpace)
                try {
                    hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                } finally {
                    hwBitmap?.recycle()
                }
            } finally {
                hwBuffer.close()
            }
        } catch (e: Exception) {
            lastConvertError = e.javaClass.simpleName + ":" + (e.message?.take(60) ?: "")
            null
        }
    }

    fun computeDenseLumaSamples(bmp: Bitmap): IntArray {
        // 48x32 grid: dense enough not to skip thin horizontal text lines between sample points.
        val cols = 48
        val rows = 32
        val out = IntArray(cols * rows)
        var idx = 0
        for (gy in 0 until rows) {
            val y = ((gy + 0.5f) / rows * bmp.height).toInt().coerceIn(0, bmp.height - 1)
            for (gx in 0 until cols) {
                val x = ((gx + 0.5f) / cols * bmp.width).toInt().coerceIn(0, bmp.width - 1)
                val p = bmp.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                out[idx++] = ((r * 299 + g * 587 + b * 114) / 1000)
            }
        }
        return out
    }

    fun isBlackOrBlank(bmp: Bitmap): Boolean {
        return ImageQualityGuard.isBlackOrBlankGraySamples(computeDenseLumaSamples(bmp), minMeanLuma = 5, minStdDev = 3.0)
    }

    fun imageHash(bmp: Bitmap): String {
        val cells = IntArray(192)
        for (cy in 0 until 12) {
            for (cx in 0 until 16) {
                var sum = 0
                var cnt = 0
                for (sy in 0 until 4) {
                    val y = ((cy + (sy + 0.5f) / 4f) / 12f * bmp.height).toInt().coerceIn(0, bmp.height - 1)
                    for (sx in 0 until 4) {
                        val x = ((cx + (sx + 0.5f) / 4f) / 16f * bmp.width).toInt().coerceIn(0, bmp.width - 1)
                        val p = bmp.getPixel(x, y)
                        sum += (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                        cnt++
                    }
                }
                cells[cy * 16 + cx] = if (cnt > 0) sum / cnt else 0
            }
        }
        val meanAll = cells.average()
        val sb = StringBuilder(48)
        for (i in 0 until 48) sb.append(if (cells[i] >= meanAll) '1' else '0')
        return java.lang.Long.toHexString(sb.toString().toLong(2))
    }
}
