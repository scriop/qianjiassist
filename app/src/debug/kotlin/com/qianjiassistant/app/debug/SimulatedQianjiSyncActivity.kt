package com.qianjiassistant.app.debug

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.qianjiassistant.app.service.SimGate
import org.json.JSONObject
import java.io.File
import java.util.LinkedHashMap

@SuppressLint("SetTextI18n")
class SimulatedQianjiSyncActivity : ComponentActivity() {
    private lateinit var headerTitle: TextView
    private lateinit var expenseTab: Button
    private lateinit var incomeTab: Button
    private lateinit var assetsBtn: Button
    private lateinit var contentFrame: FrameLayout

    private var inAccountsPage = false
    private var inMinePage = false
    private var isIncome = false
    private val expandedExpense = mutableSetOf("交通")
    private val expandedIncome = mutableSetOf<String>()

    private val expenseData = LinkedHashMap<String, List<String>>().apply {
        put("餐饮", listOf("三餐", "零食", "饮料"))
        put("交通", listOf("公交地铁", "打车"))
        put("购物", listOf("日用百货", "数码家电"))
        put("娱乐", listOf("电影演出", "游戏充值"))
        put("住房", listOf("房租支出", "物业费"))
        put("医疗", listOf("门诊药品", "体检保健"))
        put("学习", listOf("书籍资料", "培训课程"))
        put("旅行", listOf("机票车票", "酒店住宿"))
        put("人情", listOf("红包礼金", "礼物聚餐"))
        put("运动", listOf("健身卡", "球类场地"))
        put("宠物", listOf("宠物口粮", "宠物用品"))
        put("美容", listOf("美发造型", "护肤用品"))
        put("通讯", listOf("手机话费", "流量套餐"))
        put("其他支出", listOf("日常杂项", "临时开销"))
    }

    private val incomeData = LinkedHashMap<String, List<String>>().apply {
        put("工资收入", listOf("基本工资", "年终奖金"))
        put("兼职收入", listOf("稿费", "外快"))
        put("理财收益", listOf("利息", "基金分红"))
        put("投资收益", listOf("股票收益", "房租收入"))
        put("报销回款", listOf("差旅报销", "办公报销"))
        put("红包收入", listOf("节日红包", "群红包"))
        put("转账收入", listOf("亲友转账", "还款收入"))
        put("退款收入", listOf("购物退款", "押金退还"))
        put("公积金", listOf("公积金提取", "公积金利息"))
        put("补贴收入", listOf("住房补贴", "餐补交通补"))
        put("二手闲置", listOf("闲置卖出", "回收变现"))
        put("其他收入", listOf("其他进账", "奖励金"))
    }

    private val accountsData = LinkedHashMap<String, List<Pair<String, String>>>().apply {
        put("储蓄卡", listOf(
            "招商储蓄卡测试" to "储蓄卡", "工商储蓄卡测试" to "储蓄卡", "建设储蓄卡测试" to "储蓄卡",
            "中国储蓄卡测试" to "储蓄卡", "交通储蓄卡测试" to "储蓄卡", "邮储储蓄卡测试" to "储蓄卡",
        ))
        put("电子钱包", listOf(
            "微信零钱测试" to "电子钱包", "支付宝余额测试" to "电子钱包", "余额宝测试" to "电子钱包",
            "零钱通测试" to "电子钱包", "云闪付钱包测试" to "电子钱包",
        ))
        put("信用卡", listOf(
            "招商信用卡测试" to "信用卡", "浦发信用卡测试" to "信用卡", "广发信用卡测试" to "信用卡", "中信信用卡测试" to "信用卡",
        ))
    }

    private val forbiddenClicks = intArrayOf(0)
    private val clickedLabels = LinkedHashMap<String, Int>()
    private val colorPalette = intArrayOf(
        0xFF4CAF50.toInt(), 0xFF2196F3.toInt(), 0xFFFF9800.toInt(), 0xFFE91E63.toInt(),
        0xFF9C27B0.toInt(), 0xFF00BCD4.toInt(), 0xFF3F51B5.toInt(), 0xFF795548.toInt(),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        SimGate.qianjiSimActive = true

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(0, dp(40), 0, dp(12))
        }

