package com.qianjiassistant.app.core

enum class BillType(val code: Int, val label: String) {
    EXPENSE(0, "支出"),
    INCOME(1, "收入"),
    TRANSFER(2, "转账");

    companion object {
        fun fromCode(code: Int): BillType = entries.firstOrNull { it.code == code } ?: EXPENSE
    }
}

enum class RecordStatus(val label: String) {
    PENDING("待确认"),
    SUBMITTED("已提交"),
    IGNORED("已忽略");

    companion object {
        fun fromName(name: String): RecordStatus = entries.firstOrNull { it.name == name } ?: PENDING
    }
}

enum class CategoryMode(val label: String) {
    RULE_FIRST("规则优先，未命中选分类"),
    ALWAYS_PICKER("始终钱迹面板选分类");

    companion object {
        fun fromOrdinal(index: Int): CategoryMode = entries.getOrElse(index) { RULE_FIRST }
    }
}

data class CategoryItem(
    val id: String,
    val name: String,
    val parentName: String? = null,
    val type: BillType = BillType.EXPENSE,
    val iconKey: String = "other",
    val sourceSummary: String = "本地添加",
    val iconFileName: String? = null,
    val iconOverride: String? = null,
) {
    init {
        require(type != BillType.TRANSFER) { "分类只区分支出和收入" }
    }

    val catename: String
        get() = if (parentName.isNullOrBlank()) name else "$parentName/::/$name"

    val key: String get() = "${type.code}|${parentName.orEmpty()}|$name"
}

data class BookItem(
    val name: String,
    val isDefault: Boolean = false,
    val sourceSummary: String = "本地同步",
) {
    val key: String get() = name
}

data class AccountItem(
    val name: String,
    val typeLabel: String? = null,
    val iconKey: String = "wallet",
    val sourceSummary: String = "本地添加",
    val iconFileName: String? = null,
    val iconOverride: String? = null,
) {
    val key: String get() = name
}

data class RuleGroup(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val rules: List<RuleItem> = emptyList(),
)

data class RuleItem(
    val id: String,
    val keyword: String,
    val type: BillType = BillType.EXPENSE,
    val categoryName: String = "",
    val subCategoryName: String = "",
    val accountName: String = "",
    val bookName: String = "",
    val tags: String = "",
    val enabled: Boolean = true,
) {
    val categoryPath: String?
        get() = when {
            categoryName.isBlank() -> null
            subCategoryName.isNotBlank() -> "$categoryName/::/$subCategoryName"
            else -> categoryName
        }

    val displayCategory: String
        get() = when {
            categoryName.isBlank() -> "未指定分类（钱迹面板选择）"
            subCategoryName.isNotBlank() -> "$categoryName / $subCategoryName"
            else -> categoryName
        }
}

data class BillRecord(
    val id: String,
    val dedupKey: String,
    val source: String,
    val type: BillType = BillType.EXPENSE,
    val amountCents: Long,
    val merchant: String,
    val payMethod: String? = null,
    val remark: String,
    val orderNo: String? = null,
    val timeMillis: Long,
    val status: RecordStatus = RecordStatus.PENDING,
    val categoryPath: String? = null,
    val accountName: String = "",
    val accountName2: String? = null,
    val bookName: String = "",
    val tags: String = "",
    val useCategoryPicker: Boolean = false,
    val updatedAt: Long = timeMillis,
    val sourceChannel: String = "节点",
    val ocrConfidence: Float? = null,
    val conflictNote: String? = null,
    val couponCents: Long? = null,
)

data class AppSettings(
    val serviceEnabled: Boolean = true,
    val enableWechat: Boolean = true,
    val enableAlipay: Boolean = true,
    val directSubmit: Boolean = false,
    val keepHistory: Boolean = true,
    val collectIcons: Boolean = true,
    val defaultBook: String = "",
    val defaultAccount: String = "",
    val categoryMode: CategoryMode = CategoryMode.RULE_FIRST,
    val useQianjiCategoryPicker: Boolean = false,
    val closeSuppressSeconds: Int = 30,
    val wechatOcrFallbackEnabled: Boolean = true,
    val wechatOcrAssistButton: Boolean = true,
    val debugSaveOcrSamples: Boolean = false,
    val colorMode: Int = 0,
    val useLastAccountBook: Boolean = true,
    val autoCheckUpdate: Boolean = true,
    val enablePddOrderDetail: Boolean = false,
    val enableJdOrderDetail: Boolean = false,
    val shoppingAlwaysShowConfirm: Boolean = false,
    val enableTbOrderDetail: Boolean = false,
    val enableVipOrderDetail: Boolean = false,
    val enableWechatIncomeDetail: Boolean = false,
    val enableWechatRedPacketTransfer: Boolean = false,
    val enableWechatWalletFlow: Boolean = false,
)

data class NodeSnapshot(
    val text: String = "",
    val desc: String = "",
    val viewId: String = "",
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val isSelected: Boolean = false,
    val isChecked: Boolean = false,
    val isPassword: Boolean = false,
    val isClickable: Boolean = false,
    val isScrollable: Boolean = false,
    val isExpanded: Boolean? = null,
    val isEnabled: Boolean = true,
    val className: String = "",
    val children: List<NodeSnapshot> = emptyList(),
    val isVisibleToUser: Boolean = true,
) {
    val label: String get() = text.ifBlank { desc }.trim()

    fun flatten(): List<NodeSnapshot> {
        if (isPassword) return emptyList()
        val result = ArrayList<NodeSnapshot>()
        result.add(this)
        children.forEach { result.addAll(it.flatten()) }
        return result
    }

    fun allTexts(): List<String> = flatten().map { it.label }.filter { it.isNotEmpty() }
}

data class ParsedPayment(
    val source: String,
    val packageName: String,
    val type: BillType,
    val amountCents: Long,
    val merchant: String,
    val payMethod: String?,
    val remark: String,
    val orderNo: String?,
    val timeMillis: Long,
    val hasExplicitTime: Boolean,
    val couponCents: Long? = null,
    val accountName2: String? = null,
)
