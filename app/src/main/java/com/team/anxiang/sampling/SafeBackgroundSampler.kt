package com.team.anxiang.sampling

import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.PixelSize
import kotlin.math.roundToInt

fun interface PixelReader { fun read(x: Int, y: Int): Int }
fun interface Lightness { fun of(argb: Int): Double }

data class BackgroundSample(val x: Int, val y: Int, val argb: Int, val side: Int)
/** Every center and its full neighborhood on this side was checked, not inferred from sparse samples. */
data class SafeBackgroundConnection(val side: Int, val from: Int, val until: Int)
enum class SamplingFallback { ANALYSIS_INCOMPLETE, EXCLUSION_BUDGET, SAMPLE_BUDGET, INSUFFICIENT_BACKGROUND, UNSAFE_SELECTION }
sealed interface BackgroundSampling {
    data class Ready(val samples: List<BackgroundSample>, val edgeRejectedFraction: Double = 0.0,
        val connections: List<SafeBackgroundConnection> = emptyList()) : BackgroundSampling
    data class Fallback(val reason: SamplingFallback) : BackgroundSampling
}

class SamplingBudget {
    var checked = 0
        private set
    var accepted = 0
        private set
    fun candidate(): Boolean {
        if (checked >= 65536 || accepted >= 16384) return false
        checked++
        return true
    }
    fun accept() { accepted++ }
}

/** No pixel may be read until the entire edge-check neighborhood has passed exclusions. */
class SafeBackgroundSampler(
    private val size: PixelSize,
    private val reader: PixelReader,
    private val lightness: Lightness,
    private val exclusions: SamplingExclusions,
    private val budget: SamplingBudget = SamplingBudget(),
    private val checkCancelled: () -> Unit = {},
) {
    init { require(size == exclusions.size) }
    private var edgeChecked = 0
    private var edgeRejected = 0

    private fun sample(x: Int, y: Int, side: Int): BackgroundSample? {
        checkCancelled()
        if (!exclusions.allowsNeighborhood(x, y)) return null
        edgeChecked++
        // This guard precedes *all* reads, including neighboring gradient pixels.
        var min = Double.POSITIVE_INFINITY
        var max = Double.NEGATIVE_INFINITY
        var center = 0
        for (dy in -1..1) for (dx in -1..1) {
            val color = reader.read(x + dx, y + dy)
            if (color ushr 24 != 255) return null
            val l = lightness.of(color)
            if (!l.isFinite()) return null
            min = minOf(min, l)
            max = maxOf(max, l)
            if (dx == 0 && dy == 0) center = color
        }
        if (max - min > 8.0) { edgeRejected++; return null }
        return BackgroundSample(x, y, center, side)
    }

    fun around(region: ImageRegion, manual: Boolean = false): BackgroundSampling {
        edgeChecked = 0
        edgeRejected = 0
        val r = region.clippedTo(size) ?: return BackgroundSampling.Fallback(SamplingFallback.INSUFFICIENT_BACKGROUND)
        val h = if (manual) minOf(r.right - r.left, r.bottom - r.top) else r.bottom - r.top
        val initial = (.75 * h).roundToInt().coerceIn(4, 64)
        val farthest = minOf(256L, 4L * h).toInt()
        val accepted = linkedMapOf<Pair<Int, Int>, BackgroundSample>()
        for (expansion in 0..2) {
            var checkedThisRing = 0
            val width = minOf(farthest, initial * (expansion + 1))
            // Fixed 32 x 16 positions on each of four sides, round robin by side.
            for (i in 0 until 2048) {
                if (accepted.size >= 512) break
                if (!budget.candidate()) return BackgroundSampling.Fallback(SamplingFallback.SAMPLE_BUDGET)
                checkedThisRing++
                val side = i % 4
                val index = i / 4
                val distance = 3 + ((index / 32 + .5) * maxOf(0, width - 2) / 16).toInt()
                val along = (index % 32 + .5) / 32
                val x = when (side) {
                    2 -> r.left - distance
                    3 -> r.right - 1 + distance
                    else -> r.left + (along * (r.right - r.left)).toInt()
                }
                val y = when (side) {
                    0 -> r.top - distance
                    1 -> r.bottom - 1 + distance
                    else -> r.top + (along * (r.bottom - r.top)).toInt()
                }
                if ((x to y) in accepted) continue
                val value = sample(x, y, side) ?: continue
                accepted[x to y] = value
                budget.accept()
            }
            if (accepted.size >= 32 && accepted.values.map { it.side }.distinct().size >= 2) {
                val fraction = if (edgeChecked == 0) 1.0 else edgeRejected.toDouble() / edgeChecked
                val connections = mutableListOf<SafeBackgroundConnection>()
                // Optional connectivity features share the same per-ring/global candidate budget.
                for (side in 0..3) {
                    val horizontal = side < 2
                    val start = if (horizontal) r.left else r.top
                    val end = if (horizontal) r.right else r.bottom
                    val length = end - start
                    if (length > 1024 || checkedThisRing + length > 2048) continue
                    val samples = accepted.values.filter { it.side == side }
                    val fixed = when (side) {
                        0 -> samples.maxOfOrNull { it.y }
                        1 -> samples.minOfOrNull { it.y }
                        2 -> samples.maxOfOrNull { it.x }
                        else -> samples.minOfOrNull { it.x }
                    } ?: continue
                    var previous: Int? = null
                    var previousL = 0.0
                    var connected = true
                    for (position in start until end) {
                        if (!budget.candidate()) { connected = false; break }
                        checkedThisRing++
                        val value = sample(if (horizontal) position else fixed, if (horizontal) fixed else position, side)
                        if (value == null) { connected = false; break }
                        val l = lightness.of(value.argb)
                        val old = previous
                        if (old != null && (kotlin.math.abs(l - previousL) > .75 ||
                            listOf(0, 8, 16).any { shift -> kotlin.math.abs((old ushr shift and 255) - (value.argb ushr shift and 255)) > 2 })) {
                            connected = false; break
                        }
                        previous = value.argb
                        previousL = l
                    }
                    if (connected) connections += SafeBackgroundConnection(side, start, end)
                }
                return BackgroundSampling.Ready(accepted.values.toList(), fraction, connections)
            }
        }
        return BackgroundSampling.Fallback(SamplingFallback.INSUFFICIENT_BACKGROUND)
    }

    fun selected(region: ImageRegion): BackgroundSampling {
        edgeChecked = 0
        edgeRejected = 0
        if (region.clippedTo(size) != region || exclusions.intersects(region))
            return BackgroundSampling.Fallback(SamplingFallback.UNSAFE_SELECTION)
        val accepted = linkedMapOf<Pair<Int, Int>, BackgroundSample>()
        for (i in 0 until 512) {
            if (!budget.candidate()) return BackgroundSampling.Fallback(SamplingFallback.SAMPLE_BUDGET)
            val x = region.left + ((i % 32 + .5) * (region.right - region.left) / 32).toInt()
            val y = region.top + ((i / 32 + .5) * (region.bottom - region.top) / 16).toInt()
            if ((x to y) in accepted) continue
            val value = sample(x, y, -1) ?: continue
            accepted[x to y] = value
            budget.accept()
        }
        return if (accepted.size >= 32) BackgroundSampling.Ready(accepted.values.toList(),
            if (edgeChecked == 0) 1.0 else edgeRejected.toDouble() / edgeChecked)
        else BackgroundSampling.Fallback(SamplingFallback.INSUFFICIENT_BACKGROUND)
    }
}
