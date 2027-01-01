package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.ServiceRunState
import com.qianjiassistant.app.core.computeTodayOverview
import com.qianjiassistant.app.core.resolveServiceRunState
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class HomeOverviewTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun record(id: String, timeMillis: Long, status: RecordStatus) = BillRecord(
        id = id,
        dedupKey = id,
        source = "支付宝",
        type = BillType.EXPENSE,
        amountCents = 100L,
        merchant = "测试商户",
        remark = "测试备注",
        timeMillis = timeMillis,
        status = status,
        updatedAt = timeMillis,
    )

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun todayCountExcludesOtherDaysUsingDeviceZone() {
        val now = at(2026, 12, 30, 10, 0)
        val records = listOf(
            record("a", at(2026, 12, 30, 0, 0), RecordStatus.SUBMITTED),
            record("b", at(2026, 12, 30, 9, 59), RecordStatus.PENDING),
            record("c", at(2026, 12, 29, 23, 59), RecordStatus.PENDING),
            record("d", at(2026, 12, 31, 0, 1), RecordStatus.PENDING),
        )
        val overview = computeTodayOverview(records, zone, now)
        assertEquals(2, overview.todayCount)
    }

    @Test
    fun pendingCountOnlyCountsTodayPending() {
        val now = at(2026, 12, 30, 12, 0)
        val records = listOf(
            record("p1", at(2026, 12, 30, 8, 0), RecordStatus.PENDING),
            record("p2", at(2026, 12, 30, 11, 30), RecordStatus.PENDING),
            record("s1", at(2026, 12, 30, 9, 0), RecordStatus.SUBMITTED),
            record("i1", at(2026, 12, 30, 9, 30), RecordStatus.IGNORED),
            record("oldP", at(2026, 12, 29, 15, 0), RecordStatus.PENDING),
        )
        val overview = computeTodayOverview(records, zone, now)
        assertEquals(4, overview.todayCount)
        assertEquals(2, overview.pendingCount)
        assertEquals(0, computeTodayOverview(emptyList(), zone, now).todayCount)
    }

    @Test
    fun fourServiceRunStatesResolvedInPriorityOrder() {
        assertEquals(ServiceRunState.PAUSED, resolveServiceRunState(false, false, false))
        assertEquals(ServiceRunState.PAUSED, resolveServiceRunState(false, true, true))
        assertEquals("已暂停", ServiceRunState.PAUSED.label)
        assertEquals(ServiceRunState.NEED_ACCESSIBILITY, resolveServiceRunState(true, false, false))
        assertEquals("需要开启无障碍", ServiceRunState.NEED_ACCESSIBILITY.label)
        assertEquals(ServiceRunState.DISCONNECTED, resolveServiceRunState(true, true, false))
        assertEquals("服务未连接", ServiceRunState.DISCONNECTED.label)
        assertEquals(ServiceRunState.RUNNING, resolveServiceRunState(true, true, true))
        assertEquals("运行正常", ServiceRunState.RUNNING.label)
    }
}
