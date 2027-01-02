package com.qianjiassistant.app

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.PageRecognition
import com.qianjiassistant.app.core.ParsedPayment
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.TimeFormats
import com.qianjiassistant.app.core.toDraft
import com.qianjiassistant.app.core.wechat.WechatBillRecognizer
import com.qianjiassistant.app.core.wechat.WechatDedupGuard
import com.qianjiassistant.app.core.wechat.WechatLauncherGate
import com.qianjiassistant.app.core.wechat.WechatPageRecognizer
import com.qianjiassistant.app.core.wechat.WechatPageType
import com.qianjiassistant.app.data.SettingsJson
import com.qianjiassistant.app.data.billRecordsToJson
import com.qianjiassistant.app.data.parseBillRecordsJson
import org.junit.Assert.*
import org.junit.Test

class WechatPageRecognizerTest {
    private val nowMs = TimeFormats.parsePageTime("2027-01-02 12:00:00", 0L)!!
    private val tv = "android.widget.TextView"
    private val iv = "android.widget.ImageView"
    private val btn = "android.widget.Button"

    private fun n(
        text: String = "",
        desc: String = "",
        viewId: String = "",
        cls: String = tv,
        l: Int = 60,
        t: Int = 0,
        r: Int = 600,
        b: Int = 0,
        isPassword: Boolean = false,
    ): NodeSnapshot {
        return NodeSnapshot(
            text = text, desc = desc, viewId = viewId, className = cls,
            left = l, top = t, right = r, bottom = if (b != 0) b else t + 40, isPassword = isPassword,
        )
    }

    private fun row(label: String, value: String, y: Int): List<NodeSnapshot> = listOf(
        n(text = label, l = 100, t = y, r = 360, b = y + 44),
        n(text = value, l = 420, t = y, r = 1000, b = y + 44),
    )

    private fun rootOf(nodes: List<NodeSnapshot>): NodeSnapshot =
        NodeSnapshot(text = "root", className = "android.widget.FrameLayout", left = 0, top = 0, right = 1440, bottom = 3200, children = nodes)

    private fun matchOf(nodes: List<NodeSnapshot>): WechatPageType =
        WechatPageRecognizer.matchPageType(rootOf(nodes), nodes)

    @Test
    fun pageTypePriorityOrderHonored() {
        // BillDetail (7) beats PaySuccess (13)
        val billPlusPay = row("当前状态", "支付成功", 500) + row("支付时间", "2027-01-02 10:00:00", 600) +
            listOf(n(text = "支付成功", t = 200), n(text = "¥19.90", t = 300))
        assertEquals(WechatPageType.WeChatBillDetail, matchOf(billPlusPay))

        // Password (12) beats PaySuccess (13)
        val pwdPlusPay = passwordNodes() + listOf(n(text = "支付成功", t = 150))
        assertEquals(WechatPageType.WechatPayPassword, matchOf(pwdPlusPay))
        val pwdRes = WechatBillRecognizer.parse(rootOf(pwdPlusPay), nowMs, AppSettings(enableWechatRedPacketTransfer = true, enableWechatIncomeDetail = true))
        assertTrue(pwdRes is PageRecognition.SilentSkip)
        assertFalse(pwdRes.toString().contains("付款方式密码"))

        // PersonalRedPacketSend (1) beats BillDetail/PaySuccess when features overlap
        val sendFirst = listOf(n(text = "李四的红包", t = 200), n(text = "红包金额8.88元，等待对方领取", t = 300)) + billPlusPay
        assertEquals(WechatPageType.WechatPersonalRedPacketSend, matchOf(sendFirst))
    }

