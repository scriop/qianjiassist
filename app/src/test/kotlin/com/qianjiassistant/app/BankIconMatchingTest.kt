package com.qianjiassistant.app

import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.IconIndexEntry
import com.qianjiassistant.app.core.IconLibraryMatcher
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BankIconMatchingTest {
    private val bankEntries = listOf(
        IconIndexEntry("数字货币", "招商银行", "coin_fake_cmb.png", type = "coin"),
        IconIndexEntry("数字货币", "Bitcoin", "coin_btc.png", type = "coin"),
        IconIndexEntry("数字货币", "数字招行", "coin_fake_zs.png", type = ""),
        IconIndexEntry("银行", "招商永隆銀行", "ic_bank_zhaoshang.png"),
        IconIndexEntry("银行", "招商银行", "ic_bank_zhaoshang.png"),
        IconIndexEntry("银行", "中國工商銀行（亞洲）", "ic_bank_asia.png", name2 = "中国工商银行（亚洲）", name3 = "ICBC Asia"),
        IconIndexEntry("银行", "工商银行", "ic_bank_gongshang.png"),
        IconIndexEntry("银行", "建设银行", "ic_bank_jianshe.png"),
        IconIndexEntry("银行", "中国银行", "ic_bank_zhongguo.png"),
        IconIndexEntry("银行", "中國銀行(香港)", "ic_bank_zhongguo.png"),
        IconIndexEntry("银行", "农业银行", "ic_bank_nongye.png"),
        IconIndexEntry("银行", "交通银行", "ic_bank_jiaotong.png"),
        IconIndexEntry("银行", "邮政储蓄银行", "ic_bank_youzheng2.png"),
        IconIndexEntry("银行", "POSB Bank", "bank_posb.png", name2 = "新加坡邮政储蓄银行"),
        IconIndexEntry("银行", "汇丰银行", "bank_hsbc.png", name2 = "HSBC Bank"),
    )

    private val accountEntries = listOf(
        IconIndexEntry("Common Account", "WeChat", "asset_icon_weixin.png"),
        IconIndexEntry("Credit Account", "信用卡", "asset_icon_credit.png"),
    )

    @Test
    fun zhaoshangFourVariantsAllHitOfficialLogo() {
        for (name in listOf("招行信用卡", "招商银行", "招商银行信用卡(8461)", "招商银行信用卡（8461）")) {
            assertEquals(name, "ic_bank_zhaoshang.png", IconLibraryMatcher.accountIcon(AccountItem(name), accountEntries, bankEntries))
        }
    }

    @Test
    fun commonShortNamesNormalizeCorrectly() {
        assertEquals("ic_bank_zhaoshang.png", IconLibraryMatcher.matchBankIcon("招行", bankEntries))
        assertEquals("ic_bank_gongshang.png", IconLibraryMatcher.matchBankIcon("工行储蓄卡", bankEntries))
        assertEquals("ic_bank_jianshe.png", IconLibraryMatcher.matchBankIcon("建行卡", bankEntries))
        assertEquals("ic_bank_nongye.png", IconLibraryMatcher.matchBankIcon("农行信用卡", bankEntries))
        assertEquals("ic_bank_zhongguo.png", IconLibraryMatcher.matchBankIcon("中行信用卡", bankEntries))
        assertEquals("ic_bank_jiaotong.png", IconLibraryMatcher.matchBankIcon("交行卡", bankEntries))
        assertEquals("ic_bank_youzheng2.png", IconLibraryMatcher.matchBankIcon("邮储银行卡", bankEntries))
        assertEquals("ic_bank_zhongguo.png", IconLibraryMatcher.matchBankIcon("中國銀行", bankEntries))
    }

    @Test
    fun englishAliasesName2AndName3Match() {
        assertEquals("bank_hsbc.png", IconLibraryMatcher.accountIcon(AccountItem("我的 HSBC 卡"), accountEntries, bankEntries))
        assertEquals("bank_hsbc.png", IconLibraryMatcher.matchBankIcon("HSBC Bank", bankEntries))
        assertEquals("ic_bank_asia.png", IconLibraryMatcher.matchBankIcon("ICBC Asia", bankEntries))
    }

    @Test
    fun digitalCurrencyAndCoinEntriesAreExcluded() {
        assertNull(IconLibraryMatcher.matchBankIcon("Bitcoin", bankEntries))
        assertEquals("ic_bank_zhaoshang.png", IconLibraryMatcher.matchBankIcon("招商银行", bankEntries))
        assertNull(IconLibraryMatcher.matchBankIcon("数字招行", bankEntries))
    }

    @Test
    fun unknownOrNonBankAccountFallsBackToGenericIconsWithoutStealingSyncedIcon() {
        assertNull(IconLibraryMatcher.accountIcon(AccountItem("神秘未知账户"), accountEntries, bankEntries))
        assertNull(IconLibraryMatcher.matchBankIcon("中国平安保险", bankEntries))
        assertEquals("asset_icon_weixin.png", IconLibraryMatcher.accountIcon(AccountItem("微信"), accountEntries, bankEntries))
        assertEquals("asset_icon_credit.png", IconLibraryMatcher.accountIcon(AccountItem("普通信用卡"), accountEntries, bankEntries))

        val syncedAccount = AccountItem("招行信用卡", iconFileName = "user_synced_cmb.png")
        assertEquals("user_synced_cmb.png", syncedAccount.iconFileName)
        assertEquals("ic_bank_zhaoshang.png", IconLibraryMatcher.accountIcon(syncedAccount, accountEntries, bankEntries))
        assertEquals("asset_icon_credit.png", IconLibraryMatcher.accountIcon(AccountItem("招行信用卡"), accountEntries))
    }

    @Test
    fun realLocalBankIndexResolvesZhaoshangAndImagesExistWhenPresent() {
        val indexFile = File("src/main/assets/icon_indexes/bank.json")
        if (!indexFile.isFile) return
        val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
        val entries = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            IconIndexEntry(
                group = o.getString("group"),
                name = o.getString("name"),
                imageFile = o.getString("imageFile"),
                name2 = o.optString("name2"),
                name3 = o.optString("name3"),
                type = o.optString("type"),
            )
        }
        for (name in listOf("招行信用卡", "招商银行", "招商银行信用卡(8461)", "招商银行信用卡（8461）")) {
            val file = IconLibraryMatcher.accountIcon(AccountItem(name), emptyList(), entries)
            assertEquals("ic_bank_zhaoshang.png", file)
            assertTrue(File("src/main/assets/icons/$file").isFile)
        }
        assertEquals("ic_bank_youzheng2.png", IconLibraryMatcher.matchBankIcon("邮储信用卡", entries))
        assertEquals("ic_bank_zhongguo.png", IconLibraryMatcher.matchBankIcon("中行储蓄卡", entries))
    }
}
