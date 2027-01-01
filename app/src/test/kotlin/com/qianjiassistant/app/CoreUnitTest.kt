package com.qianjiassistant.app

import com.qianjiassistant.app.core.*
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import java.time.ZoneId

class MoneyAndTimeTest {
    @Test
    fun amountParseAndAddSubtract() {
        assertEquals(2650L, Money.parseToCents("26.50"))
        assertEquals(1L, Money.parseToCents("¥0.01"))
        assertEquals(1700L, Money.parseToCents("12.30+4.70"))
        assertEquals(750L, Money.parseToCents("10-2.50"))
        assertEquals(0L, Money.parseToCents("0"))
        assertNull(Money.parseToCents("1.234"))
        assertNull(Money.parseToCents("abc"))
        assertNull(Money.parseToCents("-5"))
        assertFalse(Money.isValidBillAmountCents(0))
        assertFalse(Money.isValidBillAmountCents(-100))
        assertFalse(Money.isValidBillAmountCents(100_000_001))
        assertTrue(Money.isValidBillAmountCents(1))
        assertEquals("26.5", Money.centsToString(2650))
        assertEquals("26.50", Money.formatDisplay(2650))
        assertEquals("0.10", Money.formatDisplay(10))
    }

    @Test
    fun keypadKeepsTwoDecimals() {
        var value = ""
        for (key in listOf("2", "6", ".", "5", "0", "9")) value = Money.applyKeypad(value, key, false)
        assertEquals("26.50", value)
        assertEquals("26.5", Money.applyKeypad("26.50", "backspace", false))
        assertEquals("", Money.applyKeypad("1", "backspace", false))
        assertEquals("1", Money.applyKeypad("26.5", "1", true))
        assertEquals("26.5+", Money.applyKeypad("26.5", "+", false))
        assertNull(Money.parseToCents("26.5+"))
    }

    @Test
    fun timeValidationAndFormatting() {
        val zone = ZoneId.of("Asia/Shanghai")
        assertTrue(TimeFormats.isValidBillTime("2026-12-29 12:30:00"))
        assertFalse(TimeFormats.isValidBillTime("2026-12-29 25:30:00"))
        assertFalse(TimeFormats.isValidBillTime("2026-12-29 12:30"))
        assertFalse(TimeFormats.isValidBillTime("2026-2-09 12:30:00"))
        assertFalse(TimeFormats.isValidBillTime("abc"))
        val millis = TimeFormats.parsePageTime("2026-12-29 12:30:05", 0L, zone)!!
        assertEquals("2026-12-29 12:30:05", TimeFormats.format(millis, zone))
        assertTrue(TimeFormats.isValidBillTime(TimeFormats.format(millis, zone)))
        assertNotNull(TimeFormats.parsePageTime("2026-12-29 12:30", 0L, zone))
        assertNull(TimeFormats.parsePageTime("99-99", 0L, zone))
    }
}

class QianjiContractTest {
    @Test
    fun urlEncodingAndChineseParams() {
        val draft = BillDraft(
            type = BillType.EXPENSE,
            amountCents = 2650,
            timeMillis = TimeFormats.parsePageTime("2026-12-29 12:30:00", 0L, ZoneId.of("Asia/Shanghai"))!!,
            remark = "星巴克 咖啡 + 早餐",
            categoryPath = "餐饮/::/咖啡",
            accountName = "微信",
            bookName = "日常账本",
            tags = "早餐,咖啡",
        )
        val built = QianjiContract.build(draft).getOrThrow()
        assertTrue(built.url.startsWith("qianji://publicapi/addbill?"))
        assertFalse(built.url.substringAfter('?').contains(' '))
        for ((k, v) in built.params) {
            val encodedPair = built.url.substringAfter('?').split('&').first { it.substringBefore('=') == QianjiContract.percentEncode(k) }
            assertEquals(v, URLDecoder.decode(encodedPair.substringAfter('=').replace("+", "%2B"), Charsets.UTF_8))
        }
        assertEquals("餐饮/::/咖啡", built.params.first { it.first == "catename" }.second)
    }

