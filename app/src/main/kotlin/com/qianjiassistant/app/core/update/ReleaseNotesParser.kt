package com.qianjiassistant.app.core.update

data class ReleaseNoteSection(
    val title: String?,
    val items: List<String>,
)

object ReleaseNotesParser {
    private val commentRegex = Regex("<!--[\\s\\S]*?-->")
    private val dateRegex = Regex("<!--\\s*date:\\s*(\\d{4}-\\d{2}-\\d{2})\\s*-->")

    fun stripComments(markdown: String): String =
        commentRegex.replace(markdown, "").replace(Regex("\n{3,}"), "\n\n").trim()

    fun extractDate(markdown: String): String? = dateRegex.find(markdown)?.groupValues?.get(1)

    fun parse(markdown: String): List<ReleaseNoteSection> {
        val clean = stripComments(markdown)
        val out = ArrayList<ReleaseNoteSection>()
        var title: String? = null
        var items = ArrayList<String>()

        fun flush() {
            if (items.isNotEmpty()) out.add(ReleaseNoteSection(title, items.toList()))
            items = ArrayList()
        }

        for (rawLine in clean.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.length > 4 && line.startsWith("**") && line.endsWith("**") -> {
                    flush()
                    title = line.removePrefix("**").removeSuffix("**").trim().ifBlank { null }
                }
                line.startsWith("- ") -> {
                    val item = line.removePrefix("- ").trim()
                    if (item.isNotEmpty()) items.add(item)
                }
            }
        }
        flush()
        return out
    }
}
