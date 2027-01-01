package com.qianjiassistant.app.core.rules

import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import org.json.JSONArray
import org.json.JSONObject

data class MerchantCategorySample(
    val merchant: String,
    val count: Int,
    val topCategoryPath: String,
    val billTypeLabel: String,
)

private val JUNK_MERCHANTS = setOf("未提取到商户", "二维码收款", "tradeDesc")

fun buildMerchantSamples(records: List<BillRecord>, limit: Int = 80): List<MerchantCategorySample> {
    if (limit <= 0 || records.isEmpty()) return emptyList()
    val buckets = LinkedHashMap<Pair<String, String>, MutableMap<String, Int>>()
    for (r in records) {
        val typeLabel = when (r.type) {
            BillType.EXPENSE -> "支出"
            BillType.INCOME -> "收入"
            BillType.TRANSFER -> continue
        }
        val m = r.merchant.trim()
        if (m.length < 2 || m.length > 30 || m in JUNK_MERCHANTS || m.all { it.isDigit() }) continue
        val path = r.categoryPath?.replace("/::/", " / ")?.trim()?.takeIf { it.isNotBlank() } ?: "未指定"
        val pathCounts = buckets.getOrPut(typeLabel to m) { LinkedHashMap() }
        pathCounts[path] = (pathCounts[path] ?: 0) + 1
    }
    return buckets.mapNotNull { (key, paths) ->
        val total = paths.values.sum()
        val topPath = paths.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first().key
        MerchantCategorySample(key.second, total, topPath, key.first)
    }.sortedWith(compareByDescending<MerchantCategorySample> { it.count }.thenBy { it.merchant }.thenBy { it.billTypeLabel })
        .take(limit)
}

private fun buildCategoryTreeText(categories: List<CategoryItem>): String {
    fun rootsOf(type: BillType) = categories.filter { it.type == type && it.parentName.isNullOrBlank() }.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()
    fun lineFor(rootName: String, type: BillType): String {
        val subs = categories.filter { it.type == type && it.parentName == rootName }.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()
        return if (subs.isEmpty()) "- $rootName" else "- $rootName（二级：" + subs.joinToString("、") + "）"
    }
    val expenseRoots = rootsOf(BillType.EXPENSE)
    val incomeRoots = rootsOf(BillType.INCOME)
    return buildString {
        appendLine("支出分类：")
        if (expenseRoots.isEmpty()) appendLine("- （暂无本地支出分类）") else expenseRoots.forEach { appendLine(lineFor(it, BillType.EXPENSE)) }
        appendLine("收入分类：")
        if (incomeRoots.isEmpty()) append("- （暂无本地收入分类）") else incomeRoots.forEach { appendLine(lineFor(it, BillType.INCOME)) }
    }.trimEnd()
}

internal fun buildExampleJson(categories: List<CategoryItem>): String {
    data class Picked(val root: String, val sub1: String, val sub2: String)
    fun pick(rootName: String): Picked {
        val subs = categories.filter { it.parentName == rootName && it.type == BillType.EXPENSE }.map { it.name }.distinct()
        return Picked(rootName, subs.getOrElse(0) { "" }, subs.getOrElse(1) { "" })
    }
    val expenseRoots = categories.filter { it.type == BillType.EXPENSE && it.parentName.isNullOrBlank() }.map { it.name }.distinct()
    val rootAName = when {
        "餐饮" in expenseRoots -> "餐饮"
        expenseRoots.isNotEmpty() -> expenseRoots.first()
        else -> "餐饮"
    }
    val rootBName = when {
        "交通" in expenseRoots && "交通" != rootAName -> "交通"
        expenseRoots.firstOrNull { it != rootAName } != null -> expenseRoots.first { it != rootAName }
        "交通" != rootAName -> "交通"
        else -> rootAName
    }
    val a = pick(rootAName)
    val b = pick(rootBName)

    fun rule(keyword: String, category: String, sub: String): JSONObject {
        val o = JSONObject().put("keyword", keyword).put("type", "expense").put("category", category)
        if (sub.isNotBlank()) o.put("subCategory", sub)
        return o.put("enabled", true)
    }
    val groupA = JSONObject()
        .put("name", "示例规则组A")
        .put("enabled", true)
        .put("rules", JSONArray().put(rule("示例咖啡", a.root, a.sub1)).put(rule("示例早餐", a.root, a.sub2)))
    val groupB = JSONObject()
        .put("name", "示例规则组B")
        .put("enabled", true)
        .put("rules", JSONArray().put(rule("示例出行", b.root, b.sub1)))
    return JSONObject().put("schemaVersion", 1).put("groups", JSONArray().put(groupA).put(groupB)).toString(2)
}

