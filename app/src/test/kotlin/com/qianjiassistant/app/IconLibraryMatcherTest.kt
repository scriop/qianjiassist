package com.qianjiassistant.app

import com.qianjiassistant.app.core.*
import org.junit.Assert.*
import org.junit.Test

class IconLibraryMatcherTest {
    private val categories = listOf(
        IconIndexEntry("餐饮", "三餐", "meal.png"),
        IconIndexEntry("日常", "三餐", "daily-meal.png"),
        IconIndexEntry("交通", "打车", "taxi.png"),
        IconIndexEntry("收入", "工资", "salary.png"),
    )
    private val accounts = listOf(
        IconIndexEntry("Common Account", "WeChat", "asset_icon_weixin.png"),
        IconIndexEntry("Common Account", "Alipay", "asset_icon_alipay2.png"),
        IconIndexEntry("Credit Account", "信用卡", "asset_icon_credit.png"),
    )

    @Test
    fun categoryMatchesNameAndPreferredGroup() {
        assertEquals("meal.png", IconLibraryMatcher.categoryIcon(CategoryItem("c1", "三餐", "餐饮"), categories))
        assertEquals("taxi.png", IconLibraryMatcher.categoryIcon(CategoryItem("c2", "打车", "交通"), categories))
        assertEquals("salary.png", IconLibraryMatcher.categoryIcon(CategoryItem("c3", "工资", null, BillType.INCOME), categories))
        assertEquals("cateic_yinshi.png", IconLibraryMatcher.categoryIcon(CategoryItem("c4", "餐饮"), categories))
        assertEquals("cateic_licai.png", IconLibraryMatcher.categoryIcon(CategoryItem("c5", "理财支出"), categories))
        assertEquals("cate_caishichang.png", IconLibraryMatcher.categoryIcon(CategoryItem("c6", "买菜", "餐饮"), categories))
        assertNull(IconLibraryMatcher.categoryIcon(CategoryItem("c7", "不存在的分类"), categories))
    }

    @Test
    fun accountMatchesExactTypeAndAliases() {
        assertEquals("asset_icon_weixin.png", IconLibraryMatcher.accountIcon(AccountItem("微信"), accounts))
        assertEquals("asset_icon_alipay2.png", IconLibraryMatcher.accountIcon(AccountItem("支付宝余额"), accounts))
        assertEquals("asset_icon_credit.png", IconLibraryMatcher.accountIcon(AccountItem("招行信用卡"), accounts))
        assertEquals("asset_icon_lqt.png", IconLibraryMatcher.accountIcon(AccountItem("微信零钱通"), accounts))
    }
}
