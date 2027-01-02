package com.qianjiassistant.app.debug

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.qianjiassistant.app.R
import com.qianjiassistant.app.service.SimGate
import org.json.JSONObject
import java.io.File

class WeChatSimActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderSample()
    }

    override fun onResume() {
        super.onResume()
        SimGate.virtualPackage = "com.tencent.mm"
    }

    override fun onDestroy() {
        if (SimGate.virtualPackage == "com.tencent.mm") SimGate.virtualPackage = null
        super.onDestroy()
    }

    private fun renderSample() {
        SimGate.virtualPackage = "com.tencent.mm"
        val sample = intent?.getStringExtra("sample_id") ?: "wx_bill1"
        val dir = getExternalFilesDir("wx_sim") ?: filesDir
        val f = File(dir, "$sample.json")
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        if (f.exists()) {
            val arr = JSONObject(f.readText(Charsets.UTF_8)).getJSONArray("nodes")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val clsName = o.optString("cls", "text")
                val view: View = when (clsName) {
                    "button" -> Button(this)
                    "image" -> ImageView(this)
                    else -> TextView(this)
                }
                val text = o.optString("text", "")
                val desc = o.optString("desc", "")
                if (view is TextView) view.text = text
                if (desc.isNotEmpty()) view.contentDescription = desc
                view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                val idName = o.optString("id", "")
                if (idName.isNotEmpty()) {
                    val resId = when (idName) {
                        "tenpay_keyboard_1" -> R.id.tenpay_keyboard_1
                        "tenpay_keyboard_2" -> R.id.tenpay_keyboard_2
                        "tenpay_keyboard_3" -> R.id.tenpay_keyboard_3
                        "tenpay_keyboard_d" -> R.id.tenpay_keyboard_d
                        else -> 0
                    }
                    if (resId != 0) view.id = resId
                }
                val lp = FrameLayout.LayoutParams(
                    (o.optInt("w", 500)).coerceAtLeast(20),
                    (o.optInt("h", 50)).coerceAtLeast(20),
                )
                lp.leftMargin = o.optInt("l", 40)
                lp.topMargin = o.optInt("t", 100 + i * 70)
                root.addView(view, lp)
            }
        }
        setContentView(root)
        root.post { root.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) }
    }
}