    @Test
    fun all13MatchersPositiveAndKeyNegatives() {
        // 1
        assertEquals(WechatPageType.WechatPersonalRedPacketSend, matchOf(listOf(n(text = "张三的红包"), n(text = "1个红包共8.80元"))))
        assertEquals(WechatPageType.WechatPersonalRedPacketSend, matchOf(listOf(n(text = "张三的红包"), n(text = "红包金额12.50元，等待对方领取"))))
        assertEquals(WechatPageType.UNKNOWN, matchOf(listOf(n(text = "张三的红包"), n(text = "普通聊天文本"))))

        // 2
        val group = listOf(
            n(text = "群友甲的红包", t = 200), n(text = "15.80", t = 260), n(text = "元", t = 260, l = 520, r = 600),
            n(text = "已领取2/5个", t = 320), imgView("返回", 380), imgView("更多", 380, l = 1200),
        )
        assertEquals(WechatPageType.WechatGroupRedPacketDetail, matchOf(group))
        // 非 ImageView 的返回不满足 ImageView 限定
        val groupNoIv = group.filterNot { it.text.isBlank() && it.desc == "返回" } + n(text = "返回", cls = tv, t = 380)
        assertNotEquals(WechatPageType.WechatGroupRedPacketDetail, matchOf(groupNoIv))

        // 3 A vs 4 B：A 含 12.34 与 12.34元；即使带 B 的元/返回/更多，A 仍优先
        val receiveA = listOf(n(text = "乙的红包", t = 100), n(text = "12.34", t = 200), n(text = "12.34元", t = 300)) +
            listOf(n(text = "元", t = 260, l = 500), imgView("返回"), imgView("更多", l = 1200))
        assertEquals(WechatPageType.WechatPersonalRedPacketReceive, matchOf(receiveA))
        val receiveB = listOf(n(text = "丙的红包", t = 100), n(text = "3.21", t = 200), n(text = "元", t = 260, l = 500), imgView("返回"), imgView("更多", l = 1200))
        assertEquals(WechatPageType.WechatPersonalRedPacketReceive2, matchOf(receiveB))

        // 5
        val tOut = listOf(n(text = "转账-转给王五", t = 120)) + row("当前状态", "对方已收款", 300) + row("转账时间", "2027-01-02 09:00:00", 400) +
            row("支付方式", "零钱", 500) + listOf(n(text = "100.00", t = 200))
        assertEquals(WechatPageType.WeChatTransferDetail, matchOf(tOut))

        // 6
        val tIn = listOf(n(text = "商家转账-来自某平台", t = 120)) + row("付款商家", "某平台商家", 300) + row("收款方式", "零钱", 400) +
            row("转账时间", "2027-01-02 09:10:00", 500) + listOf(n(text = "36.00", t = 200))
        assertEquals(WechatPageType.WeChatTransferInDetail, matchOf(tIn))

        // 7 time label & status OR variants
        for (tl in listOf("支付时间", "转账时间", "收款时间", "时间")) {
            for (st in listOf("支付成功", "已存入零钱", "消费交易成功完成", "收款成功", "已收钱")) {
                val m = row("当前状态", st, 300) + row(tl, "2027-01-02 08:00:00", 400) + listOf(n(text = "¥19.90", t = 200))
                assertEquals("tl=$tl st=$st", WechatPageType.WeChatBillDetail, matchOf(m))
            }
        }

        // 8 waiting + 四 tab 排除
        val waiting = listOf(n(text = "待赵六收款", t = 200), n(text = "88.00", t = 280), n(text = "2027-01-02 10:00:00", t = 400))
        assertEquals(WechatPageType.WeChatTransferDetailWaiting, matchOf(waiting))
        val waitingWithTabs = waiting + listOf(n(text = "微信", t = 2900), n(text = "通讯录", t = 2900), n(text = "发现", t = 2900), n(text = "我", t = 2900))
        assertNotEquals(WechatPageType.WeChatTransferDetailWaiting, matchOf(waitingWithTabs))

        // 9 withdraw success
        val wSucc = listOf(n(text = "零钱提现", t = 120), n(text = "发起提现申请", t = 200), n(text = "200.00", t = 200, l = 600)) +
            row("提现金额", "200.00", 300) + row("到账银行卡", "招商银行储蓄卡(1234)", 400)
        assertEquals(WechatPageType.WechatWithdrawSuccess, matchOf(wSucc))

        // 10 withdraw detail
        val wDet = listOf(n(text = "零钱提现-招商银行", t = 120), n(text = "100.00", t = 220, l = 600)) +
            row("当前状态", "提现已到账", 300) + row("发起提现", "2027-01-02 08:00:00", 400) +
            row("提现金额", "100.00", 500) + row("申请时间", "2027-01-02 08:00:00", 600)
        assertEquals(WechatPageType.WechatWithdrawDetail, matchOf(wDet))

        // 11 charge
        val charge = listOf(n(text = "零钱充值-来自招商银行储蓄卡(1234)", t = 120), n(text = "88.00", t = 220)) +
            row("当前状态", "充值成功", 300) + listOf(n(text = "充值完成", t = 320, l = 600)) +
            row("充值时间", "2027-01-02 08:00:00", 400) + row("支付方式", "招商银行储蓄卡(1234)", 500)
        assertEquals(WechatPageType.WechatChargeDetail, matchOf(charge))

        // 12 password
        assertEquals(WechatPageType.WechatPayPassword, matchOf(passwordNodes()))

        // 13 PaySuccess & exclusions
        assertEquals(WechatPageType.WeChatPaySuccess, matchOf(listOf(n(text = "支付成功", t = 200), n(text = "¥19.90", t = 300))))
        val exA = listOf(n(text = "支付成功", t = 200), n(text = "¥19.90", t = 300), n(text = "首页", t = 40), n(text = "点单", t = 40, l = 500))
        assertEquals(WechatPageType.UNKNOWN, matchOf(exA))
        val exB = listOf(n(text = "支付成功", t = 200), n(text = "去下单", t = 500), n(text = "¥19.90", t = 300))
        assertEquals(WechatPageType.UNKNOWN, matchOf(exB))
        assertEquals(WechatPageType.UNKNOWN, matchOf(listOf(n(text = "支付成功", t = 200))))
    }