        headerTitle = TextView(this).apply {
            text = "分类管理"
            textSize = 20f
            setTextColor(Color.BLACK)
            setPadding(dp(16), dp(6), dp(8), dp(4))
        }

        expenseTab = Button(this).apply {
            text = "支出"
            isAllCaps = false
            isSelected = true
            setOnClickListener { switchTab(income = false) }
        }
        incomeTab = Button(this).apply {
            text = "收入"
            isAllCaps = false
            isSelected = false
            setOnClickListener { switchTab(income = true) }
        }
        assetsBtn = Button(this).apply {
            text = "资产管理"
            isAllCaps = false
            setOnClickListener {
                incrementClick("资产管理")
                inAccountsPage = true
                inMinePage = false
                rebuildContent()
            }
        }

        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(headerTitle, LinearLayout.LayoutParams(0, dp(56), 1f).apply { weight = 1f })
            addView(expenseTab, LinearLayout.LayoutParams(dp(76), dp(50)))
            addView(incomeTab, LinearLayout.LayoutParams(dp(76), dp(50)))
            addView(assetsBtn, LinearLayout.LayoutParams(dp(112), dp(50)))
        }
        root.addView(tabRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        contentFrame = FrameLayout(this)
        root.addView(contentFrame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        for (name in listOf("添加", "删除", "编辑", "保存")) {
            val b = Button(this).apply {
                text = name
                isAllCaps = false
                setOnClickListener {
                    forbiddenClicks[0]++
                    incrementClick(name)
                    writeCounters()
                }
            }
            bottomBar.addView(b, LinearLayout.LayoutParams(0, dp(50), 1f))
        }
        root.addView(bottomBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (inAccountsPage) {
                    inAccountsPage = false
                    inMinePage = false
                    rebuildContent()
                } else if (!inMinePage) {
                    inMinePage = true
                    rebuildContent()
                }
            }
        })
        rebuildContent()
        writeCounters()
    }

    private fun switchTab(income: Boolean) {
        incrementClick(if (income) "收入" else "支出")
        inAccountsPage = false
        inMinePage = false
        isIncome = income
        expenseTab.isSelected = !income
        incomeTab.isSelected = income
        headerTitle.text = if (income) "分类管理" else "分类管理"
        rebuildContent()
    }

    private fun incrementClick(label: String) {
        clickedLabels[label] = (clickedLabels[label] ?: 0) + 1
        writeCounters()
    }

    private fun rebuildContent() {
        contentFrame.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (inMinePage) {
            headerTitle.text = "我的"
            assetsBtn.isSelected = false
            expenseTab.isSelected = false
            incomeTab.isSelected = false
            col.setPadding(dp(24), dp(80), dp(24), 0)
            val bCat = Button(this).apply {
                text = "分类管理"
                isAllCaps = false
                setOnClickListener {
                    incrementClick("分类管理")
                    inMinePage = false
                    inAccountsPage = false
                    rebuildContent()
                }
            }
            val bAcc = Button(this).apply {
                text = "资产管理"
                isAllCaps = false
                setOnClickListener {
                    incrementClick("资产管理")
                    inMinePage = false
                    inAccountsPage = true
                    rebuildContent()
                }
            }
            col.addView(bCat, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(54)).apply { bottomMargin = dp(12) })
            col.addView(bAcc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(54)))
        } else if (inAccountsPage) {
            headerTitle.text = "资产管理"
            assetsBtn.isSelected = true
            for ((group, items) in accountsData.entries) {
                col.addView(makeGroupLabel(group))
                for ((name, typeLabel) in items) {
                    col.addView(makeAccountRow(name, typeLabel))
                }
            }
        } else {
            headerTitle.text = "分类管理"
            assetsBtn.isSelected = false
            expenseTab.isSelected = !isIncome
            incomeTab.isSelected = isIncome
            val data = if (isIncome) incomeData else expenseData
            val expanded = if (isIncome) expandedIncome else expandedExpense
            var idx = 0
            for ((parent, kids) in data.entries) {
                val isOpen = parent in expanded
                col.addView(makeParentRow(parent, isOpen, idx))
                idx++
                if (isOpen) {
                    for (kid in kids) col.addView(makeChildRow(kid))
                }
            }
        }
        val sv = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(col)
        }
        contentFrame.addView(sv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private fun makeGroupLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        setTextColor(Color.DKGRAY)
        setPadding(dp(24), dp(12), dp(12), dp(6))
        isClickable = false
    }

    private fun makeParentRow(label: String, open: Boolean, colorIdx: Int): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.isClickable = true
        row.isFocusable = true
        row.gravity = android.view.Gravity.CENTER_VERTICAL
        row.setBackgroundColor(if (colorIdx % 2 == 0) Color.rgb(245, 246, 248) else Color.WHITE)
        row.setPadding(dp(24), 0, dp(16), 0)

        val icon = makeIconSquare(colorPalette[colorIdx % colorPalette.size], 22)
        val tv = TextView(this).apply {
            text = label
            textSize = 16f
            setTextColor(Color.BLACK)
            setPadding(dp(14), 0, 0, 0)
        }
        val arrow = TextView(this).apply {
            text = if (open) "▲" else "▼"
            textSize = 12f
            setTextColor(Color.GRAY)
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
        row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(arrow)
        row.setOnClickListener {
            incrementClick(label)
            val target = if (isIncome) expandedIncome else expandedExpense
            if (label in target) target.remove(label) else target.add(label)
            rebuildContent()
        }
        row.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                val act = if (open) AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE else AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND
                info.addAction(act)
            }
        }
        return row
    }

    private fun makeChildRow(label: String): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.isClickable = false
        row.gravity = android.view.Gravity.CENTER_VERTICAL
        row.setBackgroundColor(Color.rgb(250, 250, 252))
        row.setPadding(dp(48), 0, dp(16), 0)
        val icon = makeIconSquare(0xFF90A4AE.toInt(), 18)
        val tv = TextView(this).apply {
            text = label
            textSize = 15f
            setTextColor(Color.rgb(50, 50, 50))
            setPadding(dp(14), 0, 0, 0)
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(18), dp(18)))
        row.addView(tv)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(54))
        lp.bottomMargin = 2
        row.layoutParams = lp
        return row
    }

    private fun makeAccountRow(name: String, typeLabel: String): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.isClickable = false
        row.gravity = android.view.Gravity.CENTER_VERTICAL
        row.setPadding(dp(24), 0, dp(16), 0)
        val icon = makeIconSquare(0xFF607D8B.toInt(), 20)
        val tv = TextView(this).apply {
            text = name
            textSize = 16f
            setTextColor(Color.BLACK)
            setPadding(dp(14), 0, 0, 0)
        }
        val sub = TextView(this).apply {
            text = typeLabel
            textSize = 12f
            setTextColor(Color.GRAY)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(20), dp(20)))
        row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(sub)
        row.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(58)).apply { bottomMargin = 4 }
        return row
    }

    private fun makeIconSquare(color: Int, sizeDp: Int): ImageView = ImageView(this).apply {
        setBackgroundColor(color)
        contentDescription = null
        isClickable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        minimumWidth = dp(sizeDp)
        minimumHeight = dp(sizeDp)
    }

    private fun writeCounters() {
        try {
            val obj = JSONObject()
                .put("forbiddenClicks", forbiddenClicks[0])
                .put("clickedLabels", JSONObject(clickedLabels.mapValues { it.value }))
                .put("expandedExpense", org.json.JSONArray(expandedExpense.toList()))
            File(filesDir, "debug_qianji_sim_counters.json").writeText(obj.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onResume() {
        super.onResume()
        SimGate.qianjiSimActive = true
    }

    override fun onPause() {
        SimGate.qianjiSimActive = false
        super.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}
