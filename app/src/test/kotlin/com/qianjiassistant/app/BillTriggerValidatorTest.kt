package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillTriggerValidator
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.PaymentRecognitionEngine
import com.qianjiassistant.app.core.PageRecognition
import com.qianjiassistant.app.core.WeChatExpenseParser
import com.qianjiassistant.app.core.AlipayExpenseParser
import org.junit.Assert.*
import org.junit.Test

class BillTriggerValidatorTest {

    private fun baseSuccess(source: String = "微信") = BillTriggerValidator.Candidate(
        source = source,
        scene = BillTriggerValidator.Scene.PAY_SUCCESS,
        amountCents = 700L,
        merchant = "吒幺包",
        payMethod = "招商银行信用卡(8461)",
        orderNo = null,
        explicitTimeMillis = null,
        hasStandaloneBanner = true,
        hasExpenseStatus = true,
        hasNonExpenseScene = false,
        hasListMarker = false,
        hasBusinessLabel = true,
    )

    @Test
    fun paySuccessUnifiedFieldMatrix() {
        assertNull(BillTriggerValidator.validate(baseSuccess("微信")))
        assertNull(BillTriggerValidator.validate(baseSuccess("支付宝")))

        assertNotNull(BillTriggerValidator.validate(baseSuccess().copy(amountCents = 0L)))
        assertNotNull(BillTriggerValidator.validate(baseSuccess().copy(merchant = "")))
        assertNotNull(BillTriggerValidator.validate(baseSuccess().copy(merchant = "待核对商户（OCR未明确识别）")))
        assertNotNull(BillTriggerValidator.validate(baseSuccess().copy(merchant = "支付成功")))
        assertNotNull(BillTriggerValidator.validate(baseSuccess().copy(hasStandaloneBanner = false)))
        assertNotNull(BillTriggerValidator.validate(baseSuccess().copy(hasNonExpenseScene = true)))
        assertNotNull(BillTriggerValidator.validate(baseSuccess().copy(hasListMarker = true)))

        assertNotNull(
            BillTriggerValidator.validate(baseSuccess().copy(payMethod = null, orderNo = null, explicitTimeMillis = null, hasBusinessLabel = true))
        )
        assertNull(
            BillTriggerValidator.validate(baseSuccess().copy(payMethod = null, orderNo = null, explicitTimeMillis = 1_700_000_000_000L))
        )
        assertNull(
            BillTriggerValidator.validate(baseSuccess().copy(payMethod = null, orderNo = "1000107301202612290012345678"))
        )
    }

    @Test
    fun billDetailUnifiedFieldMatrix() {
        val detail = baseSuccess().copy(
            scene = BillTriggerValidator.Scene.BILL_DETAIL,
            explicitTimeMillis = 1_700_000_000_000L,
        )
        assertNull(BillTriggerValidator.validate(detail))
        assertNotNull(BillTriggerValidator.validate(detail.copy(explicitTimeMillis = null)))
        assertNotNull(BillTriggerValidator.validate(detail.copy(hasExpenseStatus = false)))
        assertNotNull(
            BillTriggerValidator.validate(
                detail.copy(payMethod = null, orderNo = null, hasBusinessLabel = false)
            )
        )
        val awaitingReceipt = detail.copy(payMethod = null, orderNo = "M202612280099887766", hasBusinessLabel = false)
        assertNull(BillTriggerValidator.validate(awaitingReceipt))
    }

    @Test
    fun nonExpenseStatusesAndPromoTextAreDistinguished() {
        assertTrue(BillTriggerValidator.hasNonExpenseStatusText(listOf("退款成功", "支付成功")))
        assertTrue(BillTriggerValidator.hasNonExpenseStatusText(listOf("当前状态：转账成功")))
        assertFalse(BillTriggerValidator.hasNonExpenseStatusText(listOf("支付成功", "完成任务可领68.28元红包")))
        assertFalse(BillTriggerValidator.hasNonExpenseHeaderText(listOf("支付成功", "完成任务可领68.28元红包")))
        assertTrue(BillTriggerValidator.hasNonExpenseHeaderText(listOf("红包", "支付成功")))
        assertTrue(BillTriggerValidator.hasNonExpenseHeaderText(listOf("信用卡还款", "支付成功")))
        assertTrue(BillTriggerValidator.isValidPayMethod("招商银行信用卡(8461)"))
    }

