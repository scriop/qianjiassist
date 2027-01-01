package com.qianjiassistant.app.data

import android.annotation.SuppressLint
import android.content.Context
import com.qianjiassistant.app.core.Dedup
import android.content.SharedPreferences
import androidx.core.content.edit
import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.BookItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.CategoryMode
import com.qianjiassistant.app.core.DedupTracker
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.expandDeletedCategoryKeys
import com.qianjiassistant.app.core.rules.ParsedRuleGroup
import com.qianjiassistant.app.core.rules.RuleImportResult
import com.qianjiassistant.app.core.rules.RuleImportStrategy
import com.qianjiassistant.app.core.rules.SaveRuleResult
import com.qianjiassistant.app.core.rules.activeRulesOf
import com.qianjiassistant.app.core.rules.allRulesFlatOf
import com.qianjiassistant.app.core.rules.clearGroupRulesInList
import com.qianjiassistant.app.core.rules.renameGroupInList
import com.qianjiassistant.app.core.removeRecordsByIdsInList
import com.qianjiassistant.app.core.rules.mergeImportedGroups
import com.qianjiassistant.app.core.rules.saveRuleIntoGroupList
import com.qianjiassistant.app.core.rules.upsertRuleInGroupList
import com.qianjiassistant.app.core.shouldSeedStarterCategories
import com.qianjiassistant.app.core.LibraryClearPlan
import com.qianjiassistant.app.core.parseIconOverride
import com.qianjiassistant.app.core.IconOverrideRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

