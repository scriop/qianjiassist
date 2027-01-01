package com.qianjiassistant.app.core

object IconRenderPolicy {

    data class Profile(
        val usable: Boolean,
        val isMonochromeSilhouette: Boolean,
        val opaqueRatio: Float,
        val meanChroma: Float,
        val cornersOpaque: Boolean,
    )

    fun analyze(sampleArgb: IntArray, cornerArgb: IntArray): Profile {
        if (sampleArgb.isEmpty()) return Profile(usable = false, isMonochromeSilhouette = false, 0f, 0f, false)
        val opaque = sampleArgb.filter { (it ushr 24) > 128 }
        val opaqueRatio = opaque.size.toFloat() / sampleArgb.size
        if (opaqueRatio < 0.03f) {
            return Profile(usable = false, isMonochromeSilhouette = false, opaqueRatio = opaqueRatio, meanChroma = 0f, cornersOpaque = false)
        }

        val cornersOpaque = cornerArgb.count { (it ushr 24) > 128 } >= 3
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var sumChroma = 0L
        for (c in opaque) {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            sumR += r
            sumG += g
            sumB += b
            sumChroma += (maxOf(r, g, b) - minOf(r, g, b))
        }
        val n = opaque.size
        val meanR = sumR.toDouble() / n
        val meanG = sumG.toDouble() / n
        val meanB = sumB.toDouble() / n
        var varR = 0.0
        var varG = 0.0
        var varB = 0.0
        for (c in opaque) {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            varR += (r - meanR) * (r - meanR)
            varG += (g - meanG) * (g - meanG)
            varB += (b - meanB) * (b - meanB)
        }
        val maxStd = maxOf(kotlin.math.sqrt(varR / n), kotlin.math.sqrt(varG / n), kotlin.math.sqrt(varB / n))
        val meanChroma = (sumChroma.toFloat() / n).toFloat()
        val uniformBackgroundBlock = opaqueRatio > 0.96f && maxStd < 4.0
        val usable = !uniformBackgroundBlock
        val isMonochromeSilhouette = usable && meanChroma < 28f && !cornersOpaque
        return Profile(usable = usable, isMonochromeSilhouette = isMonochromeSilhouette, opaqueRatio = opaqueRatio, meanChroma = meanChroma, cornersOpaque = cornersOpaque)
    }

    data class BgStripResult(
        val argb: IntArray,
        val removedRatio: Float,
        val cropLeft: Int = 0,
        val cropTop: Int = 0,
        val outWidth: Int = 0,
        val outHeight: Int = 0,
    )

    fun isAcceptableIconAspect(width: Int, height: Int): Boolean =
        width > 0 && height > 0 && maxOf(width, height) <= minOf(width, height) * 1.5f

