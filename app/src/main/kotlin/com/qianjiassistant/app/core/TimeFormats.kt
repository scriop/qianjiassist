package com.qianjiassistant.app.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

object TimeFormats {
    private val strictPattern = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$""")
    private val formatter: DateTimeFormatter = DateTimeFormatter
        .ofPattern("uuuu-MM-dd HH:mm:ss")
        .withResolverStyle(ResolverStyle.STRICT)

    fun isValidBillTime(value: String): Boolean {
        if (!strictPattern.matches(value)) return false
        return try {
            LocalDateTime.parse(value, formatter)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun format(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .format(LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zone))

    fun minuteKey(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .format(LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zone))

    fun parsePageTime(raw: String, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val value = raw.trim()
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
        val numericDate = Regex("""(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})日?\s*(\d{1,2}):(\d{2})(?::(\d{2}))?""").find(value)
        if (numericDate != null) {
            val g = numericDate.groupValues
            return try {
                LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toIntOrNull() ?: 0)
                    .atZone(zone).toInstant().toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
        val candidates = listOf(
            "yyyy-MM-dd HH:mm:ss" to value,
            "yyyy-MM-dd HH:mm" to value,
            "yyyy年MM月dd日 HH:mm:ss" to value,
            "yyyy年MM月dd日 HH:mm" to value,
        )
        for ((pattern, text) in candidates) {
            try {
                val parsed = LocalDateTime.parse(text, DateTimeFormatter.ofPattern(pattern))
                return parsed.atZone(zone).toInstant().toEpochMilli()
            } catch (_: Exception) {
            }
        }
        try {
            val today = LocalDate.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd"))
            return today.atTime(0, 0).atZone(zone).toInstant().toEpochMilli()
        } catch (_: Exception) {
        }
        val hm = Regex("""^(?:今天\s*)?(\d{1,2}):(\d{2})(?::(\d{2}))?$""").find(value)
        if (hm != null) {
            val (h, m) = hm.destructured
            return try {
                now.toLocalDate().atTime(h.toInt(), m.toInt(), hm.groupValues[3].toIntOrNull() ?: 0)
                    .atZone(zone).toInstant().toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
        return null
    }
}
