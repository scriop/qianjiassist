package com.qianjiassistant.app.core.shopping

import com.qianjiassistant.app.core.AppSettings

enum class ShoppingPlatform(val sourceLabel: String, val pkg: String) {
    PDD("拼多多", "com.xunmeng.pinduoduo"),
    JD("京东", "com.jingdong.app.mall"),
    TB("淘宝", "com.taobao.taobao"),
    VIP("唯品会", "com.achievo.vipshop"),
}

fun platformForPackage(pkg: String?): ShoppingPlatform? =
    ShoppingPlatform.entries.firstOrNull { it.pkg == pkg }

fun isShoppingEnabled(platform: ShoppingPlatform, settings: AppSettings): Boolean =
    settings.serviceEnabled && when (platform) {
        ShoppingPlatform.PDD -> settings.enablePddOrderDetail
        ShoppingPlatform.JD -> settings.enableJdOrderDetail
        ShoppingPlatform.TB -> settings.enableTbOrderDetail
        ShoppingPlatform.VIP -> settings.enableVipOrderDetail
    }
