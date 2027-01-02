package com.qianjiassistant.app.debug

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.ocr.OcrBillParser
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.ocr.PaddleOcrEngine
import org.json.JSONObject
import java.io.File

@SuppressLint("SetTextI18n")
class DebugFixtureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cmd = intent?.getStringExtra("cmd") ?: ""
        if (cmd == "ocr_self_test") {
            Thread {
                val result = runOcrSelfTest()
                File(filesDir, "ocr_self_test.json").writeText(result.toString(2), Charsets.UTF_8)
                runOnUiThread { finish() }
            }.start()
            return
        }
        if (cmd == "ocr_spans") {
            Thread {
                val result = runOcrSpansDump()
                getExternalFilesDir("ocr_bench")?.let { dir ->
                    File(dir, "spans_result.json").writeText(result.toString(2), Charsets.UTF_8)
                }
                runOnUiThread { finish() }
            }.start()
            return
        }
        if (cmd == "ocr_bench") {
            Thread {
                val result = runOcrBench()
                File(filesDir, "ocr_bench_result.json").writeText(result.toString(2), Charsets.UTF_8)
                getExternalFilesDir("ocr_bench")?.let { dir ->
                    File(dir, "result.json").writeText(result.toString(2), Charsets.UTF_8)
                }
                runOnUiThread { finish() }
            }.start()
            return
        }

        val store = LocalStore.get(this)
        when (cmd) {
            "reset" -> {
                store.clearRecords(clearDedupCache = true)
                store.rules.value.toList().forEach { store.deleteRule(it.id) }
                getSharedPreferences("qianji_assistant_store", MODE_PRIVATE).edit(commit = true) {
                    remove("debug_launch_times")
                    remove("debug_trace")
                }
            }
            "restore_snapshot" -> {
                try {
                    val f = java.io.File(filesDir, "debug_restore_snapshot.json")
                    if (f.exists()) {
                        val root = org.json.JSONObject(f.readText(Charsets.UTF_8))
                        val carr = root.getJSONArray("categories")
                        val cats = ArrayList<com.qianjiassistant.app.core.CategoryItem>()
                        for (i in 0 until carr.length()) {
                            val o = carr.getJSONObject(i)
                            cats.add(
                                com.qianjiassistant.app.core.CategoryItem(
                                    id = o.optString("id", "c$i"),
                                    name = o.getString("name"),
                                    parentName = if (o.isNull("parentName")) null else o.optString("parentName").ifBlank { null },
                                    type = com.qianjiassistant.app.core.BillType.fromCode(o.optInt("type", 0)),
                                    iconKey = o.optString("iconKey", "other"),
                                    sourceSummary = o.optString("sourceSummary", ""),
                                    iconFileName = if (o.isNull("iconFileName")) null else o.optString("iconFileName"),
                                ),
                            )
                        }
                        val aarr = root.getJSONArray("accounts")
                        val accs = ArrayList<com.qianjiassistant.app.core.AccountItem>()
                        for (i in 0 until aarr.length()) {
                            val o = aarr.getJSONObject(i)
                            accs.add(
                                com.qianjiassistant.app.core.AccountItem(
                                    name = o.getString("name"),
                                    typeLabel = if (o.isNull("typeLabel")) null else o.optString("typeLabel"),
                                    iconKey = o.optString("iconKey", "wallet"),
                                    sourceSummary = o.optString("sourceSummary", ""),
                                    iconFileName = if (o.isNull("iconFileName")) null else o.optString("iconFileName"),
                                ),
                            )
                        }
                        store.replaceSyncedData(cats, accs)
                        f.delete()
                    }
                } catch (_: Exception) {
                }
            }
            "clear_records_only" -> {
                store.clearRecords(clearDedupCache = true)
            }
            "restore_starter" -> {
                store.resetCategoriesToStarter()
            }
            "enqueue_pair" -> {
                getSharedPreferences("qianji_assistant_store", MODE_PRIVATE).edit(commit = true) {
                    remove("debug_launch_times")
                    remove("debug_trace")
                    putString("debug_pair_enqueue_time", System.currentTimeMillis().toString())
                }
                val now = System.currentTimeMillis()
                com.qianjiassistant.app.data.QianjiLauncher.submitRecord(
                    applicationContext,
                    null,
                    com.qianjiassistant.app.core.BillDraft(
                        type = com.qianjiassistant.app.core.BillType.EXPENSE,
                        amountCents = 100L,
                        timeMillis = now,
                        remark = "限频测试A",
                        useCategoryPicker = true,
                        accountName = "微信",
                    ),
                    manualEntry = false,
                )
                com.qianjiassistant.app.data.QianjiLauncher.submitRecord(
                    applicationContext,
                    null,
                    com.qianjiassistant.app.core.BillDraft(
                        type = com.qianjiassistant.app.core.BillType.EXPENSE,
                        amountCents = 200L,
                        timeMillis = now,
                        remark = "限频测试B",
                        useCategoryPicker = true,
                        accountName = "微信",
                    ),
                    manualEntry = false,
                )
            }
            "seed_rule" -> {
                store.upsertRule(
                    RuleItem(
                        id = "debug-rule-" + System.currentTimeMillis(),
                        keyword = intent.getStringExtra("keyword") ?: "starbuckstest",
                        categoryName = intent.getStringExtra("cat") ?: "FoodTest",
                        subCategoryName = intent.getStringExtra("subcat") ?: "CoffeeTest",
                        accountName = intent.getStringExtra("acc") ?: "WeChatSimAcc",
                    )
                )
            }
        }
        finish()
    }

    private fun drawPage(lines: List<Triple<String, Float, Boolean>>, width: Int = 1080, height: Int = 1700): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        for ((text, y, bold) in lines) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = if (text.startsWith("¥")) 96f else 44f
                typeface = if (bold || text.startsWith("¥")) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            c.drawText(text, if (text.startsWith("¥") || text == "支付成功") 380f else 70f, y, p)
        }
        return bmp
    }

    private fun runOcrSpansDump(): JSONObject {
        val out = JSONObject()
        val dir = File(getExternalFilesDir("ocr_bench"), "images")
        val files = dir.listFiles { f -> f.extension.lowercase() in listOf("jpg", "png", "jpeg") }?.sortedBy { it.name } ?: emptyList()
        val engine = com.qianjiassistant.app.ocr.PaddleOcrEngine.get(this)
        val arr = org.json.JSONArray()
        for (f in files) {
            val bmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath) ?: continue
            val run = engine.recognize(bmp)
            val item = JSONObject().put("image", f.name).put("w", bmp.width).put("h", bmp.height).put("durationMs", run.durationMs)
            val spansArr = org.json.JSONArray()
            for (s in run.spans) {
                spansArr.put(JSONObject().put("text", s.text).put("conf", s.confidence.toDouble())
                    .put("l", s.l).put("t", s.t).put("r", s.r).put("b", s.b))
            }
            item.put("spans", spansArr)
            if (f.name.startsWith("wechat_")) {
                val ex = com.qianjiassistant.app.core.ocr.OcrBillParser.parseWeChat(run.spans, System.currentTimeMillis(), bmp.height)
                item.put("wechatParse", if (ex == null) JSONObject.NULL else JSONObject()
                    .put("amountCents", ex.amountCents).put("merchant", ex.merchant).put("payMethod", ex.payMethod ?: "")
                    .put("orderNo", ex.orderNo ?: "").put("timeMillis", ex.timeMillis ?: 0L))
            } else {
                val platform = when {
                    f.name.startsWith("tb_") -> com.qianjiassistant.app.core.shopping.ShoppingPlatform.TB
                    f.name.startsWith("vip_") -> com.qianjiassistant.app.core.shopping.ShoppingPlatform.VIP
                    else -> com.qianjiassistant.app.core.shopping.ShoppingPlatform.PDD
                }
                val nodes = run.spans.filter { it.text.isNotBlank() }.map { s ->
                    com.qianjiassistant.app.core.NodeSnapshot(text = s.text, left = s.l, top = s.t, right = s.r, bottom = s.b)
                }
                val outcome = com.qianjiassistant.app.core.shopping.OrderDetailEngine.parseNodes(platform, nodes, System.currentTimeMillis(), bmp.height)
                val pJson = when (outcome) {
                    is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Parsed -> JSONObject()
                        .put("kind", "Parsed").put("amountCents", outcome.candidate.amountCents)
                        .put("remark", outcome.candidate.remark).put("orderNo", outcome.candidate.orderNo ?: "")
                    is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Skip -> JSONObject().put("kind", "Skip").put("reason", outcome.reason)
                    is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Reject -> JSONObject().put("kind", "Reject").put("reason", outcome.reason)
                }
                item.put("shoppingParseNodes", pJson)
            }
            arr.put(item)
            bmp.recycle()
        }
        out.put("items", arr)
        return out
    }

    private fun runOcrBench(): JSONObject {
        val out = JSONObject()
        val dir = File(getExternalFilesDir("ocr_bench"), "images")
        val files = dir.listFiles { f -> f.extension.lowercase() in listOf("jpg", "png", "jpeg") }?.sortedBy { it.name } ?: emptyList()
        out.put("coldLoadMs", com.qianjiassistant.app.ocr.PaddleOcrEngine.get(this).coldLoadMs)
        val engine = com.qianjiassistant.app.ocr.PaddleOcrEngine.get(this)
        // 预热一次避免冷启动初始化混入对照耗时。
        val warmup = Bitmap.createBitmap(480, 320, Bitmap.Config.ARGB_8888)
        engine.recognize(warmup)
        warmup.recycle()

        val legacyOpt = com.qianjiassistant.app.ocr.OcrRunOptions(
            limitMinSide = 640, maxLongSide = 1024, mergeHorizontal = true, maxBoxes = 48,
            enableCls = true, decodeFullTimeSteps = true,
        )
        val tunedOpt = com.qianjiassistant.app.ocr.OcrRunOptions()

        val arr = org.json.JSONArray()
        for (f in files) {
            val fullBmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath) ?: continue
            val platform = when {
                f.name.startsWith("jd_") -> com.qianjiassistant.app.core.shopping.ShoppingPlatform.JD
                f.name.startsWith("tb_") -> com.qianjiassistant.app.core.shopping.ShoppingPlatform.TB
                f.name.startsWith("vip_") -> com.qianjiassistant.app.core.shopping.ShoppingPlatform.VIP
                else -> com.qianjiassistant.app.core.shopping.ShoppingPlatform.PDD
            }
            val item = JSONObject().put("image", f.name).put("w", fullBmp.width).put("h", fullBmp.height)
            val modeSpecs = listOf(
                "legacy" to legacyOpt,
                "t1280" to tunedOpt.copy(maxLongSide = 1280, limitMinSide = 736),
                "t1600" to tunedOpt,
                "t2240" to tunedOpt.copy(maxLongSide = 2240, limitMinSide = 960),
            )
            for ((mode, opts) in modeSpecs) {
                val topCrop = if (mode != "legacy" && fullBmp.height >= 600) minOf((fullBmp.height * 0.045f).toInt(), 170) else 0
                val input = if (topCrop > 0) Bitmap.createBitmap(fullBmp, 0, topCrop, fullBmp.width, fullBmp.height - topCrop) else fullBmp
                val runTimes = ArrayList<Long>()
                var lastRun = engine.recognize(input, opts)
                for (r in 0 until 1) {
                    val t0 = SystemClock.elapsedRealtime()
                    lastRun = engine.recognize(input, opts)
                    runTimes.add(SystemClock.elapsedRealtime() - t0)
                }
                val st = engine.lastStageTimings
                val mappedSpans = lastRun.spans.map { s -> s.copy(t = s.t + topCrop, b = s.b + topCrop) }
                val nodes = mappedSpans.filter { it.text.isNotBlank() }.map { s ->
                    com.qianjiassistant.app.core.NodeSnapshot(text = s.text, left = s.l, top = s.t, right = s.r, bottom = s.b)
                }
                val outcome = com.qianjiassistant.app.core.shopping.OrderDetailEngine.parseNodes(platform, nodes, System.currentTimeMillis(), fullBmp.height)
                val parsedJson = when (outcome) {
                    is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Parsed -> JSONObject()
                        .put("kind", "Parsed").put("amountCents", outcome.candidate.amountCents)
                        .put("remark", outcome.candidate.remark).put("orderNo", outcome.candidate.orderNo ?: "")
                    is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Skip -> JSONObject().put("kind", "Skip").put("reason", outcome.reason)
                    is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Reject -> JSONObject().put("kind", "Reject").put("reason", outcome.reason)
                }
                val spansArr = org.json.JSONArray()
                for (s in lastRun.spans) {
                    spansArr.put(JSONObject().put("text", s.text).put("conf", s.confidence.toDouble())
                        .put("l", s.l).put("t", s.t).put("r", s.r).put("b", s.b))
                }
                item.put(mode, JSONObject()
                    .put("durationMs", lastRun.durationMs)
                    .put("runsMs", runTimes.joinToString(",") { it.toString() })
                    .put("preMs", st.preMs).put("detMs", st.detMs).put("clsMs", st.clsMs).put("recMs", st.recMs)
                    .put("spanCount", lastRun.spans.size)
                    .put("parsed", parsedJson)
                    .put("spans", spansArr))
                if (input !== fullBmp) input.recycle()
            }
            fullBmp.recycle()
            arr.put(item)
        }
        out.put("items", arr)
        return out
    }

    private fun runOcrSelfTest(): JSONObject {
        val out = JSONObject()
        val now = System.currentTimeMillis()
        val pssBefore = Debug.getPss()
        val heapBefore = Debug.getNativeHeapAllocatedSize()

        val engine = PaddleOcrEngine.get(this)
        out.put("coldLoadMs", engine.coldLoadMs)
        out.put("coldLoadNativeHeapMb", engine.coldLoadNativeHeapMb.toDouble())

        val cases = listOf(
            Triple("cn_comma", "中文商户+千分位", drawPage(listOf(Triple("微信支付", 140f, false), Triple("支付成功", 300f, true), Triple("星巴克臻选咖啡", 450f, false), Triple("¥1,234.56", 620f, true), Triple("支付方式", 820f, false), Triple("支付时间", 920f, false)))),
            Triple("en_decimal", "英文商户+小数", drawPage(listOf(Triple("微信支付", 140f, false), Triple("支付成功", 300f, true), Triple("Starbucks Reserve", 450f, false), Triple("¥88.50", 620f, true), Triple("支付方式", 820f, false)))),
            Triple("low_conf_blur", "低置信度模糊", run {
                val sharp = drawPage(listOf(Triple("微信支付", 140f, false), Triple("支付成功", 300f, true), Triple("某模糊测试商店", 450f, false), Triple("¥58.20", 620f, true)), 1080, 1700)
                val small = Bitmap.createScaledBitmap(sharp, 360, 566, true)
                val blurred = Bitmap.createBitmap(1080, 1700, Bitmap.Config.ARGB_8888)
                Canvas(blurred).apply {
                    drawColor(Color.rgb(235, 235, 235))
                    drawBitmap(small, android.graphics.Rect(0, 0, 360, 566), android.graphics.Rect(180, 120, 900, 1280), Paint(Paint.FILTER_BITMAP_FLAG))
                }
                sharp.recycle()
                small.recycle()
                blurred
            }),
            Triple("chat_non_bill", "非账单聊天页", drawPage(listOf(Triple("微信", 140f, true), Triple("今天吃饭了吗", 420f, false), Triple("晚上一起去看电影吧", 560f, false), Triple("好的没问题", 700f, false)))),
        )

        val warmTimes = ArrayList<Long>()
        val results = JSONObject()
        for ((key, label, bmp) in cases) {
            val t0 = SystemClock.elapsedRealtime()
            val run = engine.recognize(bmp)
            val totalMs = SystemClock.elapsedRealtime() - t0
            if (!key.contains("blur") && !key.contains("chat")) warmTimes.add(run.durationMs)
            val parsed = OcrBillParser.parseWeChat(run.spans, now, bmp.height)
            val job = JSONObject()
                .put("label", label)
                .put("durationMs", run.durationMs)
                .put("spanCount", run.spans.size)
                .put("parsed", parsed != null)
                .put("amountCents", parsed?.amountCents)
                .put("merchant", parsed?.merchant)
                .put("confidence", (parsed?.confidence ?: 0f).toDouble())
                .put("hasConflict", parsed?.hasConflict)
                .put("merchantConfidence", (parsed?.merchantConfidence ?: 0f).toDouble())
                .put("amountConfidence", (parsed?.amountConfidence ?: 0f).toDouble())
            results.put(key, job)
            bmp.recycle()
        }
        out.put("warmRunsMs", warmTimes)
        out.put("avgWarmOcrMs", if (warmTimes.isEmpty()) 0 else warmTimes.average())
        out.put("pssBeforeMb", pssBefore / 1024.0)
        out.put("pssAfterMb", Debug.getPss() / 1024.0)
        out.put("nativeHeapBeforeMb", heapBefore / (1024.0 * 1024.0))
        out.put("nativeHeapAfterMb", Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0))
        out.put("cases", results)
        return out
    }
}
