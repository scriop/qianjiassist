package com.qianjiassistant.app.debug

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import com.qianjiassistant.app.service.SimGate
import org.json.JSONObject
import java.io.File

class ShoppingSimActivity : ComponentActivity() {
    private var pkg: String = "com.xunmeng.pinduoduo"
    private var sampleId: String = "jd_pos_single"
    private var nodeMode: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        readExtras(intent)
        renderCurrent()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readExtras(intent)
        renderCurrent()
    }

    private fun readExtras(intent: Intent?) {
        sampleId = intent?.getStringExtra("sample_id") ?: "jd_pos_single"
        nodeMode = intent?.getBooleanExtra("node_mode", true) ?: true
        val explicitPkg = intent?.getStringExtra("pkg")
        if (!explicitPkg.isNullOrBlank()) {
            pkg = explicitPkg
        } else {
            pkg = when {
                sampleId.startsWith("jd") -> "com.jingdong.app.mall"
                sampleId.startsWith("tb") -> "com.taobao.taobao"
                sampleId.startsWith("vip") -> "com.achievo.vipshop"
                else -> "com.xunmeng.pinduoduo"
            }
        }
    }

    private fun renderCurrent() {
        SimGate.virtualPackage = pkg
        val simDir = File(getExternalFilesDir("sim") ?: filesDir, "").apply { mkdirs() }
        if (!nodeMode) {
            val imageFile = File(simDir, "$sampleId.jpg")
            val root = FrameLayout(this).apply {
                setBackgroundColor(Color.WHITE)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                contentDescription = null
            }
            val imageView = ImageView(this).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                contentDescription = null
                scaleType = ImageView.ScaleType.FIT_CENTER
                if (imageFile.exists()) setImageBitmap(BitmapFactory.decodeFile(imageFile.absolutePath))
            }
            root.addView(imageView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.START))
            setContentView(root)
            return
        }

        val jsonFile = File(simDir, "${sampleId}_nodes.json")
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.WHITE)
        }
        if (jsonFile.exists()) {
            val json = JSONObject(jsonFile.readText(Charsets.UTF_8))
            val sampleW = json.optInt("width", 1280).coerceAtLeast(1)
            val metrics = resources.displayMetrics
            val screenW = metrics.widthPixels.coerceAtLeast(sampleW)
            val scale = screenW.toFloat() / sampleW.toFloat()
            val nodes = json.getJSONArray("nodes")
            for (i in 0 until nodes.length()) {
                val n = nodes.getJSONObject(i)
                val text = n.optString("text", "")
                if (text.isBlank()) continue
                val left = n.optInt("left") * scale
                val top = n.optInt("top") * scale
                val boxH = (n.optInt("bottom") - n.optInt("top")).coerceAtLeast(20) * scale
                val tv = TextView(this).apply {
                    this.text = text
                    setTextColor(Color.BLACK)
                    includeFontPadding = false
                    setSingleLine(true)
                    setPadding(0, 0, 0, 0)
                    val textPx = (boxH * 0.86f).coerceIn(16f, 90f)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, textPx)
                    gravity = Gravity.TOP or Gravity.START
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                }
                root.addView(tv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = left.toInt()
                    topMargin = top.toInt()
                })
            }
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        SimGate.virtualPackage = pkg
    }

    override fun onDestroy() {
        SimGate.virtualPackage = null
        super.onDestroy()
    }
}