    @Test
    fun billDetailFieldTemplatePrioritiesAndCoupon() {
        // 1) 标签支付金额 + 优惠金额同时存在：支付金额不被优惠覆盖，couponCents 为正分
        val nodes = row("当前状态", "支付成功", 700) + row("支付时间", "2027-01-02 10:11:12", 800) +
            row("支付金额", "¥8.20", 300) + row("优惠", "¥2.50", 500) + row("商品", "测试咖啡", 900) +
            row("商户全称", "测试咖啡有限公司", 1000) + row("支付方式", "零钱", 1050) + row("交易单号", "4200000123456789012345", 1100)
        val p = WechatBillRecognizer.parse(rootOf(nodes), nowMs, AppSettings()) as PageRecognition.Parsed
        assertEquals(820L, p.payment.amountCents)
        assertEquals("测试咖啡", p.payment.remark)
        assertEquals("测试咖啡有限公司", p.payment.merchant)
        assertEquals("零钱", p.payment.payMethod)
        assertEquals(BillType.EXPENSE, p.payment.type)
        assertTrue(p.payment.hasExplicitTime)
        val coupon = p.payment.couponCents
        assertTrue("expected coupon 250, got $coupon", coupon == 250L)

        // 2) 整行「金额 -¥35.50」形态
        val lineNodes = row("当前状态", "支付成功", 700) + row("支付时间", "2027-01-02 10:11:12", 800) +
            listOf(n(text = "金额 -¥35.50", t = 300))
        val pLine = WechatBillRecognizer.parse(rootOf(lineNodes), nowMs, AppSettings()) as PageRecognition.Parsed
        assertEquals(3550L, pLine.payment.amountCents)

        // 3) 无标签独立 ¥19.90 兜底（状态为 交易成功 文本）
        val bareNodes = row("当前状态", "扫码交易成功", 700) + row("支付时间", "2027-01-02 10:11:12", 800) +
            listOf(n(text = "¥19.90", t = 300))
        val pBare = WechatBillRecognizer.parse(rootOf(bareNodes), nowMs, AppSettings()) as PageRecognition.Parsed
        assertEquals(1990L, pBare.payment.amountCents)

        // 4) 时间值无法解析时用 eventTimeMillis 兜底并 hasExplicitTime=false
        val badTime = row("当前状态", "支付成功", 700) + row("支付时间", "稍后", 800) + listOf(n(text = "¥12.00", t = 300))
        val pBadTime = WechatBillRecognizer.parse(rootOf(badTime), nowMs, AppSettings()) as PageRecognition.Parsed
        assertFalse(pBadTime.payment.hasExplicitTime)
        assertEquals(nowMs, pBadTime.payment.timeMillis)
    }

