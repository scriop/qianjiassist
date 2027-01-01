package com.qianjiassistant.app.debug

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import com.qianjiassistant.app.service.SimGate

/**
 * Debug-only activity that paints a page with raw Canvas pixels while hiding all child nodes from
 * accessibility (importantForAccessibility = NO), mimicking WeChat 8.0.81 where screen has text
 * but accessibility sees an empty tree.
 */
class SimulatedOcrOnlyActivity : ComponentActivity() {
    private var mode: String = "bill"

    private class PixelOnlyView(activity: SimulatedOcrOnlyActivity, val mode: String) : View(activity) {
        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(if (mode == "black") Color.BLACK else Color.WHITE)
            if (mode == "black") return

            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            if (mode == "chat") {
                paint.color = Color.DKGRAY
                paint.textSize = 52f
                canvas.drawText("文件传输助手", 80f, 220f, paint)
                paint.textSize = 46f
                canvas.drawText("今晚一起吃饭吗", 120f, 520f, paint)
                canvas.drawText("好的，六点半见", 120f, 720f, paint)
                return
            }

            paint.color = Color.BLACK
            paint.textSize = 52f
            canvas.drawText("微信支付", 90f, 250f, paint)
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = 88f
            canvas.drawText("支付成功", 500f, 470f, paint)

            paint.typeface = Typeface.DEFAULT
            paint.textSize = 54f
            canvas.drawText("线下测试咖啡门店", 420f, 620f, paint)
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = 108f
            canvas.drawText("¥88.60", 520f, 800f, paint)

            paint.typeface = Typeface.DEFAULT
            paint.textSize = 44f
            paint.color = Color.GRAY
            canvas.drawText("支付方式", 90f, 980f, paint)
            paint.color = Color.BLACK
            canvas.drawText("零钱通账户", 460f, 980f, paint)

            if (mode == "conflict_low") {
                paint.color = Color.BLACK
                paint.typeface = Typeface.DEFAULT_BOLD
                paint.textSize = 100f
                canvas.drawText("¥66.60", 480f, 1150f, paint)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent?.getStringExtra("mode") ?: "bill"
        applySecureFlag()
        SimGate.virtualPackage = "com.tencent.mm"
        val root = PixelOnlyView(this, mode)
        // Ensure root is also ignored for a11y text so node parser sees no labels
        root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setContentView(root)
    }

    private fun applySecureFlag() {
        if (mode == "secure") window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        mode = intent.getStringExtra("mode") ?: "bill"
        applySecureFlag()
        setContentView(PixelOnlyView(this, mode).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
    }

    override fun onResume() {
        super.onResume()
        SimGate.virtualPackage = "com.tencent.mm"
        applySecureFlag()
    }

    override fun onPause() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        SimGate.virtualPackage = null
        super.onPause()
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onDestroy()
    }
}
