package com.qianjiassistant.app.ui

import android.content.Context
import com.qianjiassistant.app.core.IconIndexEntry
import org.json.JSONArray

object AssetIconIndex {
    @Volatile private var categories: List<IconIndexEntry>? = null
    @Volatile private var accounts: List<IconIndexEntry>? = null
    @Volatile private var banks: List<IconIndexEntry>? = null

    fun categories(context: Context): List<IconIndexEntry> = categories ?: synchronized(this) {
        categories ?: load(context, "icon_indexes/category.json").also { categories = it }
    }

    fun accounts(context: Context): List<IconIndexEntry> = accounts ?: synchronized(this) {
        accounts ?: load(context, "icon_indexes/account.json").also { accounts = it }
    }

    fun banks(context: Context): List<IconIndexEntry> = banks ?: synchronized(this) {
        banks ?: load(context, "icon_indexes/bank.json").also { banks = it }
    }

    private fun load(context: Context, path: String): List<IconIndexEntry> = try {
        val text = context.assets.open(path).bufferedReader().use { it.readText() }
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val group = item.optString("group").trim()
            val name = item.optString("name").trim()
            val imageFile = item.optString("imageFile").trim()
            if (group.isEmpty() || name.isEmpty() || imageFile.isEmpty()) {
                null
            } else {
                IconIndexEntry(
                    group = group,
                    name = name,
                    imageFile = imageFile,
                    name2 = item.optString("name2").trim(),
                    name3 = item.optString("name3").trim(),
                    type = item.optString("type").trim(),
                )
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}