    @Test
    fun incomeRefundSwitchAndRedPacketAndWalletBehavior() {
        // 退款账单详情直接 SilentSkip
        val refund = row("当前状态", "已退款(¥18.00)", 700) + row("支付时间", "2027-01-02 10:00:00", 800) + listOf(n(text = "¥18.00", t = 300))
        assertEquals(WechatPageType.WeChatBillDetail, matchOf(refund))
        val refundRes = WechatBillRecognizer.parse(rootOf(refund), nowMs, AppSettings())
        assertTrue(refundRes is PageRecognition.SilentSkip)
        assertFalse(refundRes is PageRecognition.Parsed)

        // +¥50.00 收入受 enableWechatIncomeDetail 开关控制
        val incomeNodes = row("当前状态", "收款成功", 700) + row("收款时间", "2027-01-02 10:00:00", 800) +
            listOf(n(text = "二维码收款-测试用户", t = 200), n(text = "+¥50.00", t = 300))
        val offRes = WechatBillRecognizer.evaluate(rootOf(incomeNodes), nowMs, AppSettings(enableWechatIncomeDetail = false))
        assertTrue(offRes.result is PageRecognition.SilentSkip)
        assertEquals("blocked_by_switch", offRes.skipAction)
        val onRes = WechatBillRecognizer.parse(rootOf(incomeNodes), nowMs, AppSettings(enableWechatIncomeDetail = true))
        assertTrue(onRes is PageRecognition.Parsed)
        assertEquals(BillType.INCOME, (onRes as PageRecognition.Parsed).payment.type)
        assertEquals(5000L, onRes.payment.amountCents)

        // 红包开关关 → 跳过；开 → 领取收入 / 发出支出
        val redSend = listOf(n(text = "李四的红包", t = 200), n(text = "红包金额6.60元，等待对方领取", t = 300))
        assertTrue(WechatBillRecognizer.parse(rootOf(redSend), nowMs, AppSettings(enableWechatRedPacketTransfer = false)) is PageRecognition.SilentSkip)
        val redSendOn = WechatBillRecognizer.parse(rootOf(redSend), nowMs, AppSettings(enableWechatRedPacketTransfer = true)) as PageRecognition.Parsed
        assertEquals(BillType.EXPENSE, redSendOn.payment.type)
        assertEquals(660L, redSendOn.payment.amountCents)
        assertEquals("李四的红包", redSendOn.payment.remark)

        val redReceive = listOf(n(text = "王五的红包", t = 200), n(text = "6.66元", t = 300), n(text = "6.66", t = 350))
        val redReceiveOn = WechatBillRecognizer.parse(rootOf(redReceive), nowMs, AppSettings(enableWechatRedPacketTransfer = true)) as PageRecognition.Parsed
        assertEquals(BillType.INCOME, redReceiveOn.payment.type)
        assertEquals(666L, redReceiveOn.payment.amountCents)

        // 零钱互转：默认关跳过，开启映射 TRANSFER + accountName2
        val charge = listOf(n(text = "零钱充值-来自招商银行储蓄卡(1234)", t = 120), n(text = "88.00", t = 220)) +
            row("当前状态", "充值成功", 300) + listOf(n(text = "充值完成", t = 320, l = 600)) +
            row("充值时间", "2027-01-02 08:00:00", 400) + row("支付方式", "招商银行储蓄卡(1234)", 500)
        assertTrue(WechatBillRecognizer.parse(rootOf(charge), nowMs, AppSettings()) is PageRecognition.SilentSkip)
        val chOn = WechatBillRecognizer.parse(rootOf(charge), nowMs, AppSettings(enableWechatWalletFlow = true)) as PageRecognition.Parsed
        assertEquals(BillType.TRANSFER, chOn.payment.type)
        assertEquals(8800L, chOn.payment.amountCents)
        assertEquals("零钱", chOn.payment.accountName2)
    }

    @Test
    fun paySuccessParserRemarksAndAmount() {
        val big = WechatBillRecognizer.parse(rootOf(listOf(n(text = "支付成功", t = 200), n(text = "¥19.90", t = 300))), nowMs, AppSettings())
        assertTrue(big is PageRecognition.Parsed)
        assertEquals(1990L, (big as PageRecognition.Parsed).payment.amountCents)

        val waitConfirm = WechatBillRecognizer.parse(
            rootOf(listOf(n(text = "支付成功", t = 150), n(text = "待张三确认收款", t = 250), n(text = "¥66.00", t = 350))),
            nowMs, AppSettings(),
        )
        assertTrue(waitConfirm is PageRecognition.Parsed)
        assertEquals("转账给张三", (waitConfirm as PageRecognition.Parsed).payment.remark)
    }

    @Test
    fun launcherGateOnlyRecordsClassWithoutBlocking() {
        val gate = WechatLauncherGate()
        assertEquals("", gate.lastClassName)
        gate.onWindowStateChanged("com.tencent.mm", "com.tencent.mm.ui.LauncherUI")
        assertEquals("com.tencent.mm.ui.LauncherUI", gate.lastClassName)
        gate.onWindowStateChanged("com.miui.home", "com.miui.home.launcher.Launcher")
        assertEquals("com.tencent.mm.ui.LauncherUI", gate.lastClassName)
        gate.onWindowStateChanged("com.tencent.mm", "com.tencent.mm.plugin.wallet_core.ui.WalletDetailUI")
        assertEquals("com.tencent.mm.plugin.wallet_core.ui.WalletDetailUI", gate.lastClassName)
    }

