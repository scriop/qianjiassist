package com.qianjiassistant.app.service

import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

object WeChatAssistPill {
    private var holder: WindowHolder? = null

    fun isShowing(): Boolean = holder != null

    fun show(service: QianjiAccessibilityService, onCaptureClick: () -> Unit, onManualClick: () -> Unit) {
        val run = Runnable {
            if (holder != null) return@Runnable
            val dp = service.resources.displayMetrics.density
            val params = WindowManager.LayoutParams(
                (72 * dp).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = (service.resources.displayMetrics.heightPixels * 0.42f).toInt()
            }
            var currentY = params.y
            val h = addOverlayOnService(service, params) {
                Card(cornerRadius = 14.dp, modifier = Modifier.padding(end = 6.dp)) {
                    Column(Modifier.padding(vertical = 4.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "⇕",
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures { change, dragAmount ->
                                        change.consume()
                                        currentY = (currentY + dragAmount.toInt()).coerceIn(200, service.resources.displayMetrics.heightPixels - 700)
                                        val cur = holder
                                        if (cur != null && !cur.hiddenByGuard) {
                                            cur.params.y = currentY
                                            try { cur.windowManager.updateViewLayout(cur.view, cur.params) } catch (_: Exception) {}
                                        }
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Button(
                            onClick = onCaptureClick,
                            minWidth = 0.dp,
                            minHeight = 44.dp,
                            cornerRadius = 10.dp,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
                        ) { Text("截图", style = MiuixTheme.textStyles.footnote2, color = Color.White) }
                        Spacer(Modifier.width(2.dp).padding(top = 4.dp))
                        Button(
                            onClick = onManualClick,
                            minWidth = 0.dp,
                            minHeight = 44.dp,
                            cornerRadius = 10.dp,
                            insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
                        ) { Text("手动", style = MiuixTheme.textStyles.footnote2) }
                    }
                }
            }
            holder = h
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run() else Handler(Looper.getMainLooper()).post(run)
    }

    fun dismiss() {
        val run = Runnable {
            holder?.removeSafely()
            holder = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run() else Handler(Looper.getMainLooper()).post(run)
    }
}

object OcrFallbackPrompt {
    private val handler = Handler(Looper.getMainLooper())
    private var holder: WindowHolder? = null
    private var dismissRunnable: Runnable? = null

    fun isShowing(): Boolean = holder != null

    fun show(
        service: QianjiAccessibilityService,
        reasonSummary: String,
        onRetryCapture: () -> Unit,
        onManual: () -> Unit,
        primaryText: String = "截图识别",
    ) {
        handler.post {
            dismiss()
            WeChatAssistPill.dismiss()
            val dp = service.resources.displayMetrics.density
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                x = 0
                y = -(112 * dp).toInt()
            }
            val h = addOverlayOnService(service, params) {
                Card(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "当前页面暂不支持自动识别",
                                style = MiuixTheme.textStyles.title4,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { dismiss() }, minWidth = 44.dp, minHeight = 44.dp) {
                                Icon(MiuixIcons.Symbol.Close.toImageVector(), contentDescription = "关闭提示", tint = MiuixTheme.colorScheme.onSurface)
                            }
                        }
                        Text(reasonSummary, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = onRetryCapture,
                                modifier = Modifier.weight(1f),
                                minHeight = 50.dp,
                                cornerRadius = 16.dp,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                            ) { Text(primaryText, style = MiuixTheme.textStyles.button) }
                            Button(
                                onClick = onManual,
                                modifier = Modifier.weight(1f),
                                minHeight = 50.dp,
                                cornerRadius = 16.dp,
                            ) { Text("手动记账", style = MiuixTheme.textStyles.button) }
                        }
                    }
                }
            }
            holder = h
            val autoDismiss = Runnable { dismiss() }
            dismissRunnable = autoDismiss
            handler.postDelayed(autoDismiss, 15_000L)
        }
    }

    fun dismiss() {
        val run = Runnable {
            dismissRunnable?.let { handler.removeCallbacks(it) }
            dismissRunnable = null
            holder?.removeSafely()
            holder = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run() else handler.post(run)
    }
}