private val FENCE_REGEX = Regex("```(?:json|JSON)?\\s*([\\s\\S]*?)\\s*```")

fun extractJsonPayload(raw: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return ""
    if (!t.contains("```")) return t
    val match = FENCE_REGEX.find(t)
    if (match != null) return match.groupValues[1].trim()
    return t.replaceFirst(Regex("^```(?:json|JSON)?\\s*"), "").trim()
}

fun buildPrompt(
    categories: List<CategoryItem>,
    samples: List<MerchantCategorySample> = emptyList(),
    expectBillFile: Boolean = true,
): String {
    val tree = buildCategoryTreeText(categories)
    val example = buildExampleJson(categories)
    if (expectBillFile) {
        return """
你是一个记账分类规则生成助手。我会随本提示词一起上传一份我从「钱迹」导出的历史账单文件（可能是 .txt / .json 或 .csv / Excel）。请读取并分析我的账单文件，结合下面提供的「我的钱迹分类」体系，生成一份「钱迹自动记账助手」可直接导入的商户关键词规则 JSON 整包。

【前置确认（重要）】
- 如果你在当前对话里还没有收到我上传的账单文件，请先提醒我上传文件，不要凭空编造我的消费习惯或声称你已分析账单。收到文件并完成分析后再输出最终 JSON。

【钱迹导出文件格式与字段说明】
1. 若是 .txt / .json（内容为 UTF-8 JSON 数组），每个元素是一条账单（导出文件名常见为 QianJi_日常账本_日期.txt，扩展名虽是 .txt 但内容是 JSON）：
   - "type"：中文收支类型，如 "支出"、"报销"、"退款"、"收入"、"报销记录"、"转账"、"还款" 等；
   - "category"：末级分类名称（例如 "打车"、"三餐"），注意它可能是二级分类，不是一级分类；
   - "remark"：备注/商户说明文本（钱迹导出 JSON 没有独立商户字段，品牌与商户关键词主要从 remark 提取，如 "滴滴出行"、"瑞幸咖啡(某店)"）；
   - 其它字段（money、date、asset、key、sourceid、hasbx 等）与关键词无关，忽略。
2. 若是 .csv / Excel：按表头列名（类型、分类、二级分类、备注/商品说明等）对应识别上述含义。

【统计学习方法与清洗规则（必须严格执行）】
1. 只学习普通收支：type 为 "支出" 或 "报销" 的记录计入 expense；type 为 "收入" 的记录计入 income。坚决忽略 "转账"、"还款"、"报销记录"、"退款" 及债务借贷类记录，避免把正常商户误判为转账或收入。
2. 末级分类反查一级：导出记录中的 category 若是末级（二级）分类名，请先在下方「我的钱迹分类」树中反查它所属的一级分类，把一级分类名填入输出 JSON 的 category，把该二级分类名填入 subCategory（若没有合适二级或该行只对应一级，则省略 subCategory）。若同一末级名挂在多个一级下（例如同名二级同时属于交通和汽车），结合 remark 语境判断；仍不确定就跳过该样本。
3. 提取核心关键词：从 remark 中提炼连续稳定出现的品牌词/商户核心词（2~15 个字符为宜），剔除日期、时间、订单号/流水号、纯数字、城市门店地址后缀、括号里的分店信息、人名、车牌、二维码字样。keyword 必须是未来支付页商户名或商品说明里也会出现的子串（引擎只做忽略大小写的包含匹配 substring contains，不支持正则、排除词、金额或账户条件）。
4. 频次与纯度过滤（防误伤核心）：按 (type, keyword 忽略大小写) 汇总所有包含该关键词的已清洗记录，统计它们最集中的分类投票：仅保留「总样本出现次数 ≥ 3 且最高频分类占比 ≥ 80%」的关键词；跨多个一级分类、占比分散或只出现 1~2 次的生僻词一律丢弃。宁可少而准，不要多而乱。
5. 排布优先级：同一规则组内按 keyword 长度从长到短排列（更具体的词在前），同组内及不同组之间都不允许重复相同的 (type, keyword 小写)。不要输出 id、正则、账户、账本、金额等字段。

【我的钱迹分类（唯一允许使用的分类名）】
$tree

【输出 JSON 格式（严格遵守）】
- 默认输出「整包多规则组」JSON，根对象形如 {"schemaVersion": 1, "groups": [ ... ]}；把规则按消费场景归纳为 4~10 个主题规则组（例如「咖啡与茶饮」「正餐与外卖」「交通出行」「商超购物」「居住与日用」「医疗健康」「娱乐与旅行」「收入与红包」等，按我的实际分类合理归纳命名），每组 15~200 条高质量规则，总量以真实数据为准（通常 300~1000 条），不要为凑数写低纯度词。
- 每个规则组结构：{"name": "主题组名（简短中文）", "enabled": true, "rules": [ ... ]}（只写必需的 name/enabled/rules，省略非必需内部字段）。
- rules 中每条只写：
  "keyword"（必填字符串）、
  "type"（必填，只能是 "expense" 或 "income"，必须与分类的收支类型一致）、
  "category"（必填，下方列出的真实一级分类名）、
  "subCategory"（可选，该一级分类下真实二级分类名，无则省略此键）、
  "enabled"（可省略或写 true）。
- 示例结构（仅示意格式，内容请按我的账单统计生成）：
$example

【输出格式铁律】
- 只输出合法 JSON 文本本身（UTF-8，中文正常显示不转义成乱码）。
- 不要用 Markdown 代码围栏包裹（不要输出三个反引号等代码块标记），不要在 JSON 前后输出解释、寒暄或统计报告。如需简要说明分析了多少条账单，请等用户追问后再补充，本次回复直接给纯 JSON。
""".trim()
    }

    val sampleLines = if (samples.isEmpty()) {
        "- （暂无可用的高频商户统计样本）"
    } else {
        samples.joinToString("\n") { "- ${it.merchant}（出现 ${it.count} 次）→ ${it.billTypeLabel} · ${it.topCategoryPath}" }
    }
    return """
你是一个记账分类规则生成助手。下面是「钱迹自动记账助手」支持的商户关键词规则格式、我的钱迹分类体系，以及我 App 内已识别账单的本地高频商户统计摘要。请根据这些样本提炼商户核心关键词，生成一份可直接导入的「钱迹自动记账助手」规则 JSON。

【匹配引擎工作方式（必须理解）】
- 引擎只做「忽略大小写的关键词包含匹配（substring contains）」：当未来支付页商户名或商品说明里包含 keyword 子串时命中该规则并给出对应分类。
- 不支持正则表达式、排除词、金额条件、账户或账本条件；不要输出这些字段。
- 同一组内关键词长度更长的规则优先匹配（更具体的品牌词在前）；避免「超市」「苹果」「火锅」这类跨行业歧义过大的短词，优先用「盒马鲜生」「Apple Store官方旗舰店」等具体品牌词。
- 仅保留多个样本中指向同一分类、纯度高的核心词；跨多个一级分类或指向不明的生僻词宁可不写。

【我的钱迹分类（唯一允许使用的分类名）】
$tree

【我的本地高频商户统计样本（无需上传账单文件）】
$sampleLines

以上是我 App 内已识别账单的 Top 高频商户及最常用分类统计，请据此提炼品牌核心词并严格按纯度原则生成规则；这些样本仅为统计摘要，拿不准的场景宁可少写。

【输出 JSON 格式（严格遵守）】
- 默认输出「单组规则」JSON，根对象形如 {"schemaVersion": 1, "name": "高频商户习惯规则", "enabled": true, "rules": [ ... ]}，方便我直接保存为一个规则组。
- rules 中每条只写：
  "keyword"（必填字符串，2~15 个字符的核心品牌/商户词，同组内不重复）、
  "type"（必填，只能是 "expense" 或 "income"，必须与分类的收支类型一致）、
  "category"（必填，上方列出的真实一级分类名）、
  "subCategory"（可选，该一级分类下真实二级分类名，无则省略此键）、
  "enabled"（可省略或写 true）。
- 不要输出 id、账户、账本、标签、金额等字段。示例结构（仅示意格式）：
$example

【输出格式铁律】
- 只输出合法 JSON 文本本身（UTF-8，中文正常显示不转义成乱码）。
- 不要用 Markdown 代码围栏包裹（不要输出三个反引号等代码块标记），不要在 JSON 前后输出解释、寒暄或统计报告。本次回复直接给纯 JSON。
""".trim()
}