    @Test
    fun wechatDedupGuardRules() {
        val guard = WechatDedupGuard()
        val p1 = ParsedPayment("微信", "com.tencent.mm", BillType.EXPENSE, 1990L, "测试商户", "零钱", "测试备注", null, nowMs, true)
        assertNull(guard.checkDuplicate(p1, 10, nowMs, emptyList()))
        guard.markAccepted(p1, 10, nowMs)
        // billMark 120s 内第二次拦截
        assertEquals("dedup_120s", guard.checkDuplicate(p1, 10, nowMs + 10_000L, emptyList()))
        // 超过 120 秒后可重新识别
        assertNull(guard.checkDuplicate(p1, 10, nowMs + 120_001L, emptyList()))

        // 无明确时间同金额（备注不同、windowId 不同也触发 no_time_amount_dedup）
        val noTimeGuard = WechatDedupGuard()
        val nt1 = p1.copy(hasExplicitTime = false)
        assertNull(noTimeGuard.checkDuplicate(nt1, 10, nowMs, emptyList()))
        noTimeGuard.markAccepted(nt1, 10, nowMs)
        val nt2 = nt1.copy(remark = "另一个备注")
        assertEquals("no_time_amount_dedup", noTimeGuard.checkDuplicate(nt2, 99, nowMs + 20_000L, emptyList()))
        assertNull(noTimeGuard.checkDuplicate(nt1, 10, nowMs + 120_001L, emptyList()))

        // 已 SUBMITTED 同订单号拦截
        val pOrder = p1.copy(hasExplicitTime = true, orderNo = "4200000000000000001")
        val submitted = BillRecord(
            id = "r1", dedupKey = "dk1", source = "微信", type = BillType.EXPENSE, amountCents = 1990L,
            merchant = "测试商户", remark = "测试备注", timeMillis = nowMs, status = RecordStatus.SUBMITTED, orderNo = "4200000000000000001",
        )
        assertEquals("submitted_exists", guard.checkDuplicate(pOrder, 10, nowMs + 5_000L, listOf(submitted)))
    }

    @Test
    fun settingsAndCouponPersistenceRoundTrip() {
        val defaults = SettingsJson.fromJson(SettingsJson.toJson(AppSettings()).toString())
        assertFalse(defaults.enableWechatIncomeDetail)
        assertFalse(defaults.enableWechatRedPacketTransfer)
        assertFalse(defaults.enableWechatWalletFlow)

        val custom = AppSettings(enableWechatIncomeDetail = true, enableWechatRedPacketTransfer = true, enableWechatWalletFlow = true)
        val restored = SettingsJson.fromJson(SettingsJson.toJson(custom).toString())
        assertTrue(restored.enableWechatIncomeDetail && restored.enableWechatRedPacketTransfer && restored.enableWechatWalletFlow)
        assertFalse(SettingsJson.fromJson(null).enableWechatIncomeDetail)

        val rec = BillRecord(
            id = "c1", dedupKey = "dk-c1", source = "微信", type = BillType.EXPENSE, amountCents = 820L,
            merchant = "测试商户", remark = "测试备注", timeMillis = nowMs, couponCents = 250L,
        )
        val back = parseBillRecordsJson(billRecordsToJson(listOf(rec)))
        assertEquals(1, back.size)
        assertEquals(250L, back[0].couponCents)
        assertEquals(250L, back[0].toDraft().couponCents)
        assertTrue(back[0].couponCents!! > 0)
    }

    private fun passwordNodes(): List<NodeSnapshot> = listOf(
        n(text = "1", viewId = "com.tencent.mm:id/tenpay_keyboard_1", cls = tv, t = 1200),
        n(text = "2", viewId = "com.tencent.mm:id/tenpay_keyboard_2", cls = tv, t = 1200, l = 400),
        n(text = "3", viewId = "com.tencent.mm:id/tenpay_keyboard_3", cls = tv, t = 1200, l = 800),
        n(text = "删除", viewId = "com.tencent.mm:id/tenpay_keyboard_d", cls = btn, t = 1400, l = 800),
        n(text = "完成", t = 600, l = 1200),
        n(desc = "密码框,共六位数字,已输入2位", text = "", t = 500),
        n(text = "付款方式", t = 350),
        n(text = "¥19.90", t = 220),
    )

    private fun imgView(label: String, y: Int = 0, l: Int = 60): NodeSnapshot = n(text = "", desc = label, cls = iv, t = y, l = l, r = l + 60, b = y + 60)
}
