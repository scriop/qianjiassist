package com.qianjiassistant.app.core

fun normalizeColorMode(raw: Int): Int = if (raw in 0..2) raw else 0

fun resolveDark(colorMode: Int, systemDark: Boolean): Boolean = when (normalizeColorMode(colorMode)) {
    1 -> false
    2 -> true
    else -> systemDark
}

fun colorModeLabel(colorMode: Int): String = when (normalizeColorMode(colorMode)) {
    1 -> "浅色"
    2 -> "深色"
    else -> "跟随系统"
}
