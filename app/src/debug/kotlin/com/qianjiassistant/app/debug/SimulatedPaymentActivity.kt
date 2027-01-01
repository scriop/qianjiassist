package com.qianjiassistant.app.debug

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.qianjiassistant.app.core.TimeFormats
import com.qianjiassistant.app.service.SimGate

@SuppressLint("SetTextI18n")
class SimulatedPaymentActivity : ComponentActivity() {
    private var virtualPackage: String = "com.tencent.mm"
    private var merchant: String = "测试咖啡店"
    private var amount: String = "26.50"
    private var tick = 0
    private var timeTv: TextView? = null
    private var orderTv: TextView? = null
    private var tickTv: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readExtras(intent)
        SimGate.virtualPackage = virtualPackage

        val dp = resources.displayMetrics.density
        fun label(text: String, size: Float = 15f, bold: Boolean = false, color: Int = Color.BLACK): TextView =
            TextView(this).apply {
                this.text = text
                textSize = size
                setTextColor(color)
                if (bold) setTypeface(Typeface.DEFAULT_BOLD)
                setPadding(0, (dp * 4).toInt(), 0, 0)
            }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding((dp * 24).toInt(), (dp * 56).toInt(), (dp * 24).toInt(), (dp * 24).toInt())
        }

        root.addView(label("模拟测试页（非真实扣款）", 14f, true, Color.rgb(229, 57, 53)))

        if (virtualPackage == "com.tencent.mm") {
            root.addView(label("微信支付", 16f, true))
            root.addView(label("支付成功", 30f, true))
            root.addView(label(merchant, 20f, true))
            root.addView(label("商户名称", 13f, false, Color.GRAY))
            root.addView(label(merchant, 16f))
            root.addView(label("¥$amount", 36f, true))
            root.addView(label("支付方式", 13f, false, Color.GRAY))
            root.addView(label("零钱", 15f))
            root.addView(label("支付时间", 13f, false, Color.GRAY))
            timeTv = label(TimeFormats.format(System.currentTimeMillis()), 15f).also { root.addView(it) }
            root.addView(label("商户单号", 13f, false, Color.GRAY))
            orderTv = label("SIM" + System.currentTimeMillis(), 15f).also { root.addView(it) }
        } else {
            root.addView(label("支付宝", 16f, true))
            root.addView(label("支付成功", 30f, true))
            root.addView(label("¥$amount", 36f, true))
            root.addView(label("商品说明", 13f, false, Color.GRAY))
            root.addView(label(merchant, 16f))
            root.addView(label("付款方式", 13f, false, Color.GRAY))
            root.addView(label("余额宝", 15f))
            root.addView(label("支付时间", 13f, false, Color.GRAY))
            timeTv = label(TimeFormats.format(System.currentTimeMillis()), 15f).also { root.addView(it) }
            root.addView(label("订单号", 13f, false, Color.GRAY))
            orderTv = label("SIM" + System.currentTimeMillis(), 15f).also { root.addView(it) }
        }

        tickTv = label("刷新计数 0", 11f, false, Color.LTGRAY)
        root.addView(tickTv)

        val btnRefresh = Button(this).apply {
            text = "同笔页面刷新（去重测试）"
            setOnClickListener {
                tick++
                tickTv?.text = "刷新计数 $tick"
            }
        }
        val btnNew = Button(this).apply {
            text = "换一笔新测试单"
            setOnClickListener {
                timeTv?.text = TimeFormats.format(System.currentTimeMillis())
                orderTv?.text = "SIM" + System.currentTimeMillis()
            }
        }
        root.addView(btnRefresh, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (dp * 50).toInt()).apply { topMargin = (dp * 16).toInt() })
        root.addView(btnNew, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (dp * 50).toInt()).apply { topMargin = (dp * 8).toInt() })
        root.gravity = Gravity.START
        setContentView(root)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readExtras(intent)
        SimGate.virtualPackage = virtualPackage
        recreate()
    }

    private fun readExtras(intent: Intent?) {
        virtualPackage = intent?.getStringExtra("source_pkg") ?: "com.tencent.mm"
        merchant = intent?.getStringExtra("merchant") ?: "测试咖啡店"
        amount = intent?.getStringExtra("amount") ?: "26.50"
    }

    override fun onResume() {
        super.onResume()
        SimGate.virtualPackage = virtualPackage
    }

    override fun onPause() {
        SimGate.virtualPackage = null
        super.onPause()
    }

    override fun onDestroy() {
        SimGate.virtualPackage = null
        super.onDestroy()
    }
}