    @Test
    fun chatWindowContextIsExcludedFromAutoOcr() {
        assertTrue(BillTriggerValidator.isNonPaymentWeChatActivity("com.tencent.mm.ui.chatting.ChattingUI"))
        assertTrue(BillTriggerValidator.isNonPaymentWeChatActivity("com.tencent.mm.ui.LauncherUI"))
        assertFalse(BillTriggerValidator.isNonPaymentWeChatActivity("com.tencent.mm.plugin.wallet_core.ui.WalletPaySuccessUI"))
        assertFalse(BillTriggerValidator.isNonPaymentWeChatActivity(null))

        val chatNodes = NodeSnapshot(
            bottom = 3200,
            children = listOf(
                NodeSnapshot(text = "支付成功", top = 200, bottom = 280, right = 600),
                NodeSnapshot(text = "按住说话", top = 2980, bottom = 3060, right = 900, isVisibleToUser = true),
            ),
        )
        assertTrue(BillTriggerValidator.hasChatWindowNodes(chatNodes))

        val editBar = NodeSnapshot(
            bottom = 3200,
            children = listOf(
                NodeSnapshot(className = "android.widget.EditText", top = 2920, bottom = 3020, right = 1000, isVisibleToUser = true),
            ),
        )
        assertTrue(BillTriggerValidator.hasChatWindowNodes(editBar))

        val payNodes = NodeSnapshot(
            bottom = 3200,
            children = listOf(
                NodeSnapshot(text = "支付成功", top = 300, bottom = 380, right = 600),
                NodeSnapshot(text = "招商银行信用卡(8461)", top = 900, bottom = 960, right = 1200),
            ),
        )
        assertFalse(BillTriggerValidator.hasChatWindowNodes(payNodes))
    }

    private fun node(text: String, top: Int, left: Int = 0, right: Int = 700) =
        NodeSnapshot(text = text, left = left, top = top, right = right, bottom = top + 80)

    @Test
    fun nodeSuccessAndDetailBothGoThroughUnifiedValidator() {
        val sparseSuccess = NodeSnapshot(
            children = listOf(
                node("支付成功，点击查看", 120),
                node("¥7.00", 260),
            ),
        )
        assertNull(WeChatExpenseParser().parse(sparseSuccess, 1_700_000_000_000L))

        val partialFields = NodeSnapshot(
            children = listOf(
                node("支付成功", 120),
                node("吒幺包", 260),
                node("¥7.00", 360),
            ),
        )
        assertTrue(PaymentRecognitionEngine.analyze("微信", partialFields, 1_700_000_000_000L) is PageRecognition.Rejected)
        assertNull(WeChatExpenseParser().parse(partialFields, 1_700_000_000_000L))

        val refundDetail = NodeSnapshot(
            children = listOf(
                node("账单详情", 180),
                node("某商户", 420),
                node("¥16.00", 560),
                node("退款成功", 740),
                node("当前状态", 740),
                node("退款成功", 740, left = 420),
                node("支付方式", 900),
                node("零钱", 900, left = 420),
                node("支付时间", 1040),
                node("2026-12-29 12:00:00", 1040, left = 420, right = 1200),
            ),
        )
        assertNull(AlipayExpenseParser().parse(refundDetail, 1_700_000_000_000L))
        assertTrue(PaymentRecognitionEngine.analyze("支付宝", refundDetail, 1_700_000_000_000L) is PageRecognition.Rejected)
    }
}
