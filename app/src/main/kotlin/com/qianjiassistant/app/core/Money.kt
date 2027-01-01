package com.qianjiassistant.app.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

object Money {
    private val singleRegex = Regex("""^\d+(?:\.\d{1,2})?$""")
    private val expressionRegex = Regex("""^(\d+(?:\.\d{1,2})?)\s*([+-])\s*(\d+(?:\.\d{1,2})?)$""")
    const val MAX_CENTS: Long = 100_000_000L

    fun parseToCents(raw: String): Long? {
        val value = raw.trim().replace("¥", "").replace("￥", "").replace(",", "")
        val single = singleRegex.matchEntire(value)
        if (single != null) return toCentsOrNull(BigDecimal(value))
        val expr = expressionRegex.matchEntire(value) ?: return null
        val left = toCentsOrNull(BigDecimal(expr.groupValues[1])) ?: return null
        val right = toCentsOrNull(BigDecimal(expr.groupValues[3])) ?: return null
        return if (expr.groupValues[2] == "+") left + right else left - right
    }

    private fun toCentsOrNull(amount: BigDecimal): Long? {
        return try {
            amount.setScale(2, RoundingMode.UNNECESSARY).multiply(BigDecimal(100)).longValueExact()
        } catch (_: ArithmeticException) {
            null
        }
    }

    fun isValidBillAmountCents(cents: Long?): Boolean =
        cents != null && cents > 0 && cents <= MAX_CENTS

    fun centsToString(cents: Long): String {
        val scaled = BigDecimal(cents).divide(BigDecimal(100)).stripTrailingZeros()
        return scaled.toPlainString()
    }

    fun formatDisplay(cents: Long): String =
        BigDecimal(cents).divide(BigDecimal(100)).setScale(2).toPlainString()

    fun applyKeypad(current: String, key: String, fresh: Boolean): String {
        if (key == "backspace") return if (fresh) current else current.dropLast(1)
        val base = if (fresh && key != "+" && key != "-" && current.isNotEmpty()) "" else current
        return when (key) {
            "." -> if (base.isEmpty()) "0." else if (base.last() == '.') base else "$base."
            "+", "-" -> {
                val trimmed = base.trimEnd()
                if (trimmed.isEmpty() || trimmed.last() in "+-.") trimmed else "$trimmed$key"
            }
            else -> {
                val tail = base.substringAfterLast('+').substringAfterLast('-')
                val decimals = tail.substringAfter('.', "").length
                if (base.length >= 12 || (tail.contains('.') && decimals >= 2)) base else base + key
            }
        }
    }
}
