package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.PayPassGate
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.WindowMergeScheduler
import com.qianjiassistant.app.data.parseBillRecordsJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class PaySpeedPipelineTest {

    private val key = "微信|42"

    @Test
    fun burstEventsDoNotResetFirstTimerCountdown() {
        val s = WindowMergeScheduler(firstDelayMs = 50L, contentDelayMs = 60L)
        val d0 = s.onEvent(key, isWindowStateChanged = true, nowMs = 1_000L)
        assertEquals(50L, d0)
        for (t in 1_010L..1_049L step 5L) {
            assertNull(s.onEvent(key, isWindowStateChanged = false, nowMs = t))
        }
        assertEquals("高频事件不得把首趟倒计时往后推", 1_050L, s.peekState(key)!!.timerDeadlineMs)
        assertNotNull(s.onTimerFired(key, nowMs = 1_050L))
        assertNull(s.onTimerFired(key, nowMs = 1_050L))
    }

    @Test
    fun runningDirtyCoalescesIntoSingleFollowUpInsteadOfUnboundedBacklog() {
        val s = WindowMergeScheduler()
        assertNotNull(s.onEvent(key, true, 100L))
        assertNotNull(s.onTimerFired(key, 150L))
        assertTrue(s.peekState(key)?.running == true)

        for (i in 1..40) {
            assertNull(s.onEvent(key, false, 150L + i))
        }
        assertTrue(s.peekState(key)!!.dirty)

        val rej1 = s.onRejectedOutcome(key, nowMs = 200L)
        assertEquals(120L, rej1.retryDelayMs)
        assertFalse(rej1.shouldPrompt)
        val deadline = s.peekState(key)!!.timerDeadlineMs
        for (i in 1..30) {
            assertNull(s.onEvent(key, false, 210L + i))
        }
        assertEquals("重试定时器已排好时新事件也不得重排计时器", deadline, s.peekState(key)!!.timerDeadlineMs)

        val nextTicket = s.onTimerFired(key, 320L)
        assertNotNull(nextTicket)
        assertNull("同一时刻最多一个执行中的票，不得堆积多趟", s.onTimerFired(key, 320L))

        // 模拟后台票据被过期丢弃，dirty 只触发一次补跑
        s.onEvent(key, false, 330L)
        val follow = s.onPassDropped(key)
        assertTrue(follow)
        assertFalse("dirty 已被消费，不得反复补跑", s.onPassDropped(key))
    }

    @Test
    fun rejectedRetriesBoundedAndCancelledOnParsedOrListWithoutFurtherAnalyze() {
        val s = WindowMergeScheduler(retryIntervalMs = 120L, retryBudgetMs = 1_200L)
        var t = 1_000L
        s.onEvent(key, true, t)
        s.onTimerFired(key, t + 50L)
        val d = s.onRejectedOutcome(key, t + 100L)
        assertEquals(120L, d.retryDelayMs)

        // 模拟 Parsed 到来取消后续重试
        val hadTimer = s.onTerminalOutcome(key, suppressMoreUntilWindowChange = true)
        assertTrue(hadTimer)
        assertNull(s.onTimerFired(key, t + 500L))
        assertNull("Parsed 后同页普通内容变化不再触发 analyze", s.onEvent(key, false, t + 600L))
        assertNotNull("窗口状态真正变化后允许新一笔识别", s.onEvent(key, true, t + 700L))

        // 独立重试验证预算窗口内 ~120ms 重试、超过 1200ms 预算触发兜底提示一次
        val k2 = "支付宝|7"
        s.onEvent(k2, true, 5_000L)
        s.onTimerFired(k2, 5_050L)
        var time = 5_060L
        var prompts = 0
        var retries = 0
        while (true) {
            val r = s.onRejectedOutcome(k2, time)
            if (r.retryDelayMs != null) {
                retries++
                assertEquals(120L, r.retryDelayMs)
                val ticket = s.onTimerFired(k2, time + (r.retryDelayMs ?: 0L))
                assertNotNull(ticket)
                time += (r.retryDelayMs ?: 0L)
                assertTrue("重试预算必须在有限窗口内结束", time < 8_000L)
            } else {
                assertTrue(r.shouldPrompt)
                prompts++
                break
            }
        }
        assertTrue(retries >= 8 && retries <= 11)
        assertEquals(1, prompts)
        assertNull(s.onTimerFired(k2, time + 120L))
    }

    @Test
    fun terminalListSilentCancelsPendingRetryTimer() {
        val s = WindowMergeScheduler()
        s.onEvent(key, true, 0L)
        s.onTimerFired(key, 50L)
        val r = s.onRejectedOutcome(key, 60L)
        assertEquals(120L, r.retryDelayMs)
        assertTrue(s.hasPendingTimerForTest(key))
        assertTrue(s.onTerminalOutcome(key, suppressMoreUntilWindowChange = false))
        assertNull(s.onTimerFired(key, 180L))
    }

    private fun WindowMergeScheduler.hasPendingTimerForTest(k: String) = peekState(k)?.timerPending == true

    @Test
    fun staleSlowPassResultDiscardedWhenWindowSwitchedOrLeftApp() {
        assertTrue(PayPassGate.shouldDeliver(5L, 5L, 2L, 2L, true, true))
        assertFalse("窗口切到 B 导致 windowStateSeq 变化时慢结果必须丢弃", PayPassGate.shouldDeliver(5L, 5L, 1L, 2L, true, true))
        assertFalse("窗口离开/被取消导致 generation 变化时丢弃", PayPassGate.shouldDeliver(5L, 6L, 2L, 2L, true, true))
        assertFalse("离开微信/支付宝到桌面或别的 App 时丢弃", PayPassGate.shouldDeliver(5L, 5L, 2L, 2L, false, true))
        assertFalse("目标窗口已销毁时丢弃", PayPassGate.shouldDeliver(5L, 5L, 2L, 2L, true, false))
    }

    private fun makeRec(id: String, amt: Long, ts: Long, status: RecordStatus = RecordStatus.PENDING) = BillRecord(
        id = id, dedupKey = "dk-$id-$amt", source = "微信", amountCents = amt, merchant = "测试商户$id",
        remark = "备注$id", orderNo = "order-$id", timeMillis = ts, status = status, categoryPath = "餐饮/::/三餐",
        accountName = "零钱", bookName = "日常账本",
    )

    @Test
    fun asyncPersistenceCoalescesWritesAndFlushMatchesReloadedDisk() {
        val disk = AtomicReference<String>("[]")
        val sinkCalls = AtomicInteger(0)
        val memory = ArrayList<BillRecord>()
        val writer = com.qianjiassistant.app.data.RecordsPersistenceWriter(
            debounceMs = 150L,
            maxCoalesceWaitMs = 600L,
            latestListProvider = { synchronized(memory) { memory.toList() } },
            sink = { json ->
                sinkCalls.incrementAndGet()
                Thread.sleep(10L)
                disk.set(json)
            },
        )
        try {
            for (i in 1..12) {
                synchronized(memory) { memory.add(0, makeRec("r$i", 1000L + i, 100_000L + i)) }
                writer.onRecordsChanged()
            }
            assertEquals(12, memory.size)
            assertTrue(writer.flushBlocking(2_000L))
            val reloaded = parseBillRecordsJson(disk.get())
            assertEquals(12, reloaded.size)
            assertEquals(memory.map { it.id }.toSet(), reloaded.map { it.id }.toSet())
            assertEquals(memory.map { it.amountCents }.toSet(), reloaded.map { it.amountCents }.toSet())
            assertTrue("12 次连续变更应防抖合并写，不能写满 12 次", sinkCalls.get() <= 4)
        } finally {
            writer.close()
        }
    }

    @Test
    fun interleavedAddUpdateRemoveNeverOverwrittenByOlderSnapshotOnDisk() {
        val disk = AtomicReference<String>("[]")
        val memory = ArrayList<BillRecord>()
        val writer = com.qianjiassistant.app.data.RecordsPersistenceWriter(
            debounceMs = 80L,
            maxCoalesceWaitMs = 250L,
            latestListProvider = { synchronized(memory) { memory.toList() } },
            sink = { json -> Thread.sleep(15L); disk.set(json) },
        )
        try {
            for (round in 0 until 12) {
                val id = "item$round"
                synchronized(memory) { memory.add(0, makeRec(id, 500L + round, 50_000L - round)) }
                writer.onRecordsChanged()
                synchronized(memory) { memory.replaceAll { if (it.id == id) it.copy(amountCents = 9000L + round, remark = "更新后$round") else it } }
                writer.onRecordsChanged()
                if (round % 2 == 0) {
                    synchronized(memory) { memory.removeAll { it.id == "item${maxOf(0, round - 2)}" } }
                    writer.onRecordsChanged()
                }
                Thread.sleep(25L)
            }
            assertTrue(writer.flushBlocking(2_000L))
            val diskArr = org.json.JSONArray(disk.get())
            val rawIds = (0 until diskArr.length()).map { diskArr.getJSONObject(it).getString("id") }
            assertEquals("落盘 JSON 顺序应与当前最新内存一致，不被旧快照覆盖", memory.map { it.id }, rawIds)
            val fromDisk = parseBillRecordsJson(disk.get())
            assertEquals(memory.size, fromDisk.size)
            val memById = memory.associateBy { it.id }
            for (r in fromDisk) {
                val expected = requireNotNull(memById[r.id])
                assertEquals(expected.amountCents, r.amountCents)
                assertEquals(expected.remark, r.remark)
                assertEquals(expected.status, r.status)
            }
        } finally {
            writer.close()
        }
    }

    @Test
    fun addRecordSourceHasNoSyncCommitAndConfigTimeoutIs10KeepingViewClicked() {
        val storeSrc = File("src/main/kotlin/com/qianjiassistant/app/data/LocalStore.kt").readText(Charsets.UTF_8)
        val addStart = storeSrc.indexOf("fun addRecord(")
        assertTrue(addStart >= 0)
        val nextFun = storeSrc.indexOf("\n    fun ", addStart + 10)
        val body = storeSrc.substring(addStart, if (nextFun > addStart) nextFun else addStart + 600)
        assertFalse("addRecord 不得再同步 commit 刷盘: $body", body.contains("commit = true") || body.contains("persistRecords("))
        assertTrue(body.contains("scheduleRecordsPersist()"))

        for (p in listOf("src/main/res/xml/accessibility_service_config.xml", "src/debug/res/xml/accessibility_service_config.xml")) {
            val xml = File(p).readText(Charsets.UTF_8)
            assertTrue(xml.contains("android:notificationTimeout=\"10\""))
            assertTrue(xml.contains("typeViewClicked"))
        }
    }
}