    @Test
    fun catenameAndCatechooseAreMutuallyExclusive() {
        val time = System.currentTimeMillis()
        val picker = QianjiContract.build(
            BillDraft(BillType.EXPENSE, 1000, time, useCategoryPicker = true, categoryPath = "餐饮/::/三餐", accountName = "微信")
        ).getOrThrow().params
        assertTrue(picker.any { it.first == "catechoose" && it.second == "1" })
        assertFalse(picker.any { it.first == "catename" })

        val mapped = QianjiContract.build(
            BillDraft(BillType.EXPENSE, 1000, time, useCategoryPicker = false, categoryPath = "餐饮/::/三餐", accountName = "微信")
        ).getOrThrow().params
        assertTrue(mapped.any { it.first == "catename" && it.second == "餐饮/::/三餐" })
        assertFalse(mapped.any { it.first == "catechoose" || it.first == "catetheme" })

        val transfer = QianjiContract.build(
            BillDraft(BillType.TRANSFER, 500, time, useCategoryPicker = true, categoryPath = "餐饮", accountName = "微信", accountName2 = "招商银行卡")
        ).getOrThrow().params
        assertFalse(transfer.any { it.first in setOf("catename", "catechoose", "catetheme") })
        assertTrue(transfer.any { it.first == "accountname2" && it.second == "招商银行卡" })

        assertTrue(QianjiContract.build(BillDraft(BillType.TRANSFER, 500, time, accountName = "微信")).isFailure)
        assertTrue(QianjiContract.build(BillDraft(BillType.EXPENSE, 0, time, accountName = "微信")).isFailure)
        assertTrue(QianjiContract.build(BillDraft(BillType.EXPENSE, 100, time, accountName = "")).isFailure)
    }

    @Test
    fun twoLevelCategoryPathFormat() {
        val parent = CategoryItem("1", "餐饮")
        val child = CategoryItem("2", "三餐", parentName = parent.name)
        assertEquals("餐饮", parent.catename)
        assertEquals("餐饮/::/三餐", child.catename)
        assertEquals(listOf("餐饮", "三餐"), child.catename.split("/::/"))
    }
}

class DedupAndRuleTest {
    @Test
    fun dedupUsesOrderNoFirstAndNeverReplaysIgnoredOrSubmitted() {
        val tracker = DedupTracker()
        val k1 = Dedup.key("微信", BillType.EXPENSE, 2600, "测试商户", 1_000_000L, "TEST-ORDER-001")
        val k1Later = Dedup.key("微信", BillType.EXPENSE, 2600, "不同显示", 2_000_000L, "TEST-ORDER-001")
        assertEquals(k1, k1Later)
        assertTrue(tracker.markIfNew(k1))
        assertFalse("同一订单号不得重复创建", tracker.markIfNew(k1Later))

        val noOrder = Dedup.key("支付宝", BillType.EXPENSE, 3200, "测试打车", 60_000L, null, hasExplicitTime = false)
        val noOrderLater = Dedup.key("支付宝", BillType.EXPENSE, 3200, "测试打车", 60_030L, null, hasExplicitTime = false)
        assertEquals(noOrder, noOrderLater)
        assertTrue(tracker.markIfNew(noOrder))
        assertFalse(tracker.markIfNew(noOrderLater))

        val incomeSameAmount = Dedup.key("支付宝", BillType.INCOME, 3200, "测试打车", 60_000L, null, hasExplicitTime = false)
        assertNotEquals(noOrder, incomeSameAmount)
        assertTrue("同金额同商户不同类型不能判重", tracker.markIfNew(incomeSameAmount))

        val restored = DedupTracker(tracker.snapshot())
        assertFalse("重启/持久化恢复后已提交或已忽略记录仍不重复", restored.markIfNew(noOrder))
    }

