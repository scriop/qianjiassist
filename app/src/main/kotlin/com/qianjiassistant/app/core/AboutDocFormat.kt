package com.qianjiassistant.app.core

private val blockSplitRegex = Regex("\n\\s*\n")
private val numberedClauseRegex = Regex("""^(\d+\.\s*[^：:\n]{1,26})[：:]\s*([\s\S]+)$""")

fun parseLegalBlocks(raw: String): List<Pair<String, String>> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return emptyList()
    val blocks = trimmed.split(blockSplitRegex).map { it.trim() }.filter { it.isNotEmpty() }
    var sawUnmatched = false
    return blocks.map { block ->
        val match = numberedClauseRegex.matchEntire(block)
        if (match != null) {
            match.groupValues[1].trim() to match.groupValues[2].trim()
        } else {
            val heading = if (!sawUnmatched) {
                sawUnmatched = true
                "概述"
            } else {
                "补充说明"
            }
            heading to block
        }
    }
}
