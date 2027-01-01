package com.qianjiassistant.app

import com.qianjiassistant.app.core.AboutLegalContent
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryMode
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.RuleMatcher
import com.qianjiassistant.app.data.SettingsJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsJsonAndRuleMatcherTest {

    @Test
    fun settingsDefaultsAndPersistedBooleans() {
        val empty = SettingsJson.fromJson("{}")
        assertTrue(empty.useLastAccountBook)
        assertTrue(empty.autoCheckUpdate)
        assertEquals(AppSettings().useLastAccountBook, SettingsJson.fromJson(null).useLastAccountBook)

        val off = SettingsJson.fromJson(SettingsJson.toJson(AppSettings(useLastAccountBook = false, autoCheckUpdate = false).also {
            assertTrue(it.useLastAccountBook.not())
        }).toString())
        assertFalse(off.useLastAccountBook)
        assertFalse(off.autoCheckUpdate)

        val on = SettingsJson.fromJson(SettingsJson.toJson(AppSettings(useLastAccountBook = true, autoCheckUpdate = true)).toString())
        assertTrue(on.useLastAccountBook)
        assertTrue(on.autoCheckUpdate)
    }

    @Test
    fun legacyCategoryPickerMigrationRule() {
        val legacyAlways = SettingsJson.fromJson("{\"categoryMode\":${CategoryMode.ALWAYS_PICKER.ordinal}}")
        assertEquals(CategoryMode.ALWAYS_PICKER, legacyAlways.categoryMode)
        assertTrue("旧数据缺 useQianjiCategoryPicker 且为 ALWAYS_PICKER 时迁移为 true", legacyAlways.useQianjiCategoryPicker)

        val explicitFalse = SettingsJson.fromJson("{\"categoryMode\":${CategoryMode.ALWAYS_PICKER.ordinal},\"useQianjiCategoryPicker\":false}")
        assertFalse(explicitFalse.useQianjiCategoryPicker)

        val legacyRuleFirst = SettingsJson.fromJson("{\"categoryMode\":${CategoryMode.RULE_FIRST.ordinal}}")
        assertFalse(legacyRuleFirst.useQianjiCategoryPicker)
    }

    @Test
    fun ruleMatcherAccountBookPriorityAndCategoryOnlyRules() {
        val rule = RuleItem("r", "星巴克", BillType.EXPENSE, "餐饮", "咖啡", accountName = "规则旧账户", bookName = "规则旧账本")
        val rules = listOf(rule)

        val useLast = AppSettings(defaultAccount = "默认账户", defaultBook = "默认账本", useLastAccountBook = true, useQianjiCategoryPicker = false)
        val m1 = RuleMatcher.match(rules, "星巴克臻选", "", BillType.EXPENSE, useLast, payMethodAccount = "来源账户", lastBook = "上次账本", lastAccount = "上次账户")
        assertEquals("上次账本", m1.bookName)
        assertEquals("上次账户", m1.accountName)
        assertEquals("餐饮/::/咖啡", m1.categoryPath)
        assertFalse(m1.useCategoryPicker)

        val fallbackLast = RuleMatcher.match(rules, "星巴克", "", BillType.EXPENSE, useLast, payMethodAccount = "来源账户", lastBook = "", lastAccount = "")
        assertEquals("默认账本", fallbackLast.bookName)
        assertEquals("来源账户", fallbackLast.accountName)

        val useDefault = useLast.copy(useLastAccountBook = false)
        val m2 = RuleMatcher.match(rules, "星巴克", "", BillType.EXPENSE, useDefault, payMethodAccount = "来源账户", lastBook = "上次账本", lastAccount = "上次账户")
        assertEquals("默认账本", m2.bookName)
        assertEquals("默认账户", m2.accountName)

        val pickerOffMatched = RuleMatcher.match(rules, "星巴克", "", BillType.EXPENSE, useDefault.copy(useQianjiCategoryPicker = false, categoryMode = CategoryMode.ALWAYS_PICKER))
        assertFalse(pickerOffMatched.useCategoryPicker)
        assertEquals("餐饮/::/咖啡", pickerOffMatched.categoryPath)

        val pickerOnAlways = RuleMatcher.match(rules, "星巴克", "", BillType.EXPENSE, useDefault.copy(useQianjiCategoryPicker = true, categoryMode = CategoryMode.ALWAYS_PICKER))
        assertTrue(pickerOnAlways.useCategoryPicker)
        assertEquals(null, pickerOnAlways.categoryPath)

        val transfer = RuleMatcher.match(emptyList(), "转账", "", BillType.TRANSFER, useDefault.copy(useQianjiCategoryPicker = true, categoryMode = CategoryMode.ALWAYS_PICKER))
        assertFalse(transfer.useCategoryPicker)
    }

    @Test
    fun aboutLegalTextsAreCompleteAndConsistent() {
        assertTrue(AboutLegalContent.userAgreement.length > 100)
        assertTrue(AboutLegalContent.disclaimer.length > 100)
        assertTrue(AboutLegalContent.privacyPolicy.length > 100)
        assertTrue(AboutLegalContent.recognitionInfo.isNotEmpty())
        assertTrue(AboutLegalContent.privacyPolicy.contains("INTERNET"))
        assertTrue(AboutLegalContent.privacyPolicy.contains("Authorization"))
        for (text in listOf(AboutLegalContent.userAgreement, AboutLegalContent.disclaimer, AboutLegalContent.privacyPolicy)) {
            assertFalse(text.contains("{{"))
            assertFalse(text.contains("完全不读屏幕文字"))
        }
    }
}