    @Test
    fun ruleHitAndMissAndHybridPicker() {
        val rules = listOf(
            RuleItem("r1", "星巴克", BillType.EXPENSE, "餐饮", "咖啡", "微信", "日常账本"),
            RuleItem("r2", "滴滴出行", BillType.EXPENSE, "交通", "打车", "支付宝"),
            RuleItem("r3", "工资到账", BillType.INCOME, "收入", "工资", "招商银行卡"),
            RuleItem("r4", "无分类商户", BillType.EXPENSE, "", "", "微信"),
        )
        val settings = AppSettings(defaultAccount = "微信", defaultBook = "默认账", useLastAccountBook = false)
        val hit = RuleMatcher.match(rules, "星巴克臻选店", "", BillType.EXPENSE, settings)
        assertNotNull(hit.rule)
        assertEquals("餐饮/::/咖啡", hit.categoryPath)
        assertFalse(hit.useCategoryPicker)
        assertEquals("微信", hit.accountName)
        assertEquals("默认账", hit.bookName)

        val miss = RuleMatcher.match(rules, "陌生测试商户", "", BillType.EXPENSE, settings)
        assertNull(miss.rule)
        assertNull(miss.categoryPath)
        assertFalse("useQianjiCategoryPicker 关闭时未命中也不传 catechoose=1", miss.useCategoryPicker)
        assertEquals("微信", miss.accountName)
        val missWithPickerOn = RuleMatcher.match(rules, "陌生测试商户", "", BillType.EXPENSE, settings.copy(useQianjiCategoryPicker = true))
        assertTrue("开启钱迹选分类且未命中规则时使用 catechoose=1", missWithPickerOn.useCategoryPicker)

        val wrongType = RuleMatcher.match(rules, "工资到账", "", BillType.EXPENSE, settings)
        assertNull("收入规则不应命中支出账单", wrongType.rule)

        val incomeHit = RuleMatcher.match(rules, "工资到账", "", BillType.INCOME, settings)
        assertEquals("收入/::/工资", incomeHit.categoryPath)
        assertEquals("规则不再覆盖账户", "微信", incomeHit.accountName)

        val noCategoryRule = RuleMatcher.match(rules, "无分类商户", "", BillType.EXPENSE, settings)
        assertNotNull(noCategoryRule.rule)
        assertFalse(noCategoryRule.useCategoryPicker)
        assertTrue(noCategoryRule.rule!!.categoryPath.isNullOrBlank())

        val alwaysPicker = RuleMatcher.match(rules, "星巴克", "", BillType.EXPENSE, settings.copy(categoryMode = CategoryMode.ALWAYS_PICKER, useQianjiCategoryPicker = true))
        assertTrue(alwaysPicker.useCategoryPicker)
    }
}

class ParserUnitTest {
    private fun node(text: String, top: Int = 0, left: Int = 0, desc: String = "") =
        NodeSnapshot(text = text, desc = desc, top = top, left = left, bottom = top + 50, right = 800)

    private fun rootOf(vararg children: NodeSnapshot) = NodeSnapshot(className = "android.widget.FrameLayout", children = children.toList())

    @Test
    fun wechatExpensePaymentSuccessSample() {
        val root = rootOf(
            node("支付成功", top = 200),
            node("示例咖啡测试店", top = 300),
            node("¥26.50", top = 380),
            node("支付方式", top = 520),
            node("零钱", top = 520, left = 500),
            node("支付时间", top = 600),
            node("2026-12-29 12:30:05", top = 600, left = 400),
            node("商户单号", top = 680),
            node("TEST202612290001", top = 680, left = 400),
        )
        val parsed = WeChatExpenseParser().parse(root, 1_700_000_000_000L)
        assertNotNull(parsed)
        assertEquals(BillType.EXPENSE, parsed!!.type)
        assertEquals(2650L, parsed.amountCents)
        assertEquals("零钱", parsed.payMethod)
        assertEquals("TEST202612290001", parsed.orderNo)
        assertTrue(parsed.hasExplicitTime)
        assertEquals("示例咖啡测试店", parsed.merchant)
    }

    @Test
    fun alipayExpensePaymentSuccessSample() {
        val root = rootOf(
            node("支付成功", top = 150),
            node("26.50", top = 260),
            node("商品说明", top = 400),
            node("示例打车服务费", top = 400, left = 420),
            node("付款方式", top = 470),
            node("余额宝", top = 470, left = 420),
            node("订单号", top = 540),
            node("ALIPAY-TEST-00012345", top = 540, left = 400),
        )
        val parsed = AlipayExpenseParser().parse(root, 1_700_000_000_000L)
        assertNotNull(parsed)
        assertEquals(2650L, parsed!!.amountCents)
        assertEquals("示例打车服务费", parsed.merchant)
        assertEquals("余额宝", parsed.payMethod)
        assertEquals("ALIPAY-TEST-00012345", parsed.orderNo)
    }

