package com.qianjiassistant.app

import com.qianjiassistant.app.core.IconRenderPolicy
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.sync.QianjiNavPlanner
import com.qianjiassistant.app.core.sync.QianjiNavTarget
import com.qianjiassistant.app.core.sync.SyncCommand
import com.qianjiassistant.app.core.sync.SyncObservation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DarkCropAndBookNavTest {
    @Test
    fun darkScreenshotCropStripsDarkBackgroundAndDropsNeighborFragmentOutsideBbox() {
        val w = 72
        val h = 72
        fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
        val bg = argb(255, 26, 26, 26)
        val glyph = argb(255, 170, 170, 170)
        val frag = argb(255, 91, 91, 91)
        val pixels = IntArray(w * h) { bg }
        for (y in 10..57) for (x in 12..50) pixels[y * w + x] = glyph
        for (y in 62..70) for (x in 62..70) pixels[y * w + x] = frag

        val stripped = IconRenderPolicy.stripOuterLightBackground(pixels, w, h)
        assertNotNull(stripped)
        val s = stripped!!
        assertTrue(s.outWidth > 0 && s.outHeight > 0)
        assertTrue("crop tighter than full canvas", s.outWidth < 72 || s.outHeight < 72)
        assertEquals(0, s.argb[s.cropTop * w + s.cropLeft] ushr 24)

        val samples = IntArray(24 * 24)
        var idx = 0
        for (gy in 0 until 24) {
            val y = s.cropTop + ((gy + 0.5) * s.outHeight / 24).toInt().coerceIn(0, s.outHeight - 1)
            for (gx in 0 until 24) {
                val x = s.cropLeft + ((gx + 0.5) * s.outWidth / 24).toInt().coerceIn(0, s.outWidth - 1)
                samples[idx++] = s.argb[y * w + x]
            }
        }
        val corners = intArrayOf(
            s.argb[s.cropTop * w + s.cropLeft],
            s.argb[s.cropTop * w + (s.cropLeft + s.outWidth - 1)],
            s.argb[(s.cropTop + s.outHeight - 1) * w + s.cropLeft],
            s.argb[(s.cropTop + s.outHeight - 1) * w + (s.cropLeft + s.outWidth - 1)],
        )
        val profile = IconRenderPolicy.analyze(samples, corners)
        assertTrue("cropped glyph should be usable", profile.usable)
        assertTrue("dark-bg grey glyph should become tintable silhouette", profile.isMonochromeSilhouette)
    }

    @Test
    fun bookPlannerSkipsAddbillSchemeRetryLoopWhenAlreadyOnCategoryManagePage() {
        val nav = QianjiNavPlanner()
        nav.reset(QianjiNavTarget.BOOKS)
        val root = NodeSnapshot(
            viewId = "com.mutangtech.qianji:id/manage_category_recyclerview",
            left = 0, top = 300, right = 1440, bottom = 2800, isVisibleToUser = true,
        )
        var t = 1_000_000L
        var firstMainAt: Long? = null
        var uriCount = 0
        repeat(40) {
            t += 150L
            val obs = SyncObservation(
                packageName = "com.mutangtech.qianji",
                root = root,
                timestampMs = t,
                screenW = 1440,
                screenH = 3200,
                activityClassName = "com.mutangtech.qianji.ui.category.manage.CategoryManageActivity",
            )
            val step = nav.step(obs)
            if (step is com.qianjiassistant.app.core.sync.QianjiNavStep.Run) {
                for (c in step.commands) {
                    if (c is SyncCommand.OpenUri) uriCount++
                    if (c == SyncCommand.LaunchMainActivityDirect && firstMainAt == null) firstMainAt = t
                }
            }
        }
        assertEquals("must not retry addbill scheme loop on CategoryManageActivity", 0, uriCount)
        assertNotNull(firstMainAt)
        assertTrue("fallback main launch should happen within ~600ms instead of >7s", firstMainAt!! - 1_000_000L < 600L)
        assertFalse(false)
    }
}
