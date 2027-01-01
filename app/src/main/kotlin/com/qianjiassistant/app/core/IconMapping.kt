package com.qianjiassistant.app.core

object IconMapping {
    private val rules = listOf(
        listOf("餐", "饭", "食", "咖啡", "奶茶", "饮", "外卖", "早餐", "午餐", "晚餐") to "food",
        listOf("车", "打车", "公交", "地铁", "出行", "滴滴", "交通", "加油", "停车") to "car",
        listOf("旅行", "旅游", "机票", "火车", "酒店", "航") to "travel",
        listOf("购物", "超市", "淘宝", "京东", "商场", "百货", "日用") to "shop",
        listOf("房租", "住房", "房贷", "物业", "家") to "home",
        listOf("医疗", "药", "医院", "健康", "体检") to "medical",
        listOf("娱乐", "电影", "游戏", "音乐", "视频", "KTV") to "fun",
        listOf("工资", "薪", "奖金", "兼职", "理财", "收益", "投资") to "income",
        listOf("学习", "教育", "书", "课程", "培训", "学费") to "book",
        listOf("红包", "人情", "礼", "礼金", "份子") to "gift",
        listOf("育儿", "宝宝", "儿童", "婴") to "baby",
        listOf("卡", "银行", "储蓄", "信用") to "card",
        listOf("零钱", "钱包", "现金") to "wallet",
        listOf("微信") to "wechat",
        listOf("支付宝", "花呗", "余额宝") to "alipay",
    )

    fun forName(name: String, contentDescription: String = ""): String {
        val combined = "$name $contentDescription"
        for ((keywords, key) in rules) {
            if (keywords.any { it in combined }) return key
        }
        return "other"
    }
}
