package com.qianjiassistant.app.core

data class IconPickerGroup(
    val label: String,
    val entries: List<IconIndexEntry>,
)

fun categoryIconPickerGroups(entries: List<IconIndexEntry>): List<IconPickerGroup> {
    val linked = LinkedHashMap<String, MutableList<IconIndexEntry>>()
    for (e in entries) {
        if (e.group.isBlank() || e.name.isBlank() || e.imageFile.isBlank()) continue
        linked.getOrPut(e.group) { mutableListOf() }.add(e)
    }
    return linked.map { (label, list) -> IconPickerGroup(label, list) }
}

fun accountIconPickerGroups(
    accountEntries: List<IconIndexEntry>,
    bankEntries: List<IconIndexEntry>,
): List<IconPickerGroup> {
    val banks = bankEntries.filter { it.group == "银行" && !it.type.equals("coin", ignoreCase = true) }
    return listOf(
        IconPickerGroup("账户类型", accountEntries.filter { it.imageFile.isNotBlank() }),
        IconPickerGroup("银行 Logo", banks),
    )
}

fun iconEntriesForSelection(
    group: IconPickerGroup,
    allGroups: List<IconPickerGroup>,
    query: String,
): List<IconIndexEntry> {
    val q = query.trim()
    if (q.isEmpty()) return group.entries
    val seen = LinkedHashSet<String>()
    val out = ArrayList<IconIndexEntry>()
    for (g in allGroups) {
        for (e in g.entries) {
            val hit = e.name.contains(q, ignoreCase = true) ||
                e.name2.contains(q, ignoreCase = true) ||
                e.name3.contains(q, ignoreCase = true)
            if (hit) {
                val dedupKey = "${e.group}|${e.name}|${e.imageFile}"
                if (seen.add(dedupKey)) out.add(e)
            }
        }
    }
    return out
}

fun initialGroupIndexForEntry(groups: List<IconPickerGroup>, imageFile: String?): Int {
    if (imageFile.isNullOrBlank() || groups.isEmpty()) return 0
    val idx = groups.indexOfFirst { g -> g.entries.any { it.imageFile == imageFile } }
    return if (idx >= 0) idx else 0
}
