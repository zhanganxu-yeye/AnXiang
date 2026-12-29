package com.team.anxiang.sampling

import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.PixelSize

/** Session-wide and monotonic, deliberately outside undoable editing snapshots. */
class ManualExclusionHistory(private val limit: Int = 8192) {
    private val regions = linkedSetOf<ImageRegion>()
    var revision = 0L
        private set
    var overflow = false
        private set
    fun record(next: Iterable<ImageRegion>) {
        for (region in next) {
            if (overflow) return
            if (region in regions) continue
            revision++
            if (regions.size == limit) { overflow = true; return }
            regions += region
        }
    }
    fun snapshot(): List<ImageRegion> = regions.toList()
}

/** Union of half-open rectangles as non-overlapping horizontal slabs and merged x intervals. */
class SamplingExclusions private constructor(val size: PixelSize, private val slabs: List<Slab>) {
    private data class Slab(val top: Int, val bottom: Int, val intervals: List<IntRange>)

    fun intersects(region: ImageRegion): Boolean {
        var low = 0
        var high = slabs.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (slabs[mid].bottom <= region.top) low = mid + 1 else high = mid
        }
        var i = low
        while (i < slabs.size && slabs[i].top < region.bottom) {
            val ranges = slabs[i++].intervals
            var l = 0
            var r = ranges.size
            while (l < r) {
                val mid = (l + r) ushr 1
                if (ranges[mid].last < region.left) l = mid + 1 else r = mid
            }
            if (l < ranges.size && ranges[l].first < region.right) return true
        }
        return false
    }

    fun allowsNeighborhood(x: Int, y: Int): Boolean = x >= 1 && y >= 1 &&
        x < size.width - 1 && y < size.height - 1 && !intersects(ImageRegion(x - 1, y - 1, x + 2, y + 2))

    companion object {
        /** Null means safe indexing exceeded its budget; caller must use fixed opaque fill. */
        fun build(size: PixelSize, regions: List<ImageRegion>, padding: Int = 2,
            checkCancelled: () -> Unit = {}): SamplingExclusions? {
            require(padding in 0..64)
            if (regions.size > 16384) return null
            val clipped = regions.mapNotNull { it.clippedTo(size) }.map {
                ImageRegion(maxOf(0, it.left - padding), maxOf(0, it.top - padding),
                    minOf(size.width.toLong(), it.right.toLong() + padding).toInt(),
                    minOf(size.height.toLong(), it.bottom.toLong() + padding).toInt())
            }.distinct()
            val events = sortedMapOf<Int, MutableList<Pair<Int, Boolean>>>()
            clipped.forEachIndexed { id, r ->
                events.getOrPut(r.top) { mutableListOf() } += id to true
                events.getOrPut(r.bottom) { mutableListOf() } += id to false
            }
            val active = mutableSetOf<Int>()
            val slabs = mutableListOf<Slab>()
            var previous = 0
            var work = 0L
            for ((y, changes) in events) {
                checkCancelled()
                if (y > previous && active.isNotEmpty()) {
                    work += active.size
                    if (work > 262144) return null
                    val ordered = active.map { clipped[it] }.sortedBy { it.left }
                    val ranges = mutableListOf<IntRange>()
                    var left = ordered[0].left
                    var right = ordered[0].right
                    for (r in ordered.drop(1)) {
                        if (r.left <= right) right = maxOf(right, r.right)
                        else { ranges += left until right; left = r.left; right = r.right }
                    }
                    ranges += left until right
                    slabs += Slab(previous, y, ranges)
                }
                for ((id, add) in changes) if (add) active.add(id) else active.remove(id)
                previous = y
            }
            return SamplingExclusions(size, slabs)
        }
    }
}
