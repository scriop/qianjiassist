package com.qianjiassistant.app.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class ServiceRunState(val label: String) {
    PAUSED("已暂停"),
    NEED_ACCESSIBILITY("需要开启无障碍"),
    DISCONNECTED("服务未连接"),
    RUNNING("运行正常"),
}

fun resolveServiceRunState(serviceEnabled: Boolean, accessibilityGranted: Boolean, serviceConnected: Boolean): ServiceRunState = when {
    !serviceEnabled -> ServiceRunState.PAUSED
    !accessibilityGranted -> ServiceRunState.NEED_ACCESSIBILITY
    !serviceConnected -> ServiceRunState.DISCONNECTED
    else -> ServiceRunState.RUNNING
}

data class TodayOverview(val todayCount: Int, val pendingCount: Int)

fun computeTodayOverview(
    records: List<BillRecord>,
    zone: ZoneId = ZoneId.systemDefault(),
    nowMillis: Long = System.currentTimeMillis(),
): TodayOverview {
    val todayDate: LocalDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    var total = 0
    var pending = 0
    for (r in records) {
        val date = Instant.ofEpochMilli(r.timeMillis).atZone(zone).toLocalDate()
        if (date == todayDate) {
            total++
            if (r.status == RecordStatus.PENDING) pending++
        }
    }
    return TodayOverview(todayCount = total, pendingCount = pending)
}
