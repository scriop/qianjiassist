package com.qianjiassistant.app

import com.qianjiassistant.app.core.AboutLegalContent
import com.qianjiassistant.app.core.parseLegalBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutDocFormatTest {

    @Test
    fun legalDocsSplitWithoutLosingText() {
        val docs = listOf(
            Triple("用户协议", AboutLegalContent.userAgreement, 7),
            Triple("免责声明", AboutLegalContent.disclaimer, 6),
            Triple("隐私政策", AboutLegalContent.privacyPolicy, 4),
        )
        for ((name, raw, expectedClauses) in docs) {
            val pairs = parseLegalBlocks(raw)
            val rawBlocks = raw.trim().split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
            assertEquals("$name 块数一致", rawBlocks.size, pairs.size)
            assertTrue(pairs.all { it.first.isNotBlank() && it.second.isNotBlank() })
            assertEquals("概述", pairs.first().first)
            assertEquals(rawBlocks.first(), pairs.first().second)

            var numberedCount = 0
            for (i in rawBlocks.indices) {
                val original = rawBlocks[i]
                val (heading, body) = pairs[i]
                val colonIdx = original.indexOfFirst { it == '：' || it == ':' }
                if (colonIdx > 0 && original.substring(0, colonIdx).matches(Regex("""\d+\..*"""))) {
                    numberedCount++
                    val rawHeading = original.substring(0, colonIdx).trim()
                    assertEquals(rawHeading, heading)
                    assertEquals("$name 冒号后正文逐字一致", original.substring(colonIdx + 1).trim(), body)
                    assertEquals((numberedCount).toString(), heading.substringBefore('.'))
                } else {
                    assertEquals("$name 非编号块原文不丢", original, body)
                }
            }
            assertEquals("$name 编号条款数", expectedClauses, numberedCount)
            assertTrue(numberedCount >= 4)
        }
    }

    @Test
    fun edgeInputsDoNotThrowOrLoseText() {
        assertTrue(parseLegalBlocks("").isEmpty())
        assertTrue(parseLegalBlocks("   \n\n  ").isEmpty())

        val plain = parseLegalBlocks("第一段普通文字\n\n第二段补充文字")
        assertEquals(listOf("概述" to "第一段普通文字", "补充说明" to "第二段补充文字"), plain)

        val noColon = parseLegalBlocks("只有标题没有冒号")
        assertEquals(listOf("概述" to "只有标题没有冒号"), noColon)

        val colonAscii = parseLegalBlocks("1. 英文冒号: 正文内容")
        assertEquals("1. 英文冒号", colonAscii.single().first)
        assertEquals("正文内容", colonAscii.single().second)
    }
}
