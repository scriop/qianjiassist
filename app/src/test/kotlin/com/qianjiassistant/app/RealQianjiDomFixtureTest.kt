package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.sync.QianjiExtractors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

class RealQianjiDomFixtureTest {

    private fun parseFixture(): NodeSnapshot {
        val xml = java.io.File("src/test/resources/fixtures/qj_category_manage_real_sample.xml").readBytes()
        val factory = DocumentBuilderFactory.newInstance()
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml))
        fun conv(el: org.w3c.dom.Element): NodeSnapshot {
            val nums = Regex("""\d+""").findAll(el.getAttribute("bounds")).map { it.value.toInt() }.toList()
            val rid = el.getAttribute("resource-id")
            val kids = ArrayList<NodeSnapshot>()
            val nl = el.childNodes
            for (i in 0 until nl.length) {
                val n = nl.item(i)
                if (n is org.w3c.dom.Element && n.tagName == "node") kids.add(conv(n))
            }
            return NodeSnapshot(
                text = el.getAttribute("text"),
                desc = el.getAttribute("content-desc"),
                viewId = rid,
                left = nums.getOrElse(0) { 0 },
                top = nums.getOrElse(1) { 0 },
                right = nums.getOrElse(2) { 0 },
                bottom = nums.getOrElse(3) { 0 },
                isSelected = el.getAttribute("selected") == "true",
                isChecked = el.getAttribute("checked") == "true",
                isClickable = el.getAttribute("clickable") == "true",
                isScrollable = el.getAttribute("scrollable") == "true",
                children = kids,
                isVisibleToUser = el.getAttribute("visible-to-user").let { if (it.isBlank()) true else it == "true" },
            )
        }
        val rootEl = doc.documentElement
        return NodeSnapshot(children = (0 until rootEl.childNodes.length).mapNotNull { i ->
            val n = rootEl.childNodes.item(i)
            if (n is org.w3c.dom.Element && n.tagName == "node") conv(n) else null
        })
    }

    @Test
    fun realDeviceQianjiDomParsesExpandedTrafficChildrenAndInnerIconBoxes() {
        val root = parseFixture()
        val (parents, _) = QianjiExtractors.extractCategories(root, BillType.EXPENSE, 3200, 1440)
        assertTrue("real titles found, got ${parents.map { it.label }}", parents.size >= 5)
        assertEquals("餐饮", parents[0].label)

        val traffic = parents.firstOrNull { it.label == "交通" }
        assertTrue("交通 row present in real DOM", traffic != null)
        traffic!!
        assertTrue("交通 is expanded in real DOM (arrow desc stays 展开二级分类 even when expanded)", traffic.alreadyExpanded)
        assertTrue(traffic.hasArrowNode)
        assertEquals(listOf("打车", "火车", "飞机", "公交地铁", "自行车", "过路费"), traffic.children.map { it.name })
        assertTrue("所有二级子类 parentName 绑定到交通", traffic.children.all { it.parentName == "交通" })
        assertFalse("添加子类 cell excluded", traffic.children.any { it.name.startsWith("添加") })

        for (p in parents) {
            val box = p.iconBox
            assertTrue("parent ${p.label} inner icon box size expected ~72px, got ${box?.w}x${box?.h}", box == null || (box.w in 50..130 && box.h in 50..130))
        }
        val kidBox = traffic.childIconBoxes["公交地铁"]
        assertTrue("child 公交地铁 inner icon box expected ~72px, got ${kidBox?.w}x${kidBox?.h}", kidBox != null && kidBox.w in 50..130)

        // Off-screen or bottom-edge arrows: arrowTarget is only non-null inside safe band, hasArrowNode remains true
        for (p in parents) {
            if (p.arrowTarget != null) {
                assertTrue(p.arrowTarget.cy in 380..3080)
            }
            if (p.arrowTarget == null) {
                assertFalse("arrowTarget null must never fabricate alreadyExpanded", p.alreadyExpanded)
            }
        }
    }
}
