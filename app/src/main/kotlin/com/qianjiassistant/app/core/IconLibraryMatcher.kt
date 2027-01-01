package com.qianjiassistant.app.core

import java.util.Locale

data class IconIndexEntry(
    val group: String,
    val name: String,
    val imageFile: String,
    val name2: String = "",
    val name3: String = "",
    val type: String = "",
)

object IconLibraryMatcher {

    data class AliasTarget(
        val group: String,
        val name: String,
        val fallbackFile: String,
    )

    private val ALIAS_LIST: List<Pair<String, AliasTarget>> = listOf(
        "公交地铁" to AliasTarget("交通", "公交", "ic_cate2_gongjiao.png"),
        "美妆" to AliasTarget("护肤", "护肤", "cateic_meizhuang.png"),
        "电器数码" to AliasTarget("购物", "电器", "ic_cate2_dianqi.png"),
        "数码家电" to AliasTarget("购物", "电器", "ic_cate2_dianqi.png"),
        "游戏&玩具" to AliasTarget("娱乐", "游戏", "ic_cate2_youxi.png"),
        "游戏玩具" to AliasTarget("娱乐", "游戏", "ic_cate2_youxi.png"),
        "模型" to AliasTarget("购物", "手办", "cateic_shouban.png"),
        "护肤美妆" to AliasTarget("护肤", "美容", "cateic_meirong.png"),
        "话费网费" to AliasTarget("日常", "话费", "cateic_dianhua__216f1037.png"),
        "快递费" to AliasTarget("日常", "快递", "ic_cate2_kuaidi__3c0072e3.png"),
        "装修" to AliasTarget("装修", "装饰物品", "cateic3_zhuangshi.png"),
        "医疗类" to AliasTarget("医疗", "医疗", "cateic_yiliao.png"),
        "补贴" to AliasTarget("公司", "政策补贴", "ic_cate3_butie.png"),
        "报销" to AliasTarget("其它", "发票", "cate_fapiao.png"),
        "股票基金" to AliasTarget("理财", "股票", "cateic_gupiao.png"),
        "退款" to AliasTarget("收入", "二手置换", "cateic_zhihuan.png"),
        "其他还款" to AliasTarget("理财", "信用卡年费", "cate_nianfei.png"),
        "兼职" to AliasTarget("收入", "外快", "cateic_waikuai.png"),
        "理财" to AliasTarget("理财", "理财产品", "cateic_licai.png"),
        "理财支出" to AliasTarget("理财", "理财产品", "cateic_licai.png"),
        "餐饮" to AliasTarget("餐饮", "餐饮", "cateic_yinshi.png"),
        "买菜" to AliasTarget("餐饮", "菜市场", "cate_caishichang.png"),
    )

    private val ALIAS_MAP: Map<String, AliasTarget> = ALIAS_LIST.associate { (k, v) -> normalizeName(k) to v }

