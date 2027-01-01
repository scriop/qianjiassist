package com.qianjiassistant.app.core.sync

import kotlin.math.round

data class OverlayBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    fun intersects(other: OverlayBox): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top

    fun inflated(amount: Int): OverlayBox =
        OverlayBox(left - amount, top - amount, right + amount, bottom + amount)
}

data class OverlayPoint(val x: Int, val y: Int)

object SyncOverlayAvoidance {
    fun clampOverlayTopLeft(point: OverlayPoint, barWidth: Int, barHeight: Int, safeArea: OverlayBox): OverlayPoint {
        val minX = safeArea.left
        val maxX = (safeArea.right - barWidth).coerceAtLeast(minX)
        val minY = safeArea.top
        val maxY = (safeArea.bottom - barHeight).coerceAtLeast(minY)
        return OverlayPoint(point.x.coerceIn(minX, maxX), point.y.coerceIn(minY, maxY))
    }

    fun paramTopLeftForScreenTopLeft(
        currentParamX: Int,
        currentParamY: Int,
        currentScreenX: Int,
        currentScreenY: Int,
        desiredScreenX: Int,
        desiredScreenY: Int,
    ): OverlayPoint = OverlayPoint(
        currentParamX + (desiredScreenX - currentScreenX),
        currentParamY + (desiredScreenY - currentScreenY),
    )

    fun shiftSafeAreaToParamOrigin(safeAreaScreen: OverlayBox, paramOffsetX: Int, paramOffsetY: Int): OverlayBox =
        OverlayBox(
            safeAreaScreen.left + paramOffsetX,
            safeAreaScreen.top + paramOffsetY,
            safeAreaScreen.right + paramOffsetX,
            safeAreaScreen.bottom + paramOffsetY,
        )

    fun centeredTopLeftWithin(
        oldX: Int,
        oldY: Int,
        oldW: Int,
        oldH: Int,
        newW: Int,
        newH: Int,
        safeArea: OverlayBox,
    ): OverlayPoint {
        val centerX = oldX + oldW / 2.0
        val centerY = oldY + oldH / 2.0
        val rawX = round(centerX - newW / 2.0).toInt()
        val rawY = round(centerY - newH / 2.0).toInt()
        return clampOverlayTopLeft(OverlayPoint(rawX, rawY), newW, newH, safeArea)
    }

    fun chooseAvoidancePosition(
        currentBar: OverlayBox,
        target: OverlayBox,
        barWidth: Int,
        barHeight: Int,
        safeArea: OverlayBox,
        targetMarginPx: Int,
    ): OverlayPoint {
        val currentClamped = clampOverlayTopLeft(OverlayPoint(currentBar.left, currentBar.top), barWidth, barHeight, safeArea)
        val targetExpanded = target.inflated(targetMarginPx)
        if (!OverlayBox(currentClamped.x, currentClamped.y, currentClamped.x + barWidth, currentClamped.y + barHeight).intersects(targetExpanded)) {
            return currentClamped
        }

        val centerX = target.left + (target.width - barWidth) / 2
        val centerSafeX = safeArea.left + (safeArea.width - barWidth) / 2
        val aboveY = target.top - barHeight - targetMarginPx
        val belowY = target.bottom + targetMarginPx
        val rawCandidates = listOf(
            OverlayPoint(currentBar.left, aboveY),
            OverlayPoint(currentBar.left, belowY),
            OverlayPoint(centerX, aboveY),
            OverlayPoint(centerX, belowY),
            OverlayPoint(target.left - barWidth - targetMarginPx, currentBar.top),
            OverlayPoint(target.right + targetMarginPx, currentBar.top),
            OverlayPoint(centerSafeX, safeArea.top),
            OverlayPoint(centerSafeX, safeArea.bottom - barHeight),
        )

        val candidates = rawCandidates
            .map { clampOverlayTopLeft(it, barWidth, barHeight, safeArea) }
            .distinct()
            .filter { pt -> !OverlayBox(pt.x, pt.y, pt.x + barWidth, pt.y + barHeight).intersects(targetExpanded) }

        if (candidates.isEmpty()) return currentClamped

        val curCx = (currentBar.left + currentBar.right) / 2L
        val curCy = (currentBar.top + currentBar.bottom) / 2L
        var best: OverlayPoint = candidates.first()
        var bestDistSq = Long.MAX_VALUE
        for (c in candidates) {
            val cCx = (c.x + c.x + barWidth) / 2L
            val cCy = (c.y + c.y + barHeight) / 2L
            val dx = cCx - curCx
            val dy = cCy - curCy
            val distSq = dx * dx + dy * dy
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                best = c
            }
        }
        return best
    }

    fun overlayProgressLabel(
        state: AutoSyncState,
        doneParents: Int,
        seenParents: Int,
        typedStagedCategories: Int,
        stagedBookCount: Int,
        stagedAccountCount: Int,
        totalSteps: Int,
    ): String = when (state) {
        AutoSyncState.EXPENSE_PARENTS, AutoSyncState.INCOME_PARENTS -> "$doneParents/${maxOf(doneParents, seenParents)}"
        AutoSyncState.EXPENSE_CHILDREN, AutoSyncState.INCOME_CHILDREN -> "$typedStagedCategories"
        AutoSyncState.BOOKS -> "$stagedBookCount"
        AutoSyncState.ACCOUNTS -> "$stagedAccountCount"
        AutoSyncState.PREVIEW -> "完成"
        else -> totalSteps.toString()
    }
}
