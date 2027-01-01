package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.IconIndexEntry
import com.qianjiassistant.app.core.IconLibraryMatcher
import com.qianjiassistant.app.core.IconRenderPolicy
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IconMatchingAndPolicyTest {

    private fun loadRealCategoryIndex(): List<IconIndexEntry> {
        val text = File("src/main/assets/icon_indexes/category.json").readText(Charsets.UTF_8)
        val arr = JSONArray(text)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            IconIndexEntry(o.getString("group"), o.getString("name"), o.getString("imageFile"))
        }
    }

    @Test
    fun allKnownFailingCategoryNamesResolveToExistingBuiltinAssets() {
        val entries = loadRealCategoryIndex()
        val failing = listOf(
            "公交地铁", "美妆", "电器数码", "游戏&玩具", "模型", "护肤美妆", "话费网费", "快递费",
            "装修", "医疗类", "补贴", "报销", "股票基金", "退款", "其他还款", "兼职", "理财",
        )
        for (name in failing) {
            val parent = when (name) {
                "补贴", "报销", "股票基金", "退款", "其他还款", "兼职" -> null
                "理财" -> null
                else -> "测试父类"
            }
            val matched = IconLibraryMatcher.categoryIcon(CategoryItem(id = "t", name = name, parentName = parent, type = if (parent == null && name in listOf("补贴", "报销", "股票基金", "退款", "其他还款", "兼职", "理财")) BillType.INCOME else BillType.EXPENSE), entries)
            assertNotNull("expected icon match for $name", matched)
            assertTrue("asset icon file must exist for $name -> $matched", File("src/main/assets/icons/$matched").isFile)
        }
    }

    @Test
    fun knownGroundTruthChildrenFromRealDeviceAllResolveToConcreteIcon() {
        val entries = loadRealCategoryIndex()
        val groundTruth = mapOf(
            "购物" to listOf("美妆", "电器数码", "游戏&玩具", "模型", "护肤美妆"),
            "日常" to listOf("话费网费", "快递费"),
            "交通" to listOf("公交地铁"),
            "育儿" to listOf("医疗类"),
            "住房" to listOf("装修"),
        )
        for ((parent, kids) in groundTruth) {
            for (kid in kids) {
                val candidates = IconLibraryMatcher.categoryIconCandidates(CategoryItem(id = "x", name = kid, parentName = parent), entries)
                val matched = candidates.firstOrNull { File("src/main/assets/icons/$it").isFile }
                assertNotNull("child $parent/$kid should have icon candidate", matched)
            }
        }
    }

    @Test
    fun groupPriorityAvoidsSameNameWrongGroupAndNormalizesNames() {
        val entries = listOf(
            IconIndexEntry("餐饮", "三餐", "meal_food.png"),
            IconIndexEntry("日常", "三餐", "meal_daily.png"),
            IconIndexEntry("交通", "公交", "bus.png"),
        )
        assertEquals("meal_food.png", IconLibraryMatcher.categoryIcon(CategoryItem("1", "三餐", "餐饮"), entries))
        assertEquals("meal_daily.png", IconLibraryMatcher.categoryIcon(CategoryItem("2", "三餐", "日常"), entries))
        assertEquals(IconLibraryMatcher.normalizeName("游戏 & 玩具"), IconLibraryMatcher.normalizeName("游戏＆玩具"))
        assertEquals("ic_cate2_youxi.png", IconLibraryMatcher.categoryIcon(CategoryItem("3", " 游戏 & 玩具 "), entries))
        // 同名仅存在于其他分组时不强行错配给当前分组，而是回退父类图标
        val childOnlyOtherGroup = IconLibraryMatcher.categoryIconCandidates(CategoryItem("4", "三餐", "交通"), entries)
        assertFalse("should not blindly use 餐饮 group 三餐 for 交通 group child when other groups collide", childOnlyOtherGroup.firstOrNull() == "meal_food.png")
    }

    @Test
    fun customCategoryNameDoesNotMisuseExactAliasAndParentFallbackUsed() {
        val entries = listOf(
            IconIndexEntry("购物", "手办", "shouban.png"),
            IconIndexEntry("购物", "购物", "gouwu.png"),
        )
        // Exact alias 模型 -> 手办, but custom name 模型收藏 must not match 模型 alias
        assertEquals("shouban.png", IconLibraryMatcher.categoryIcon(CategoryItem("1", "模型", "购物"), entries))
        val customCandidates = IconLibraryMatcher.categoryIconCandidates(CategoryItem("2", "模型收藏", "购物"), entries)
        assertFalse(customCandidates.contains("shouban.png"))
        assertTrue("parent fallback icon should be in candidates", customCandidates.contains("gouwu.png"))
    }

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun renderPolicyRejectsUniformBackgroundCropsAndDetectsMonochromeSilhouettes() {
        val uniformGrey = IntArray(576) { argb(255, 140, 155, 170) }
        val uniformCorners = IntArray(4) { argb(255, 140, 155, 170) }
        val greyProfile = IconRenderPolicy.analyze(uniformGrey, uniformCorners)
        assertFalse("uniform solid background screenshot crop must be rejected", greyProfile.usable)

        val silhouette = IntArray(576) { i -> if (i % 3 == 0) argb(255, 255, 255, 255) else argb(0, 0, 0, 0) }
        val silhouetteCorners = IntArray(4) { argb(0, 0, 0, 0) }
        val silProfile = IconRenderPolicy.analyze(silhouette, silhouetteCorners)
        assertTrue(silProfile.usable)
        assertTrue("white alpha silhouette on transparent bg is monochrome tintable", silProfile.isMonochromeSilhouette)

        val coloredLogo = IntArray(576) { i -> if (i % 2 == 0) argb(255, 200, 20, 30) else argb(255, 255, 255, 255) }
        val coloredCorners = IntArray(4) { argb(255, 255, 255, 255) }
        val colProfile = IconRenderPolicy.analyze(coloredLogo, coloredCorners)
        assertTrue(colProfile.usable)
        assertFalse("colored logo on opaque background must NOT be monochrome-tinted into a disc", colProfile.isMonochromeSilhouette)
    }

    @Test
    fun stripOuterLightBackgroundRemovesOnlyConnectedWhiteBorderAndKeepsInnerWhite() {
        val w = 10
        val h = 10
        val white = argb(255, 255, 255, 255)
        val red = argb(255, 200, 20, 30)
        val pixels = IntArray(w * h) { white }
        for (y in 3..6) for (x in 3..6) pixels[y * w + x] = red
        pixels[4 * w + 4] = white // interior white highlight enclosed by logo

        val stripped = IconRenderPolicy.stripOuterLightBackground(pixels, w, h)!!
        assertTrue(stripped.removedRatio > 0.5f)
        assertEquals(0, stripped.argb[0] ushr 24)
        assertEquals(0, stripped.argb[w - 1] ushr 24)
        assertEquals(red, stripped.argb[5 * w + 5])
        assertEquals(255, stripped.argb[4 * w + 4] ushr 24)

        val transparentCorners = IntArray(w * h) { red }
        assertEquals(null, IconRenderPolicy.stripOuterLightBackground(transparentCorners, w, h))

        assertTrue(IconRenderPolicy.isAcceptableIconAspect(90, 90))
        assertTrue(IconRenderPolicy.isAcceptableIconAspect(120, 90))
        assertFalse(IconRenderPolicy.isAcceptableIconAspect(120, 44))
    }
}