    @Test
    fun alipayPromotionalRedPacketDoesNotRejectRealPaymentAndUsesMerchantFallback() {
        val root = rootOf(
            node("支付成功", top = 150),
            node("¥7.00", top = 260),
            node("吒幺包", top = 390),
            node("付款方式", top = 470),
            node("招商银行信用卡(8461)", top = 470, left = 420),
            node("支付有礼", top = 620),
            node("完成任务可领68.28元红包", top = 690),
        )
        val parsed = AlipayExpenseParser().parse(root, 1_700_000_000_000L)
        assertNotNull(parsed)
        parsed!!
        assertEquals(700L, parsed.amountCents)
        assertEquals("吒幺包", parsed.merchant)
        assertEquals("吒幺包", parsed.remark)
    }

    @Test
    fun remarkPrefersProductDescriptionOverMerchantFullName() {
        val root = rootOf(
            node("支付成功", top = 150),
            node("26.50", top = 260),
            node("商品说明", top = 390),
            node("示例打车服务费", top = 390, left = 420),
            node("商户全称", top = 460),
            node("某出行科技有限公司", top = 460, left = 420),
            node("付款方式", top = 530),
            node("余额宝", top = 530, left = 420),
        )
        val parsed = AlipayExpenseParser().parse(root, 1_700_000_000_000L)
        assertNotNull(parsed)
        parsed!!
        assertEquals("某出行科技有限公司", parsed.merchant)
        assertEquals("示例打车服务费", parsed.remark)
    }

    @Test
    fun nonExpenseScenesAreNotAdapted() {
        val redPacket = rootOf(node("红包", top = 200), node("支付成功", top = 260), node("¥88.00", top = 320))
        assertNull(WeChatExpenseParser().parse(redPacket, 1_000_000L))

        val transfer = rootOf(node("转账", top = 200), node("支付成功", top = 260), node("¥100.00", top = 320))
        assertNull(WeChatExpenseParser().parse(transfer, 1_000_000L))

        val creditCard = rootOf(node("信用卡还款", top = 200), node("支付成功", top = 260), node("¥500.00", top = 320))
        assertNull(AlipayExpenseParser().parse(creditCard, 1_000_000L))

        val normalChat = rootOf(node("示例咖啡测试店", top = 200), node("¥26.50", top = 260))
        assertNull(WeChatExpenseParser().parse(normalChat, 1_000_000L))

        val missingAmount = rootOf(node("支付成功", top = 200), node("商品说明", top = 260))
        assertNull(AlipayExpenseParser().parse(missingAmount, 1_000_000L))
    }
}

class SyncSessionTest {
    @Test
    fun cancelDoesNotModifyExistingData() {
        val existingCats = listOf(
            CategoryItem("c1", "三餐", "餐饮", BillType.EXPENSE, "food", "原有"),
            CategoryItem("c2", "老分类", null, BillType.EXPENSE, "other", "原有"),
        )
        val existingAccs = listOf(AccountItem("微信", "电子钱包", "wechat", "原有"))
        val session = SyncSession(existingCats, existingAccs)
        session.start()
        session.offerCategories(listOf(CategoryItem("new1", "咖啡", "餐饮", BillType.EXPENSE, "food", "手动同步采集")))
        session.offerAccounts(listOf(AccountItem("支付宝", "电子钱包", "alipay", "手动同步采集")))

        val snapshotBefore = existingCats.map { it.copy() }
        session.cancel()
        assertTrue(session.isCancelled)
        assertEquals(snapshotBefore, existingCats)
        assertNull(session.confirmMerge())
        val diff = session.diff()
        assertTrue(diff.addedCategories.isEmpty())
    }

    @Test
    fun confirmMergesAddedAndChangedWithoutDeletingMissing() {
        val existingCats = listOf(
            CategoryItem("c1", "三餐", "餐饮", BillType.EXPENSE, "other", "原有"),
            CategoryItem("c2", "本地独有分类", null, BillType.EXPENSE, "other", "原有"),
        )
        val existingAccs = listOf(AccountItem("老账户", "储蓄卡", "card", "原有"))
        val session = SyncSession(existingCats, existingAccs)
        session.start()
        session.offerCategories(
            listOf(
                CategoryItem("c1new", "三餐", "餐饮", BillType.EXPENSE, "food", "手动同步采集"),
                CategoryItem("c3", "饮料", "餐饮", BillType.EXPENSE, "food", "手动同步采集"),
            )
        )
        val diff = session.diff()
        assertEquals(1, diff.addedCategories.size)
        assertEquals(1, diff.changedCategories.size)
        assertEquals(1, diff.missingCategories.size)
        assertEquals("本地独有分类", diff.missingCategories.first().name)

        val merged = session.confirmMerge()!!
        assertEquals(3, merged.first.size)
        assertTrue("缺失分类必须保留", merged.first.any { it.name == "本地独有分类" })
        assertEquals("food", merged.first.first { it.name == "三餐" }.iconKey)
        assertTrue("缺失账户必须保留", merged.second.any { it.name == "老账户" })

        session.cancel()
        assertTrue(existingCats.size == 2)
    }

