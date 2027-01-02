package com.qianjiassistant.app

import com.qianjiassistant.app.core.rules.extractSingleGroupNameForEditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuleGroupNameExtractTest {
    @Test
    fun singleGroupNameTrimsAndExtracts() {
        assertEquals("咖啡与通勤", extractSingleGroupNameForEditor("""  {"schemaVersion":1,"name":"  咖啡与通勤  ","rules":[]} """))
        assertEquals("美食规则", extractSingleGroupNameForEditor("""{"name":"美食规则","rules":[{"keyword":"x"}]}"""))
    }

    @Test
    fun packageOrNonJsonReturnsNull() {
        assertNull(extractSingleGroupNameForEditor("""{"name":"顶层名","groups":[{"name":"A","rules":[]}]}"""))
        assertNull(extractSingleGroupNameForEditor("""[{"name":"A"}]"""))
        assertNull(extractSingleGroupNameForEditor("plain text name: x"))
        assertNull(extractSingleGroupNameForEditor(""))
        assertNull(extractSingleGroupNameForEditor("{broken json"))
    }

    @Test
    fun blankOrMissingNameReturnsNull() {
        assertNull(extractSingleGroupNameForEditor("""{"name":"   ","rules":[]}"""))
        assertNull(extractSingleGroupNameForEditor("""{"name":"","rules":[]}"""))
        assertNull(extractSingleGroupNameForEditor("""{"rules":[]}"""))
    }
}
