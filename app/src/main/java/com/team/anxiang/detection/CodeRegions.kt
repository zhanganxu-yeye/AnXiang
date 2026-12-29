package com.team.anxiang.detection

import com.team.anxiang.data.UprightImage
import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.PixelSize
import com.team.anxiang.data.model.RedactionItem
import com.team.anxiang.data.model.RedactionSource
import com.team.anxiang.review.RectangleCoverage
import kotlin.math.ceil

/** Geometry only: never includes decoded values, URLs or contact data. */
data class CodeRegion(val id: String, val region: ImageRegion, val format: Int) {
    fun protection(size: PixelSize): ImageRegion {
        val padding = maxOf(4, ceil(.05 * minOf(region.right - region.left, region.bottom - region.top)).toInt())
        return ImageRegion(maxOf(0, region.left - padding), maxOf(0, region.top - padding),
            minOf(size.width, region.right + padding), minOf(size.height, region.bottom + padding))
    }

    fun suggestion(size: PixelSize) = RedactionItem("code:$id", listOf(protection(size)),
        source = RedactionSource.AUTOMATIC, reason = "检测到码候选区域，建议遮挡；不代表已确认含有隐私。")
}

sealed interface CodeDetection {
    data class Success(val regions: List<CodeRegion>) : CodeDetection
    data class Failure(val reason: String) : CodeDetection
}

fun interface CodeRegionDetector {
    suspend fun detect(image: UprightImage): CodeDetection
}

/** A separate spatial requirement; it is deliberately not a fabricated semantic field. */
object CodeProtectionReview {
    fun uncovered(codes: List<CodeRegion>, size: PixelSize, items: List<RedactionItem>,
        checkCancelled: () -> Unit = {}): Set<String> {
        val covers = items.filter { it.enabled }.flatMap { it.regions }.mapNotNull { it.clippedTo(size) }
        return codes.filterNot {
            checkCancelled()
            RectangleCoverage.fullyCovered(it.protection(size), covers, checkCancelled)
        }.mapTo(sortedSetOf()) { it.id }
    }
}

/** Full-resolution overlapping tiles plus an overview for codes larger than a tile. */
internal fun codeTiles(size: PixelSize): List<ImageRegion> {
    fun starts(length: Int): List<Int> {
        if (length <= 1536) return listOf(0)
        return buildList {
            var start = 0
            while (true) {
                require(this.size < 64) { "Code scan axis budget exceeded" }
                add(start)
                if (start.toLong() + 1536 >= length) break
                start = minOf(start.toLong() + 1280, length.toLong() - 1536).toInt()
            }
        }
    }
    val xs = starts(size.width)
    val ys = starts(size.height)
    require(xs.size.toLong() * ys.size <= 64) { "Code scan tile budget exceeded" }
    return ys.flatMap { y -> xs.map { x ->
        ImageRegion(x, y, minOf(size.width, x + 1536), minOf(size.height, y + 1536))
    } }
}

/** Keep explicit cancellation/movement attached to a candidate across a retry's minor box jitter. */
internal fun retainCodeIdentities(previous: List<CodeRegion>, next: List<CodeRegion>): List<CodeRegion> {
    val available = previous.toMutableList()
    return next.map { candidate ->
        val r = candidate.region
        val match = available.maxByOrNull { existing ->
            val a = existing.region
            val intersection = maxOf(0, minOf(a.right, r.right) - maxOf(a.left, r.left)).toLong() *
                maxOf(0, minOf(a.bottom, r.bottom) - maxOf(a.top, r.top))
            val union = (a.right - a.left).toLong() * (a.bottom - a.top) +
                (r.right - r.left).toLong() * (r.bottom - r.top) - intersection
            intersection.toDouble() / union
        }
        if (match == null) candidate else {
            val a = match.region
            val intersection = maxOf(0, minOf(a.right, r.right) - maxOf(a.left, r.left)).toLong() *
                maxOf(0, minOf(a.bottom, r.bottom) - maxOf(a.top, r.top))
            val union = (a.right - a.left).toLong() * (a.bottom - a.top) +
                (r.right - r.left).toLong() * (r.bottom - r.top) - intersection
            if (intersection * 2 >= union) {
                available.remove(match)
                candidate.copy(id = match.id)
            } else candidate
        }
    }
}

internal fun mergeCodeRegions(regions: List<CodeRegion>): List<CodeRegion> {
    val merged = mutableListOf<CodeRegion>()
    for (candidate in regions.sortedWith(compareBy({ it.region.top }, { it.region.left }, { it.format }))) {
        val r = candidate.region
        val index = merged.indexOfFirst { existing ->
            val a = existing.region
            val intersection = maxOf(0, minOf(a.right, r.right) - maxOf(a.left, r.left)).toLong() *
                maxOf(0, minOf(a.bottom, r.bottom) - maxOf(a.top, r.top))
            val small = minOf((a.right - a.left).toLong() * (a.bottom - a.top),
                (r.right - r.left).toLong() * (r.bottom - r.top))
            intersection * 10 >= small * 7
        }
        if (index < 0) merged += candidate else {
            val a = merged[index]
            merged[index] = a.copy(region = ImageRegion(minOf(a.region.left, r.left), minOf(a.region.top, r.top),
                maxOf(a.region.right, r.right), maxOf(a.region.bottom, r.bottom)))
        }
    }
    return merged.mapIndexed { i, it -> it.copy(id = "${i}:${it.region.left}:${it.region.top}:${it.region.right}:${it.region.bottom}") }
}