    fun stripOuterLightBackground(argb: IntArray, width: Int, height: Int): BgStripResult? {
        if (width <= 0 || height <= 0 || argb.size < width * height) return null
        val perimeter = (2 * width + 2 * height - 4).coerceAtLeast(1)
        val borderColors = IntArray(perimeter)
        var borderCount = 0
        fun collectBorder(x: Int, y: Int) {
            val c = argb[y * width + x]
            if ((c ushr 24) and 0xFF > 200) {
                borderColors[borderCount++] = c
            }
        }
        for (x in 0 until width) {
            collectBorder(x, 0)
            collectBorder(x, height - 1)
        }
        for (y in 1 until height - 1) {
            collectBorder(0, y)
            collectBorder(width - 1, y)
        }
        if (borderCount < perimeter * 0.55f) return null

        val bucketCounts = HashMap<Int, Int>()
        for (i in 0 until borderCount) {
            val c = borderColors[i]
            val key = (((c shr 16) and 0xFF) / 12 shl 16) or (((c shr 8) and 0xFF) / 12 shl 8) or ((c and 0xFF) / 12)
            bucketCounts[key] = (bucketCounts[key] ?: 0) + 1
        }
        val domKey = bucketCounts.maxByOrNull { it.value }?.key ?: return null
        val domR = (domKey shr 16 and 0xFF) * 12
        val domG = (domKey shr 8 and 0xFF) * 12
        val domB = (domKey and 0xFF) * 12
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var n = 0
        for (i in 0 until borderCount) {
            val c = borderColors[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            if (kotlin.math.abs(r - domR) <= 12 && kotlin.math.abs(g - domG) <= 12 && kotlin.math.abs(b - domB) <= 12) {
                sumR += r; sumG += g; sumB += b; n++
            }
        }
        if (n == 0) return null
        val bgR = (sumR / n).toInt()
        val bgG = (sumG / n).toInt()
        val bgB = (sumB / n).toInt()
        fun distSq(c: Int): Long {
            val dr = ((c shr 16) and 0xFF) - bgR
            val dg = ((c shr 8) and 0xFF) - bgG
            val db = (c and 0xFF) - bgB
            return (dr * dr + dg * dg + db * db).toLong()
        }
        fun isBg(c: Int): Boolean = (c ushr 24) and 0xFF > 200 && distSq(c) <= 32L * 32L

        val cornerIdx = intArrayOf(0, width - 1, (height - 1) * width, height * width - 1)
        var closeCorners = 0
        for (ci in cornerIdx) {
            if ((argb[ci] ushr 24) and 0xFF > 128 && distSq(argb[ci]) <= 48L * 48L) closeCorners++
        }
        if (closeCorners < 2) return null

        val total = width * height
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        var head = 0
        var tail = 0
        fun tryEnqueue(x: Int, y: Int) {
            val idx = y * width + x
            if (!visited[idx] && isBg(argb[idx])) {
                visited[idx] = true
                queue[tail++] = idx
            }
        }
        for (x in 0 until width) {
            tryEnqueue(x, 0)
            tryEnqueue(x, height - 1)
        }
        for (y in 0 until height) {
            tryEnqueue(0, y)
            tryEnqueue(width - 1, y)
        }
        if (tail == 0) return null
        while (head < tail) {
            val idx = queue[head++]
            val x = idx % width
            val y = idx / width
            if (x > 0) tryEnqueue(x - 1, y)
            if (x < width - 1) tryEnqueue(x + 1, y)
            if (y > 0) tryEnqueue(x, y - 1)
            if (y < height - 1) tryEnqueue(x, y + 1)
        }

        val removedRatio = tail.toFloat() / total
        if (removedRatio < 0.05f || removedRatio > 0.97f) return null

        val out = argb.copyOf()
        for (idx in 0 until total) {
            if (visited[idx]) out[idx] = 0
        }

        val compIds = IntArray(total) { -1 }
        val minXList = ArrayList<Int>()
        val maxXList = ArrayList<Int>()
        val minYList = ArrayList<Int>()
        val maxYList = ArrayList<Int>()
        val sizeList = ArrayList<Int>()
        val cQueue = IntArray(total)
        for (start in 0 until total) {
            if (visited[start] || (out[start] ushr 24) <= 32 || compIds[start] >= 0) continue
            val cid = minXList.size
            var count = 0
            var minX = width
            var maxX = -1
            var minY = height
            var maxY = -1
            var ch = 0
            var ct = 0
            cQueue[ct++] = start
            compIds[start] = cid
            while (ch < ct) {
                val idx = cQueue[ch++]
                val x = idx % width
                val y = idx / width
                count++
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (x > 0) { val ni = idx - 1; if (!visited[ni] && (out[ni] ushr 24) > 32 && compIds[ni] < 0) { compIds[ni] = cid; cQueue[ct++] = ni } }
                if (x < width - 1) { val ni = idx + 1; if (!visited[ni] && (out[ni] ushr 24) > 32 && compIds[ni] < 0) { compIds[ni] = cid; cQueue[ct++] = ni } }
                if (y > 0) { val ni = idx - width; if (!visited[ni] && (out[ni] ushr 24) > 32 && compIds[ni] < 0) { compIds[ni] = cid; cQueue[ct++] = ni } }
                if (y < height - 1) { val ni = idx + width; if (!visited[ni] && (out[ni] ushr 24) > 32 && compIds[ni] < 0) { compIds[ni] = cid; cQueue[ct++] = ni } }
            }
            minXList.add(minX); maxXList.add(maxX + 1)
            minYList.add(minY); maxYList.add(maxY + 1)
            sizeList.add(count)
        }

        var cropL = 0
        var cropT = 0
        var cropR = width
        var cropB = height
        if (sizeList.isNotEmpty()) {
            val maxArea = sizeList.max()
            val minKeep = maxOf(4, (maxArea * 0.15f).toInt())
            var unionSet = false
            var ul = width
            var ur = -1
            var ut = height
            var ub = -1
            for (i in sizeList.indices) {
                if (sizeList[i] < minKeep) continue
                unionSet = true
                if (minXList[i] < ul) ul = minXList[i]
                if (maxXList[i] > ur) ur = maxXList[i]
                if (minYList[i] < ut) ut = minYList[i]
                if (maxYList[i] > ub) ub = maxYList[i]
            }
            if (unionSet) {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        if (x < ul || x >= ur || y < ut || y >= ub) out[y * width + x] = 0
                    }
                }
                val pad = maxOf(1, minOf(ur - ul, ub - ut) / 20)
                cropL = (ul - pad).coerceAtLeast(0)
                cropT = (ut - pad).coerceAtLeast(0)
                cropR = (ur + pad).coerceAtMost(width)
                cropB = (ub + pad).coerceAtMost(height)
            }
        }
        return BgStripResult(out, removedRatio, cropL, cropT, cropR - cropL, cropB - cropT)
    }
}
