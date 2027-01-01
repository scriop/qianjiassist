package com.qianjiassistant.app

import com.qianjiassistant.app.core.sync.AutoSyncMachine
import com.qianjiassistant.app.core.sync.AutoSyncState
import com.qianjiassistant.app.core.sync.OverlayBox
import com.qianjiassistant.app.core.sync.OverlayPoint
import com.qianjiassistant.app.core.sync.SyncOverlayAvoidance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncOverlayAvoidanceTest {
    private val barW = 192
    private val barH = 48

    private fun assertLegalAndClear(pt: OverlayPoint, safe: OverlayBox, target: OverlayBox, margin: Int, barWidth: Int = barW, barHeight: Int = barH) {
        assertTrue("x in safe: $pt safe=$safe", pt.x >= safe.left)
        assertTrue("right in safe: $pt safe=$safe", pt.x + barWidth <= safe.right)
        assertTrue("y in safe: $pt safe=$safe", pt.y >= safe.top)
        assertTrue("bottom in safe: $pt safe=$safe", pt.y + barHeight <= safe.bottom)
        val box = OverlayBox(pt.x, pt.y, pt.x + barWidth, pt.y + barHeight)
        assertFalse("bar $box intersects inflated target ${target.inflated(margin)}", box.intersects(target.inflated(margin)))
    }

    @Test
    fun nonIntersectingTargetReturnsCurrentWithoutMoveAndResultIsIdempotent() {
        val safe = OverlayBox(24, 128, 1416, 3090)
        val margin = 15
        val current = OverlayBox(624, 2900, 624 + barW, 2900 + barH)
        val farTarget = OverlayBox(100, 500, 420, 560)
        val result = SyncOverlayAvoidance.chooseAvoidancePosition(current, farTarget, barW, barH, safe, margin)
        assertEquals(OverlayPoint(current.left, current.top), result)

        val hitTarget = OverlayBox(600, 2890, 860, 2960)
        val moved = SyncOverlayAvoidance.chooseAvoidancePosition(current, hitTarget, barW, barH, safe, margin)
        assertTrue(moved != OverlayPoint(current.left, current.top))
        val movedBar = OverlayBox(moved.x, moved.y, moved.x + barW, moved.y + barH)
        val again = SyncOverlayAvoidance.chooseAvoidancePosition(movedBar, hitTarget, barW, barH, safe, margin)
        assertEquals(moved, again)
    }

    @Test
    fun manyTargetPositionsAcrossScreenSizesAndNonZeroInsetsStayLegalAndClear() {
        val safes = listOf(
            OverlayBox(16, 112, 1264, 2750),
            OverlayBox(24, 128, 1416, 3090),
            OverlayBox(60, 180, 1380, 2980),
        )
        val margin = 15
        for (safe in safes) {
            val sx = safe.left + (safe.width - barW) / 2
            val targets = listOf(
                OverlayBox(safe.left + (safe.width - 260) / 2, safe.bottom - 220, safe.left + (safe.width + 260) / 2, safe.bottom - 160),
                OverlayBox(safe.left + 30, safe.top + (safe.height - 100) / 2, safe.left + 310, safe.top + (safe.height - 100) / 2 + 60),
                OverlayBox(safe.right - 320, safe.top + 500, safe.right - 20, safe.top + 560),
                OverlayBox(safe.left + (safe.width - 220) / 2, safe.top + 20, safe.left + (safe.width + 220) / 2, safe.top + 80),
                OverlayBox(safe.left, safe.top + 300, safe.left + 120, safe.top + 360),
                OverlayBox(safe.right - 120, safe.top + 700, safe.right, safe.top + 760),
                OverlayBox(safe.left + 10, safe.top + (safe.height - 140) / 2, safe.right - 10, safe.top + (safe.height - 140) / 2 + 60),
                OverlayBox(safe.left + 10, safe.bottom - 200, safe.right - 10, safe.bottom - 140),
                OverlayBox(safe.left + 10, safe.top + 10, safe.right - 10, safe.top + 90),
            )
            val currentStarts = listOf(
                OverlayBox(sx, safe.bottom - barH - 260, sx + barW, safe.bottom - 260),
                OverlayBox(safe.left + 10, safe.top + 400, safe.left + 10 + barW, safe.top + 400 + barH),
            )
            for (t in targets) {
                for (c in currentStarts) {
                    val out = SyncOverlayAvoidance.chooseAvoidancePosition(c, t, barW, barH, safe, margin)
                    assertLegalAndClear(out, safe, t, margin)
                }
            }
        }
    }

    @Test
    fun nearestCandidateChosenAndClampedOverlapRejected() {
        val safe = OverlayBox(20, 120, 1420, 3090)
        val margin = 15
        val target = OverlayBox(500, 2800, 900, 2860)
        val current = OverlayBox(480, 2780, 480 + barW, 2780 + barH)
        val expectedAbove = SyncOverlayAvoidance.clampOverlayTopLeft(OverlayPoint(480, 2800 - barH - margin), barW, barH, safe)
        assertEquals(expectedAbove, SyncOverlayAvoidance.chooseAvoidancePosition(current, target, barW, barH, safe, margin))

        val edgeTarget = OverlayBox(safe.left, 1500, safe.left + 260, 1560)
        val edgeCurrent = OverlayBox(safe.left + 20, 1505, safe.left + 20 + barW, 1505 + barH)
        val out = SyncOverlayAvoidance.chooseAvoidancePosition(edgeCurrent, edgeTarget, barW, barH, safe, margin)
        assertLegalAndClear(out, safe, edgeTarget, margin)
    }

    @Test
    fun paramAndScreenCoordinateConversionHandlesNonZeroOriginOffset() {
        val curParamX = 140
        val curParamY = 900
        val curScreenX = 120
        val curScreenY = 960
        val out = SyncOverlayAvoidance.paramTopLeftForScreenTopLeft(curParamX, curParamY, curScreenX, curScreenY, 300, 1500)
        assertEquals(OverlayPoint(320, 1440), out)
        assertEquals(300, curScreenX + (out.x - curParamX))
        assertEquals(1500, curScreenY + (out.y - curParamY))
    }

    @Test
    fun modeSwitchKeepsCenterAndHeightAndClampsInsideSafeArea() {
        val safe = OverlayBox(24, 128, 1416, 3090)
        val oldX = 600
        val oldY = 2850
        val compact = SyncOverlayAvoidance.centeredTopLeftWithin(oldX, oldY, 192, 48, 104, 48, safe)
        assertEquals(oldX + 96 - 52, compact.x)
        assertEquals(oldY, compact.y)
        assertEquals(oldX + 96, compact.x + 104 / 2)
        assertEquals(oldY + 24, compact.y + 24)

        val expandedBack = SyncOverlayAvoidance.centeredTopLeftWithin(compact.x, compact.y, 104, 48, 192, 48, safe)
        assertEquals(OverlayPoint(oldX, oldY), expandedBack)

        val slim154 = SyncOverlayAvoidance.centeredTopLeftWithin(oldX, oldY, 154, 48, 104, 48, safe)
        assertEquals(oldX + 25, slim154.x)
        assertEquals(oldX + 77, slim154.x + 52)

        val nearRight = SyncOverlayAvoidance.centeredTopLeftWithin(safe.right - 192, oldY, 192, 48, 104, 48, safe)
        assertTrue(nearRight.x >= safe.left)
        assertTrue(nearRight.x + 104 <= safe.right)
        assertEquals(oldY, nearRight.y)

        val paramShiftSafe = SyncOverlayAvoidance.shiftSafeAreaToParamOrigin(safe, 20, -40)
        val shifted = SyncOverlayAvoidance.centeredTopLeftWithin(600 + 20, oldY - 40, 192, 48, 104, 48, paramShiftSafe)
        assertEquals(compact.x + 20, shifted.x)
        assertEquals(compact.y - 40, shifted.y)
    }

    @Test
    fun overlayProgressLabelAndMachineLabelsMatchContract() {
        assertEquals("3/14", SyncOverlayAvoidance.overlayProgressLabel(AutoSyncState.EXPENSE_PARENTS, 3, 14, 99, 5, 6, 80))
        assertEquals("5/5", SyncOverlayAvoidance.overlayProgressLabel(AutoSyncState.INCOME_PARENTS, 5, 4, 99, 5, 6, 80))
        assertEquals("32", SyncOverlayAvoidance.overlayProgressLabel(AutoSyncState.EXPENSE_CHILDREN, 3, 14, 32, 5, 6, 80))
        assertEquals("41", SyncOverlayAvoidance.overlayProgressLabel(AutoSyncState.INCOME_CHILDREN, 5, 12, 41, 5, 6, 80))
        assertEquals("5", SyncOverlayAvoidance.overlayProgressLabel(AutoSyncState.BOOKS, 0, 0, 0, 5, 6, 80))
        assertEquals("6", SyncOverlayAvoidance.overlayProgressLabel(AutoSyncState.ACCOUNTS, 0, 0, 0, 5, 6, 80))
        assertEquals("完成", SyncOverlayAvoidance.overlayProgressLabel(AutoSyncState.PREVIEW, 0, 0, 0, 5, 6, 80))
        assertEquals("17", SyncOverlayAvoidance.overlayProgressLabel(AutoSyncState.IDLE, 0, 0, 0, 5, 6, 17))

        val machine = AutoSyncMachine()
        assertEquals("空闲", machine.overlayStageLabel)
        assertTrue(machine.start(emptyList(), emptyList(), captureIcons = false))
        assertEquals("支出分类", machine.overlayStageLabel)
        assertEquals("0/0", machine.overlayProgressText)
    }
}
