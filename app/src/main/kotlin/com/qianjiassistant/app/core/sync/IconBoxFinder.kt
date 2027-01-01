package com.qianjiassistant.app.core.sync

import com.qianjiassistant.app.core.NodeSnapshot

data class IntBox(val l: Int, val t: Int, val r: Int, val b: Int) {
    val w: Int get() = r - l
    val h: Int get() = b - t
    val cx: Int get() = (l + r) / 2
    val cy: Int get() = (t + b) / 2
}

object IconBoxFinder {
    private fun isIconSized(w: Int, h: Int): Boolean =
        w in 24..200 && h in 24..200 && w * 0.55f <= h && h * 0.55f <= w

    fun findForLabel(labelNode: NodeSnapshot, all: List<NodeSnapshot>): IntBox? {
        val labelCy = (labelNode.top + labelNode.bottom) / 2
        val rowLeftIcons = all.filter { n ->
            n !== labelNode && n.label.isEmpty() && n.right > n.left && n.bottom > n.top &&
                isIconSized(n.right - n.left, n.bottom - n.top) &&
                n.right <= labelNode.left + 18 &&
                labelNode.left - n.right < 200 &&
                overlapY(n.top, n.bottom, labelNode.top, labelNode.bottom) >= 0.4f
        }
        val leftBest = rowLeftIcons.minByOrNull { kotlin.math.abs(labelCy - (it.top + it.bottom) / 2) * 10 + (labelNode.left - it.right) }
        if (leftBest != null) return IntBox(leftBest.left, leftBest.top, leftBest.right, leftBest.bottom)

        val aboveIcons = all.filter { n ->
            n !== labelNode && n.label.isEmpty() && n.right > n.left && n.bottom > n.top &&
                isIconSized(n.right - n.left, n.bottom - n.top) &&
                n.bottom <= labelNode.top + 16 &&
                labelNode.top - n.bottom in -10..120 &&
                kotlin.math.abs((n.left + n.right) / 2 - (labelNode.left + labelNode.right) / 2) < 140
        }
        val aboveBest = aboveIcons.maxByOrNull { it.bottom }
        return aboveBest?.let { IntBox(it.left, it.top, it.right, it.bottom) }
    }

    private fun overlapY(aTop: Int, aBot: Int, bTop: Int, bBot: Int): Float {
        val overlap = (minOf(aBot, bBot) - maxOf(aTop, bTop)).coerceAtLeast(0)
        val denom = minOf(aBot - aTop, bBot - bTop).coerceAtLeast(1)
        return overlap.toFloat() / denom
    }
}