    fun normalizeName(raw: String): String {
        val lower = raw.trim().lowercase(Locale.ROOT)
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            when (ch) {
                '＆' -> Unit
                ' ', '\t', '\n', '\r', '&', '·', '•', ',', '，', '、', '-', '_', '—', '/', '／', '\\',
                '(', ')', '（', '）', '[', ']', '【', '】', '+', '＋' -> Unit
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun resolveAlias(target: AliasTarget, entries: List<IconIndexEntry>): List<String> {
        val hit = entries.firstOrNull { it.group == target.group && it.name == target.name }
            ?: entries.firstOrNull {
                normalizeName(it.group) == normalizeName(target.group) && normalizeName(it.name) == normalizeName(target.name)
            }
        return listOfNotNull(hit?.imageFile, target.fallbackFile).distinct()
    }

    private fun directCategoryCandidates(category: CategoryItem, entries: List<IconIndexEntry>): List<String> {
        val out = LinkedHashSet<String>()
        val pGroup = category.parentName?.trim().orEmpty()
        val targetName = category.name.trim()

        if (pGroup.isNotEmpty()) {
            entries.firstOrNull { it.group == pGroup && it.name == targetName }?.let { out.add(it.imageFile) }
            if (out.isEmpty()) {
                entries.firstOrNull {
                    normalizeName(it.group) == normalizeName(pGroup) && normalizeName(it.name) == normalizeName(targetName)
                }?.let { out.add(it.imageFile) }
            }
        } else {
            val exactRoot = entries.filter { it.name == targetName }
            if (exactRoot.isNotEmpty() && exactRoot.map { it.group }.distinct().size == 1) {
                out.add(exactRoot.first().imageFile)
            } else if (exactRoot.isNotEmpty()) {
                exactRoot.firstOrNull { it.group == targetName }?.let { out.add(it.imageFile) }
                    ?: out.add(exactRoot.first().imageFile)
            }
        }

        val alias = ALIAS_MAP[normalizeName(targetName)]
        if (alias != null) {
            for (f in resolveAlias(alias, entries)) out.add(f)
        }

        val normTarget = normalizeName(targetName)
        if (normTarget.isNotEmpty()) {
            val normMatches = entries.filter { normalizeName(it.name) == normTarget && it.imageFile !in out }
            val groupMatch = if (pGroup.isNotEmpty()) {
                normMatches.firstOrNull { it.group == pGroup }
                    ?: normMatches.firstOrNull { normalizeName(it.group) == normalizeName(pGroup) }
            } else {
                normMatches.firstOrNull { it.group == targetName }
            }
            when {
                groupMatch != null -> out.add(groupMatch.imageFile)
                normMatches.isNotEmpty() && normMatches.map { it.group }.distinct().size == 1 -> out.add(normMatches.first().imageFile)
            }
        }
        return out.toList()
    }

    fun categoryIconCandidates(category: CategoryItem, entries: List<IconIndexEntry>): List<String> {
        val out = LinkedHashSet<String>(directCategoryCandidates(category, entries))
        val parent = category.parentName?.trim().orEmpty()
        if (parent.isNotEmpty()) {
            val parentItem = CategoryItem(id = "", name = parent, parentName = null, type = category.type)
            for (f in directCategoryCandidates(parentItem, entries)) out.add(f)
        }
        return out.toList()
    }

    fun categoryIcon(category: CategoryItem, entries: List<IconIndexEntry>): String? =
        categoryIconCandidates(category, entries).firstOrNull()

    private val traditionalBankChars = mapOf(
        '銀' to '银', '國' to '国', '業' to '业', '設' to '设', '農' to '农', '匯' to '汇', '豐' to '丰',
        '華' to '华', '發' to '发', '興' to '兴', '廈' to '厦', '門' to '门', '東' to '东', '漢' to '汉',
        '廣' to '广', '寧' to '宁', '滬' to '沪', '濱' to '滨', '蘇' to '苏', '贛' to '赣', '閩' to '闽',
        '粵' to '粤', '灣' to '湾', '龍' to '龙', '陸' to '陆', '聯' to '联', '儲' to '储', '開' to '开',
        '創' to '创', '資' to '资', '證' to '证', '齊' to '齐', '滙' to '汇', '鐵' to '铁',
    )

    private val bankShortAliases = listOf(
        "邮储" to "邮政储蓄",
        "招行" to "招商",
        "工行" to "工商",
        "建行" to "建设",
        "农行" to "农业",
        "中行" to "中国",
        "交行" to "交通",
    )

    private val genericBankAliasTokens = setOf(
        "bank", "banking", "china", "chinese", "asia", "asian", "corp", "corporation",
        "card", "cards", "credit", "union", "limited", "ltd", "group", "holdings",
        "financial", "finance", "company", "inc",
    )

    private val bracketGroupRegex = Regex("""[(（\[【][^)）\]】]*[)）\]】]""")

    private fun isAsciiBankKey(key: String): Boolean = key.all { it.code < 128 }

    private fun isUsefulBankKey(key: String): Boolean =
        key.length >= (if (isAsciiBankKey(key)) 3 else 2)

    private fun normalizeBankQuery(raw: String): String {
        val withoutBrackets = bracketGroupRegex.replace(raw.lowercase(Locale.ROOT), "")
        val sb = StringBuilder(withoutBrackets.length)
        for (ch in withoutBrackets) {
            val mapped = traditionalBankChars[ch] ?: ch
            if (mapped.isLetterOrDigit()) sb.append(mapped)
        }
        var result = sb.toString()
        for ((short, full) in bankShortAliases) {
            if (result.contains(short)) result = result.replace(short, full)
        }
        return result
    }

    private data class BankCandidate(
        val entry: IconIndexEntry,
        val fullKeys: List<String>,
        val stemKeys: List<String>,
    )

    private fun buildBankCandidates(bankEntries: List<IconIndexEntry>): List<BankCandidate> =
        bankEntries.mapNotNull { e ->
            if (e.group != "银行" || e.type.equals("coin", ignoreCase = true) || e.imageFile.isBlank()) return@mapNotNull null
            val full = LinkedHashSet<String>()
            val stems = LinkedHashSet<String>()
            for (raw in listOf(e.name, e.name2, e.name3)) {
                val key = normalizeBankQuery(raw)
                if (!isUsefulBankKey(key)) continue
                full.add(key)
                if (key.endsWith("银行")) {
                    val stem = key.removeSuffix("银行")
                    if (isUsefulBankKey(stem)) stems.add(stem)
                }
            }
            for (raw in listOf(e.name2, e.name3)) {
                for (part in raw.lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+"))) {
                    if (part.length >= 4 && part !in genericBankAliasTokens) full.add(part)
                }
            }
            if (full.isEmpty()) null else BankCandidate(e, full.toList(), stems.toList())
        }

    fun matchBankIcon(queryName: String, bankEntries: List<IconIndexEntry>): String? {
        val q = normalizeBankQuery(queryName)
        if (q.length < 2) return null
        val candidates = buildBankCandidates(bankEntries)
        var bestFile: String? = null
        var bestScore = 0
        for (c in candidates) {
            var score = 0
            for (k in c.fullKeys) {
                if (k == q) {
                    score = maxOf(score, 1_000_000 + k.length * 100)
                } else if (q.contains(k)) {
                    score = maxOf(score, 100_000 + k.length * 100)
                }
            }
            for (s in c.stemKeys) {
                when {
                    s == q -> score = maxOf(score, 500_000 + s.length * 100)
                    q.contains(s) && (q.contains('卡') || q.contains('银')) -> {
                        score = maxOf(score, 10_000 + s.length * 100)
                    }
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestFile = c.entry.imageFile
            }
        }
        return bestFile
    }

    fun accountIcon(
        account: AccountItem,
        entries: List<IconIndexEntry>,
        bankEntries: List<IconIndexEntry> = emptyList(),
    ): String? {
        if (bankEntries.isNotEmpty()) {
            val bankHit = matchBankIcon(account.name, bankEntries)
                ?: account.typeLabel?.takeIf { it.isNotBlank() }?.let { matchBankIcon(it, bankEntries) }
            if (bankHit != null) return bankHit
        }
        val names = listOf(account.name, account.typeLabel.orEmpty())
        names.forEach { name ->
            val exact = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
            if (exact != null) return exact.imageFile
        }
        val name = account.name
        val aliases = listOf(
            "零钱通" to "asset_icon_lqt.png",
            "余额宝" to "asset_icon_yeb.png",
            "微信" to "asset_icon_weixin.png",
            "支付宝" to "asset_icon_alipay2.png",
            "现金" to "asset_icon_cash.png",
            "信用" to "asset_icon_credit.png",
            "储蓄" to "asset_icon_card.png",
            "工资卡" to "asset_icon_card.png",
            "借记" to "asset_icon_card.png",
            "花呗" to "asset_icon_huabei.png",
            "京东" to "asset_icon_jd2.png",
            "QQ" to "asset_icon_qq.png",
            "基金" to "asset_icon_jijin.png",
            "股票" to "asset_icon_gupiao.png",
            "公积金" to "asset_icon_gongjijin2.png",
        )
        return aliases.firstOrNull { name.contains(it.first, ignoreCase = true) }?.second
    }
}