@SuppressLint("ApplySharedPref")
class LocalStore private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("qianji_assistant_store", Context.MODE_PRIVATE)
    private val lock = Any()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings

    private val _categories = MutableStateFlow(loadCategories())
    val categories: StateFlow<List<CategoryItem>> = _categories

    private val _accounts = MutableStateFlow(loadAccounts())
    val accounts: StateFlow<List<AccountItem>> = _accounts

    private val _books = MutableStateFlow(loadBooks())
    val books: StateFlow<List<BookItem>> = _books

    private val _ruleGroups = MutableStateFlow(loadRuleGroupsWithMigration())
    val ruleGroups: StateFlow<List<RuleGroup>> = _ruleGroups

    private val _rules = MutableStateFlow(activeRulesOf(_ruleGroups.value))
    val rules: StateFlow<List<RuleItem>> = _rules

    private val _records = MutableStateFlow(loadRecords())
    val records: StateFlow<List<BillRecord>> = _records

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    private val dedupTracker = DedupTracker(loadDedupKeys())
    private val orderNoTracker = DedupTracker(loadOrderNos(), maxEntries = 5_000)

    fun emitMessage(text: String) {
        _messages.tryEmit(text)
    }

    fun lastBookName(): String = prefs.getString("last_book_name", "") ?: ""

    fun lastAccountName(): String = prefs.getString("last_account_name", "") ?: ""

    fun recordLastUsedAccountBook(book: String, account: String) = synchronized(lock) {
        val editor = prefs.edit()
        var changed = false
        if (book.isNotBlank()) {
            editor.putString("last_book_name", book.trim())
            changed = true
        }
        if (account.isNotBlank()) {
            editor.putString("last_account_name", account.trim())
            changed = true
        }
        if (changed) editor.apply()
    }

    private fun loadDedupKeys(): List<String> {
        val raw = prefs.getString("dedup_keys", "") ?: ""
        return if (raw.isEmpty()) emptyList() else raw.split('\u001F').filter { it.isNotEmpty() }
    }

    private fun persistDedupKeys() {
        val keys = dedupTracker.snapshot()
        prefs.edit { putString("dedup_keys", keys.joinToString("\u001F")) }
    }

    fun markDedupNew(key: String): Boolean {
        val fresh = dedupTracker.markIfNew(key)
        if (fresh) persistDedupKeys()
        return fresh
    }

    private fun loadOrderNos(): List<String> {
        val raw = prefs.getString("order_nos_dedup", "") ?: ""
        return if (raw.isEmpty()) emptyList() else raw.split('').filter { it.isNotEmpty() }
    }

    fun markOrderNoNew(orderNo: String?): Boolean {
        val clean = orderNo?.trim().orEmpty()
        if (clean.isEmpty()) return true
        val fresh = orderNoTracker.markIfNew(clean)
        if (fresh) {
            prefs.edit { putString("order_nos_dedup", orderNoTracker.snapshot().joinToString("")) }
        }
        return fresh
    }

    fun isOrderNoKnown(orderNo: String?): Boolean {
        val clean = orderNo?.trim().orEmpty()
        return clean.isNotEmpty() && orderNoTracker.snapshot().contains(clean)
    }

    fun removeDedupKeyFromCache(key: String) = synchronized(lock) {
        if (dedupTracker.remove(key)) persistDedupKeys()
    }

    fun removeOrderNoFromCache(orderNo: String?) = synchronized(lock) {
        val clean = orderNo?.trim().orEmpty()
        if (clean.isNotEmpty() && orderNoTracker.remove(clean)) {
            prefs.edit { putString("order_nos_dedup", orderNoTracker.snapshot().joinToString("\u001F")) }
        }
    }

    @Volatile
    var onLocalRecordsRemoved: (() -> Unit)? = null

    private fun loadBooks(): List<BookItem> {
        val raw = prefs.getString("books", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim()
                if (name.isEmpty()) null else BookItem(
                    name = name,
                    isDefault = o.optBoolean("isDefault", false),
                    sourceSummary = o.optString("sourceSummary", "本地同步"),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistBooks(list: List<BookItem>, commit: Boolean = false) {
        val arr = JSONArray()
        list.forEach { b ->
            arr.put(JSONObject().apply {
                put("name", b.name)
                put("isDefault", b.isDefault)
                put("sourceSummary", b.sourceSummary)
            })
        }
        prefs.edit(commit = commit) { putString("books", arr.toString()) }
    }

    fun updateSettings(update: (AppSettings) -> AppSettings) = synchronized(lock) {
        val next = update(_settings.value)
        _settings.value = next
        prefs.edit { putString("settings", SettingsJson.toJson(next).toString()) }
        if (!next.keepHistory) {
            _records.value = _records.value.filter { it.status == RecordStatus.PENDING }
            persistRecords(_records.value)
        }
    }

    private fun loadSettings(): AppSettings = SettingsJson.fromJson(prefs.getString("settings", null))

    private fun persistCategories(list: List<CategoryItem>, commit: Boolean = false) {
        prefs.edit(commit = commit) { putString("categories", LibraryJson.categoriesToJson(list)) }
    }

    private fun loadCategories(): List<CategoryItem> {
        val raw = prefs.getString("categories", null)
        if (!shouldSeedStarterCategories(raw)) {
            return LibraryJson.categoriesFromJson(raw) ?: emptyList()
        }
        val starter = defaultStarterCategories()
        persistCategories(starter)
        return starter
    }

    private fun defaultStarterCategories(): List<CategoryItem> {
        val source = "本地预置候选（未与钱迹同步）"
        fun cat(name: String, parent: String? = null, type: BillType = BillType.EXPENSE, icon: String = "other") =
            CategoryItem(UUID.randomUUID().toString(), name, parent, type, icon, source)
        return listOf(
            cat("餐饮", icon = "food"), cat("三餐", "餐饮", icon = "food"), cat("零食", "餐饮", icon = "food"), cat("饮料", "餐饮", icon = "food"),
            cat("交通", icon = "car"), cat("公交地铁", "交通", icon = "car"), cat("打车", "交通", icon = "car"),
            cat("购物", icon = "shop"), cat("日常", icon = "shop"), cat("娱乐", icon = "fun"), cat("住房", icon = "home"),
            cat("医疗", icon = "medical"), cat("学习", icon = "book"), cat("人情", icon = "gift"), cat("旅行", icon = "travel"), cat("其它", icon = "other"),
            cat("工资", type = BillType.INCOME, icon = "income"), cat("兼职", type = BillType.INCOME, icon = "income"),
            cat("理财", type = BillType.INCOME, icon = "income"), cat("其它", type = BillType.INCOME, icon = "other"),
        )
    }

    fun upsertCategory(item: CategoryItem) = synchronized(lock) {
        val list = _categories.value.toMutableList()
        val index = list.indexOfFirst { it.id == item.id || it.key == item.key }
        if (index >= 0) list[index] = item else list.add(item)
        _categories.value = list
        persistCategories(list)
    }

    fun deleteCategory(item: CategoryItem) = synchronized(lock) {
        val list = _categories.value.filterNot {
            it.id == item.id || (item.parentName == null && it.parentName == item.name && it.type == item.type)
        }
        _categories.value = list
        persistCategories(list)
    }

    private fun loadAccounts(): List<AccountItem> {
        val raw = prefs.getString("accounts", "[]") ?: "[]"
        return LibraryJson.accountsFromJson(raw)
    }

    private fun persistAccounts(list: List<AccountItem>, commit: Boolean = false) {
        prefs.edit(commit = commit) { putString("accounts", LibraryJson.accountsToJson(list)) }
    }

    fun upsertAccount(item: AccountItem) {
        synchronized(lock) {
            val cleanName = item.name.trim()
            if (cleanName.isEmpty()) return
            val list = _accounts.value.toMutableList()
            val index = list.indexOfFirst { it.name == cleanName }
            val normalized = item.copy(name = cleanName)
            if (index >= 0) list[index] = normalized else list.add(normalized)
            _accounts.value = list
            persistAccounts(list)
        }
    }

    fun deleteAccount(name: String) = synchronized(lock) {
        val list = _accounts.value.filterNot { it.name == name }
        _accounts.value = list
        persistAccounts(list)
    }

    fun replaceSyncedData(categories: List<CategoryItem>, accounts: List<AccountItem>, books: List<BookItem>? = null) = synchronized(lock) {
        _categories.value = categories
        _accounts.value = accounts
        persistCategories(categories, commit = true)
        persistAccounts(accounts, commit = true)
        if (books != null) {
            _books.value = books
            persistBooks(books, commit = true)
        }
    }

    private fun loadLegacyFlatRules(): List<RuleItem> = LibraryJson.rulesFromJson(prefs.getString("rules", "[]"))

    private fun loadRuleGroupsWithMigration(): List<RuleGroup> {
        if (prefs.contains("rule_groups")) {
            return LibraryJson.ruleGroupsFromJson(prefs.getString("rule_groups", "[]")) ?: emptyList()
        }
        val legacy = loadLegacyFlatRules().map { it.copy(enabled = true) }
        val groups = if (legacy.isNotEmpty()) {
            listOf(RuleGroup(id = UUID.randomUUID().toString(), name = "我的自定义规则", enabled = true, rules = legacy))
        } else {
            emptyList()
        }
        prefs.edit(commit = true) { putString("rule_groups", LibraryJson.ruleGroupsToJson(groups)) }
        return groups
    }

    private val rulePersistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var rulePersistJob: Job? = null
    private var pendingRulePersistSnapshot: List<RuleGroup>? = null

    @Suppress("UNUSED_PARAMETER")
    private fun persistGroupsAndPublish(groups: List<RuleGroup>, commit: Boolean = false): Boolean = synchronized(lock) {
        _ruleGroups.value = groups
        _rules.value = activeRulesOf(groups)
        pendingRulePersistSnapshot = groups
        enqueueRulePersistJobLocked()
        true
    }

    private fun enqueueRulePersistJobLocked() {
        if (rulePersistJob == null || rulePersistJob?.isActive == false) {
            rulePersistJob = rulePersistScope.launch {
                try {
                    while (true) {
                        val snapshot = synchronized(lock) {
                            val s = pendingRulePersistSnapshot
                            pendingRulePersistSnapshot = null
                            s
                        } ?: break
                        val json = LibraryJson.ruleGroupsToJson(snapshot)
                        synchronized(lock) {
                            if (pendingRulePersistSnapshot == null) {
                                prefs.edit { putString("rule_groups", json) }
                            }
                        }
                    }
                } finally {
                    synchronized(lock) {
                        rulePersistJob = null
                        if (pendingRulePersistSnapshot != null) enqueueRulePersistJobLocked()
                    }
                }
            }
        }
    }

    fun allRulesFlat(): List<RuleItem> = allRulesFlatOf(_ruleGroups.value)

    fun upsertRule(rule: RuleItem) {
        synchronized(lock) {
            val clean = rule.copy(keyword = rule.keyword.trim())
            if (clean.keyword.isEmpty()) return
            val groups = _ruleGroups.value.toMutableList()
            var foundG = -1
            var foundR = -1
            for (gi in groups.indices) {
                val ri = groups[gi].rules.indexOfFirst { it.id == clean.id }
                if (ri >= 0) {
                    foundG = gi
                    foundR = ri
                    break
                }
            }
            if (foundG >= 0) {
                val g = groups[foundG]
                val nextRules = g.rules.toMutableList().apply { set(foundR, clean) }
                    .distinctBy { it.type to it.keyword.trim().lowercase() }
                groups[foundG] = g.copy(rules = nextRules)
            } else {
                val targetIdx = groups.indexOfFirst { it.enabled }.let { if (it >= 0) it else if (groups.isNotEmpty()) 0 else -1 }
                if (targetIdx >= 0) {
                    val g = groups[targetIdx]
                    val dupIdx = g.rules.indexOfFirst { it.type == clean.type && it.keyword.equals(clean.keyword, ignoreCase = true) }
                    val nextRules = g.rules.toMutableList().apply {
                        if (dupIdx >= 0) set(dupIdx, clean.copy(id = get(dupIdx).id)) else add(clean)
                    }
                    groups[targetIdx] = g.copy(rules = nextRules)
                } else {
                    groups.add(RuleGroup(id = UUID.randomUUID().toString(), name = "我的自定义规则", enabled = true, rules = listOf(clean)))
                }
            }
            persistGroupsAndPublish(groups.toList())
        }
    }

    fun replaceRules(newRules: List<RuleItem>) {
        synchronized(lock) {
            val groups = if (newRules.isEmpty()) {
                emptyList()
            } else {
                listOf(RuleGroup(id = UUID.randomUUID().toString(), name = "我的自定义规则", enabled = true, rules = newRules))
            }
            persistGroupsAndPublish(groups, commit = true)
        }
    }

    fun addRulesBatch(newRules: List<RuleItem>) {
        synchronized(lock) {
            if (newRules.isEmpty()) return
            val groups = _ruleGroups.value.toMutableList()
            val targetIdx = if (groups.isNotEmpty()) 0 else {
                groups.add(RuleGroup(id = UUID.randomUUID().toString(), name = "我的自定义规则", enabled = true, rules = emptyList()))
                0
            }
            val g = groups[targetIdx]
            val existingKeys = g.rules.map { it.type to it.keyword.trim().lowercase() }.toHashSet()
            val additions = ArrayList<RuleItem>()
            for (r in newRules) {
                val key = r.type to r.keyword.trim().lowercase()
                if (r.keyword.trim().isBlank() || key in existingKeys) continue
                existingKeys.add(key)
                additions.add(r.copy(keyword = r.keyword.trim()))
            }
            if (additions.isNotEmpty()) {
                groups[targetIdx] = g.copy(rules = g.rules + additions)
                persistGroupsAndPublish(groups.toList())
            }
        }
    }

    fun deleteRule(id: String) = synchronized(lock) {
        val groups = _ruleGroups.value.map { g -> g.copy(rules = g.rules.filterNot { it.id == id }) }
        persistGroupsAndPublish(groups)
    }

    fun setRuleGroupEnabled(groupId: String, enabled: Boolean) = synchronized(lock) {
        val groups = _ruleGroups.value.map { if (it.id == groupId) it.copy(enabled = enabled) else it }
        persistGroupsAndPublish(groups)
    }

    fun setRuleItemEnabled(groupId: String, ruleId: String, enabled: Boolean) = synchronized(lock) {
        val groups = _ruleGroups.value.map { g ->
            if (g.id == groupId) g.copy(rules = g.rules.map { if (it.id == ruleId) it.copy(enabled = enabled) else it }) else g
        }
        persistGroupsAndPublish(groups)
    }

    fun upsertRuleInGroup(groupId: String, rule: RuleItem): Boolean = synchronized(lock) {
        val (next, ok) = upsertRuleInGroupList(_ruleGroups.value, groupId, rule)
        if (ok) persistGroupsAndPublish(next) else false
    }

    fun renameRuleGroup(groupId: String, newName: String): String? = synchronized(lock) {
        val (next, error) = renameGroupInList(_ruleGroups.value, groupId, newName)
        if (error != null) return error
        persistGroupsAndPublish(next)
        null
    }

    fun clearRuleGroupRules(groupId: String): Boolean = synchronized(lock) {
        val (next, ok) = clearGroupRulesInList(_ruleGroups.value, groupId)
        return if (ok) persistGroupsAndPublish(next) else false
    }

    fun deleteRuleGroup(groupId: String) = synchronized(lock) {
        val groups = _ruleGroups.value.filterNot { it.id == groupId }
        persistGroupsAndPublish(groups, commit = true)
    }

    fun saveEditedRuleGroup(groupId: String?, groupName: String, groupEnabled: Boolean, rules: List<RuleItem>): Boolean = synchronized(lock) {
        val cleanName = groupName.trim()
        if (cleanName.isEmpty()) return false
        val current = _ruleGroups.value
        val next = if (groupId != null) {
            val idx = current.indexOfFirst { it.id == groupId }
            if (idx < 0) return false
            if (current.any { it.id != groupId && it.name.trim() == cleanName }) return false
            current.toMutableList().apply { set(idx, get(idx).copy(name = cleanName, enabled = groupEnabled, rules = rules)) }.toList()
        } else {
            if (current.any { it.name.trim() == cleanName }) return false
            current + RuleGroup(id = UUID.randomUUID().toString(), name = cleanName, enabled = groupEnabled, rules = rules)
        }
        persistGroupsAndPublish(next, commit = true)
    }

    fun saveRuleFromRecord(existingGroupId: String?, newGroupName: String, rule: RuleItem): SaveRuleResult? = synchronized(lock) {
        val outcome = saveRuleIntoGroupList(_ruleGroups.value, existingGroupId, newGroupName, rule) ?: return null
        if (!persistGroupsAndPublish(outcome.groups, commit = true)) return null
        outcome.result
    }

    fun importRuleGroups(incoming: List<ParsedRuleGroup>, strategy: RuleImportStrategy): RuleImportResult = synchronized(lock) {
        val (next, result) = mergeImportedGroups(_ruleGroups.value, incoming, strategy)
        persistGroupsAndPublish(next, commit = true)
        result
    }

    private fun loadRecords(): List<BillRecord> {
        val raw = prefs.getString("records", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                BillRecord(
                    id = o.optString("id"),
                    dedupKey = o.optString("dedupKey"),
                    source = o.optString("source"),
                    type = BillType.fromCode(o.optInt("type", 0)),
                    amountCents = o.optLong("amountCents", 0L),
                    merchant = o.optString("merchant"),
                    payMethod = if (o.isNull("payMethod")) null else o.optString("payMethod").ifBlank { null },
                    remark = o.optString("remark", ""),
                    orderNo = if (o.isNull("orderNo")) null else o.optString("orderNo").ifBlank { null },
                    timeMillis = o.optLong("timeMillis", 0L),
                    status = RecordStatus.fromName(o.optString("status", "PENDING")),
                    categoryPath = if (o.isNull("categoryPath")) null else o.optString("categoryPath").ifBlank { null },
                    accountName = o.optString("accountName", ""),
                    accountName2 = if (o.isNull("accountName2")) null else o.optString("accountName2").ifBlank { null },
                    bookName = o.optString("bookName", ""),
                    tags = o.optString("tags", ""),
                    useCategoryPicker = o.optBoolean("useCategoryPicker", false),
                    updatedAt = o.optLong("updatedAt", 0L),
                    sourceChannel = o.optString("sourceChannel", "节点"),
                    ocrConfidence = if (o.isNull("ocrConfidence")) null else o.optDouble("ocrConfidence").toFloat(),
                    conflictNote = if (o.isNull("conflictNote")) null else o.optString("conflictNote").ifBlank { null },
                )
            }.filter { it.id.isNotEmpty() }.sortedByDescending { it.timeMillis }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistRecords(list: List<BillRecord>, commit: Boolean = false) {
        val arr = JSONArray()
        list.take(500).forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("dedupKey", r.dedupKey)
                put("source", r.source)
                put("type", r.type.code)
                put("amountCents", r.amountCents)
                put("merchant", r.merchant)
                put("payMethod", r.payMethod ?: JSONObject.NULL)
                put("remark", r.remark)
                put("orderNo", r.orderNo ?: JSONObject.NULL)
                put("timeMillis", r.timeMillis)
                put("status", r.status.name)
                put("categoryPath", r.categoryPath ?: JSONObject.NULL)
                put("accountName", r.accountName)
                put("accountName2", r.accountName2 ?: JSONObject.NULL)
                put("bookName", r.bookName)
                put("tags", r.tags)
                put("useCategoryPicker", r.useCategoryPicker)
                put("updatedAt", r.updatedAt)
                put("sourceChannel", r.sourceChannel)
                put("ocrConfidence", r.ocrConfidence?.toDouble() ?: JSONObject.NULL)
                put("conflictNote", r.conflictNote ?: JSONObject.NULL)
            })
        }
        prefs.edit(commit = commit) { putString("records", arr.toString()) }
    }

    fun addRecord(record: BillRecord): Boolean = synchronized(lock) {
        if (_records.value.any { it.dedupKey == record.dedupKey }) return false
        _records.value = listOf(record) + _records.value.take(499)
        persistRecords(_records.value, commit = true)
        return true
    }

    fun updateRecord(id: String, transform: (BillRecord) -> BillRecord) = synchronized(lock) {
        val list = _records.value.map { if (it.id == id) transform(it) else it }
        _records.value = if (_settings.value.keepHistory) list else list.filter { it.status == RecordStatus.PENDING }
        persistRecords(_records.value)
    }

    fun removeRecordsByIds(ids: Set<String>): Int = synchronized(lock) {
        if (ids.isEmpty()) return 0
        val targets = _records.value.filter { it.id in ids }
        if (targets.isEmpty()) return 0
        _records.value = removeRecordsByIdsInList(_records.value, ids)
        persistRecords(_records.value)
        var dedupChanged = false
        var orderChanged = false
        for (target in targets) {
            if (dedupTracker.remove(target.dedupKey)) dedupChanged = true
            if (dedupTracker.remove(Dedup.key(target.source, target.type, target.amountCents, target.merchant, target.timeMillis, null, true))) dedupChanged = true
            val cleanOrder = target.orderNo?.trim().orEmpty()
            if (cleanOrder.isNotEmpty() && orderNoTracker.remove(cleanOrder)) orderChanged = true
        }
        if (dedupChanged) persistDedupKeys()
        if (orderChanged) {
            prefs.edit { putString("order_nos_dedup", orderNoTracker.snapshot().joinToString("\u001F")) }
        }
        onLocalRecordsRemoved?.invoke()
        targets.size
    }

    fun removeRecord(id: String) = synchronized(lock) {
        val target = _records.value.firstOrNull { it.id == id }
        _records.value = _records.value.filterNot { it.id == id }
        persistRecords(_records.value)
        if (target != null) {
            removeDedupKeyFromCache(target.dedupKey)
            removeDedupKeyFromCache(Dedup.key(target.source, target.type, target.amountCents, target.merchant, target.timeMillis, null, true))
            removeOrderNoFromCache(target.orderNo)
        }
        onLocalRecordsRemoved?.invoke()
    }

    fun resetCategoriesToStarter() = synchronized(lock) {
        val starter = defaultStarterCategories()
        _categories.value = starter
        persistCategories(starter, commit = true)
    }

    fun clearCategoriesAndAccounts(includeBooks: Boolean = false): Boolean {
        val ok = commitLibraryUpdate(
            categories = emptyList(),
            accounts = emptyList(),
            books = if (includeBooks) emptyList() else null,
        )
        if (ok) cleanupUnreferencedOverrideFiles()
        return ok
    }

    fun commitLibraryUpdate(
        categories: List<CategoryItem>? = null,
        accounts: List<AccountItem>? = null,
        books: List<BookItem>? = null,
        rules: List<RuleItem>? = null,
        settings: AppSettings? = null,
        ruleGroups: List<RuleGroup>? = null,
    ): Boolean = synchronized(lock) {
        val effectiveGroups: List<RuleGroup>? = when {
            ruleGroups != null -> ruleGroups
            rules != null -> {
                val allowedIds = rules.map { it.id }.toSet()
                _ruleGroups.value.map { g -> g.copy(rules = g.rules.filter { it.id in allowedIds }) }
            }
            else -> null
        }
        val editor = prefs.edit()
        if (categories != null) editor.putString("categories", LibraryJson.categoriesToJson(categories))
        if (accounts != null) editor.putString("accounts", LibraryJson.accountsToJson(accounts))
        if (books != null) editor.putString("books", LibraryJson.booksToJson(books))
        if (effectiveGroups != null) editor.putString("rule_groups", LibraryJson.ruleGroupsToJson(effectiveGroups))
        if (settings != null) editor.putString("settings", SettingsJson.toJson(settings).toString())
        if (!editor.commit()) return false
        if (categories != null) _categories.value = categories
        if (accounts != null) _accounts.value = accounts
        if (books != null) _books.value = books
        if (effectiveGroups != null) {
            _ruleGroups.value = effectiveGroups
            _rules.value = activeRulesOf(effectiveGroups)
            // 同步提交其它字段后，把待写快照对齐为本次同一份数据，避免后台队列把旧快照写回覆盖。
            pendingRulePersistSnapshot = effectiveGroups
            enqueueRulePersistJobLocked()
        }
        if (settings != null) _settings.value = settings
        true
    }

    fun applyReviewedLibrary(
        categories: List<CategoryItem>,
        accounts: List<AccountItem>,
        books: List<BookItem>,
        defaultBook: String?,
    ): Boolean {
        val nextSettings = if (!defaultBook.isNullOrBlank()) _settings.value.copy(defaultBook = defaultBook) else null
        val ok = commitLibraryUpdate(categories = categories, accounts = accounts, books = books, settings = nextSettings)
        if (ok) cleanupUnreferencedOverrideFiles()
        return ok
    }

    fun saveCategoryNow(item: CategoryItem): Boolean = synchronized(lock) {
        if (item.name.isBlank()) return false
        val list = _categories.value.toMutableList()
        val index = list.indexOfFirst { it.id == item.id || it.key == item.key }
        if (index >= 0) list[index] = item else list.add(item)
        commitLibraryUpdate(categories = list)
    }

    fun saveAccountNow(item: AccountItem): Boolean = synchronized(lock) {
        val cleanName = item.name.trim()
        if (cleanName.isEmpty()) return false
        val normalized = item.copy(name = cleanName)
        val list = _accounts.value.toMutableList()
        val index = list.indexOfFirst { it.name == cleanName }
        if (index >= 0) list[index] = normalized else list.add(normalized)
        commitLibraryUpdate(accounts = list)
    }

    fun deleteLocalCategoriesNow(selectedCategoryKeys: Set<String>, selectedAccountNames: Set<String>, deleteRuleIds: Set<String> = emptySet()): Boolean {
        val ok = synchronized(lock) {
            val expandedKeys = expandDeletedCategoryKeys(_categories.value, selectedCategoryKeys)
            val nextCats = _categories.value.filterNot { it.key in expandedKeys }
            val nextAccs = _accounts.value.filterNot { it.name in selectedAccountNames }
            val nextRules = allRulesFlat().filterNot { it.id in deleteRuleIds }
            commitLibraryUpdate(
                categories = nextCats,
                accounts = nextAccs,
                rules = if (deleteRuleIds.isNotEmpty()) nextRules else null,
            )
        }
        if (ok) cleanupUnreferencedOverrideFiles()
        return ok
    }

    fun applyLibraryClearPlan(plan: LibraryClearPlan): Boolean {
        val ok = commitLibraryUpdate(
            categories = plan.remainingCategories,
            accounts = plan.remainingAccounts,
            books = plan.remainingBooks,
            rules = plan.remainingRules,
        )
        if (ok) cleanupUnreferencedOverrideFiles()
        return ok
    }

    fun cleanupUnreferencedOverrideFiles() = cleanupUnreferencedDraftOverrides(null)

    fun deleteUnreferencedDraftOverrides(candidates: Collection<String>) =
        cleanupUnreferencedDraftOverrides(candidates.toSet())

    private fun cleanupUnreferencedDraftOverrides(candidates: Set<String>?) {
        val referenced = HashSet<String>()
        for (c in _categories.value) collectOverrideFileName(c.iconOverride)?.let { referenced.add(it) }
        for (a in _accounts.value) collectOverrideFileName(a.iconOverride)?.let { referenced.add(it) }
        val dir = File(appContext.filesDir, "icons")
        val files = try { dir.listFiles() } catch (_: Exception) { null } ?: return
        for (f in files) {
            if (!f.name.startsWith("override_")) continue
            if (candidates != null && f.name !in candidates) continue
            if (f.name !in referenced) try { f.delete() } catch (_: Exception) {}
        }
    }

    private fun collectOverrideFileName(raw: String?): String? =
        (parseIconOverride(raw) as? IconOverrideRef.LocalFile)?.fileName

    fun clearRecords(clearDedupCache: Boolean) = synchronized(lock) {
        _records.value = emptyList()
        prefs.edit { putString("records", "[]") }
        if (clearDedupCache) {
            dedupTracker.clear()
            orderNoTracker.clear()
            prefs.edit { putString("dedup_keys", "") }
            prefs.edit { putString("order_nos_dedup", "") }
        }
        onLocalRecordsRemoved?.invoke()
    }

    companion object {
        @Volatile
        private var instance: LocalStore? = null

        fun get(context: Context): LocalStore = instance ?: synchronized(this) {
            instance ?: LocalStore(context.applicationContext).also { instance = it }
        }
    }
}