    @Test
    fun passwordNodesAreNeverIncludedInTreeText() {
        val root = NodeSnapshot(children = listOf(
            NodeSnapshot(text = "支付密码", children = listOf(NodeSnapshot(text = "123456", isPassword = true))),
            NodeSnapshot(text = "支付成功"),
        ))
        assertFalse(root.allTexts().contains("123456"))
    }
}

class SubmitQueueTest {
    @Test
    fun serialQueueEnforcesThreeSecondSpacing() = runBlocking {
        val clock = AtomicLong(10_000L)
        val startTimes = Collections.synchronizedList(mutableListOf<Long>())
        val runningCount = AtomicLong(0)
        val maxConcurrent = AtomicLong(0)

        val queue = SubmitQueue(
            minIntervalMs = 3000L,
            now = { clock.get() },
            sleep = { ms -> clock.addAndGet(ms) },
        )

        val jobs = (1..5).map {
            async {
                queue.submit {
                    val concurrent = runningCount.incrementAndGet()
                    maxConcurrent.updateAndGet { prev -> maxOf(prev, concurrent) }
                    startTimes.add(clock.get())
                    clock.addAndGet(500)
                    runningCount.decrementAndGet()
                }
            }
        }
        jobs.forEach { it.await() }

        assertEquals(5, startTimes.size)
        assertEquals(1L, maxConcurrent.get())
        for (i in 1 until startTimes.size) {
            assertTrue("相邻提交间隔必须 >= 3000ms: $startTimes", startTimes[i] - startTimes[i - 1] >= 3000L)
        }
        assertEquals(10_000L, startTimes.first())
    }
}

class SyncReaderHardeningTest {
    @Test
    fun billEditorLabelsNeverPolluteCategoriesOrAccounts() {
        val billPage = NodeSnapshot(children = listOf(
            NodeSnapshot(text = "保存", top = 100, bottom = 160),
            NodeSnapshot(text = "再记", top = 100, left = 600, bottom = 160),
            NodeSnapshot(text = "账单标记", top = 300, bottom = 360),
            NodeSnapshot(text = "子分类", top = 400, bottom = 460),
            NodeSnapshot(text = "关闭", top = 500, bottom = 560),
            NodeSnapshot(text = "点此输入金额", top = 600, bottom = 660),
            NodeSnapshot(text = "-", top = 700, bottom = 760),
            NodeSnapshot(text = "+", top = 700, left = 200, bottom = 760),
            NodeSnapshot(text = "#", top = 700, left = 400, bottom = 760),
        ))
        assertFalse(SyncPageReader.looksLikeCategoryPage(billPage))
        assertTrue(SyncPageReader.extractCategories(billPage).isEmpty())

        val noisyCategoryPage = NodeSnapshot(children = listOf(
            NodeSnapshot(text = "分类管理", top = 80, bottom = 140),
            NodeSnapshot(text = "支出", top = 200, bottom = 250, isSelected = true),
            NodeSnapshot(text = "餐饮", top = 400, left = 30, bottom = 450),
            NodeSnapshot(text = "关闭", top = 400, left = 500, bottom = 450),
            NodeSnapshot(text = "再记", top = 600, left = 500, bottom = 650),
            NodeSnapshot(text = "-", top = 600, left = 60, bottom = 650),
            NodeSnapshot(text = "#", top = 600, left = 120, bottom = 650),
        ))
        val extracted = SyncPageReader.extractCategories(noisyCategoryPage)
        assertTrue("分类管理页不应混入关闭/再记/符号", extracted.all { it.name in listOf("餐饮", "三餐") })
    }
}
