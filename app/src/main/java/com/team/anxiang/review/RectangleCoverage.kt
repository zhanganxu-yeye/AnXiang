package com.team.anxiang.review

import com.team.anxiang.data.model.ImageRegion

/** Exact half-open integer rectangle union operations, independent of Android APIs. */
object RectangleCoverage {
    fun coveredArea(target: ImageRegion, covers: List<ImageRegion>, checkCancelled: () -> Unit = {}): Long {
        checkCancelled()
        val intersections = covers.mapNotNull { intersection(target, it) }.distinct()
        return unionArea(intersections, checkCancelled)
    }

    fun fullyCovered(target: ImageRegion, covers: List<ImageRegion>, checkCancelled: () -> Unit = {}): Boolean =
        coveredArea(target, covers, checkCancelled) == area(target)

    fun unionArea(rectangles: List<ImageRegion>, checkCancelled: () -> Unit = {}): Long {
        checkCancelled()
        if (rectangles.isEmpty()) return 0
        val xs = rectangles.flatMap { listOf(it.left, it.right) }.distinct().sorted()
        var area = 0L
        for (i in 0 until xs.lastIndex) {
            checkCancelled()
            val left = xs[i]
            val right = xs[i + 1]
            val intervals = rectangles.filter { it.left <= left && it.right >= right }
                .sortedWith(compareBy({ it.top }, { it.bottom }))
            if (intervals.isEmpty()) continue
            var top = intervals.first().top
            var bottom = intervals.first().bottom
            var height = 0L
            for (r in intervals.drop(1)) {
                if (r.top <= bottom) bottom = maxOf(bottom, r.bottom)
                else {
                    height += bottom.toLong() - top
                    top = r.top
                    bottom = r.bottom
                }
            }
            height += bottom.toLong() - top
            area += (right.toLong() - left) * height
        }
        return area
    }

    fun area(region: ImageRegion): Long =
        (region.right.toLong() - region.left) * (region.bottom.toLong() - region.top)

    private fun intersection(a: ImageRegion, b: ImageRegion): ImageRegion? {
        val l = maxOf(a.left, b.left)
        val t = maxOf(a.top, b.top)
        val r = minOf(a.right, b.right)
        val bottom = minOf(a.bottom, b.bottom)
        return if (l < r && t < bottom) ImageRegion(l, t, r, bottom) else null
    }
}
