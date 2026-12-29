package com.team.anxiang.render

import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.sampling.BackgroundSampling
import kotlin.math.sqrt

data class LabColor(val l: Double, val a: Double, val b: Double) {
    init { require(l.isFinite() && a.isFinite() && b.isFinite()) }
    fun distanceSquared(other: LabColor) = (l - other.l) * (l - other.l) +
        (a - other.a) * (a - other.a) + (b - other.b) * (b - other.b)
    fun mix(other: LabColor, t: Double) = LabColor(l + (other.l - l) * t,
        a + (other.a - a) * t, b + (other.b - b) * t)
}

interface LabColorSpace {
    fun fromArgb(argb: Int): LabColor
    fun toArgb(color: LabColor): Int
}

data class RenderConfig(
    val mainFraction: Double = .60,
    val clusterRms: Double = 6.0,
    val totalRms: Double = 12.0,
    val fitRms: Double = 3.0,
    val adjacentZoneDelta: Double = 12.0,
    val noiseLightness: Double = 3.0,
    val maxCells: Long = 250000,
) {
    init {
        require(mainFraction in .5..1.0 && clusterRms in 0.0..6.0 && totalRms in 0.0..12.0)
        require(fitRms in 0.0..3.0 && adjacentZoneDelta in 0.0..12.0 && noiseLightness in 0.0..3.0 && maxCells > 0)
    }
}

enum class GradientAxis { X, Y }
data class BackgroundZone(val from: Double, val until: Double, val center: LabColor, val sampleCount: Int)
sealed interface BackgroundField {
    data class Uniform(val color: LabColor) : BackgroundField
    /** Four verified local zones within a single supported 1-D linear field. */
    data class Linear(val axis: GradientAxis, val start: LabColor, val end: LabColor,
        val zones: List<BackgroundZone>) : BackgroundField
}
enum class PaletteFallback { SAMPLING_FAILED, COMPLEX_BACKGROUND, EDGE_DENSITY, CELL_BUDGET }
data class PaletteDecision(val field: BackgroundField?, val fallback: PaletteFallback? = null,
    val clusters: Int = 0, val uniformReason: String? = null)

data class LabCluster(val center: LabColor, val count: Int, val rms: Double)
data class LabClustering(val clusters: List<LabCluster>, val totalRms: Double)

/** Bounded deterministic K-means; ordering and tie handling never depend on hash iteration. */
object LabKMeans {
    private fun mean(points: List<LabColor>) = LabColor(points.sumOf { it.l } / points.size,
        points.sumOf { it.a } / points.size, points.sumOf { it.b } / points.size)

    fun cluster(input: List<LabColor>, requested: Int, checkCancelled: () -> Unit = {}): LabClustering {
        require(input.isNotEmpty() && input.size <= 512 && requested in 1..4)
        val points = input.sortedWith(compareBy({ it.l }, { it.a }, { it.b }))
        val distinct = mutableListOf<LabColor>()
        for (point in points) {
            checkCancelled()
            if (distinct.none { it.distanceSquared(point) <= .25 }) distinct += point
        }
        val k = minOf(requested, distinct.size)
        val centers = mutableListOf(points[points.size / 2])
        while (centers.size < k) centers += distinct.maxBy { p -> centers.minOf { p.distanceSquared(it) } }
        var resetUsed = false
        repeat(12) {
            checkCancelled()
            val groups = List(centers.size) { mutableListOf<LabColor>() }
            for (p in points) groups[centers.indices.minBy { p.distanceSquared(centers[it]) }] += p
            val empty = groups.indexOfFirst { it.isEmpty() }
            if (empty >= 0 && !resetUsed) {
                centers[empty] = points.maxBy { p -> centers.minOf { p.distanceSquared(it) } }
                resetUsed = true
            } else {
                val next = groups.filter { it.isNotEmpty() }.map { mean(it) }
                val stable = next.size == centers.size && next.indices.all { next[it].distanceSquared(centers[it]) < .25 }
                centers.clear(); centers.addAll(next)
                if (stable) return finish(points, centers)
            }
        }
        return finish(points, centers)
    }

    private fun finish(points: List<LabColor>, centers: List<LabColor>): LabClustering {
        val groups = points.groupBy { p -> centers.indices.minBy { p.distanceSquared(centers[it]) } }
        val clusters = groups.values.map { group ->
            val center = mean(group)
            LabCluster(center, group.size, sqrt(group.sumOf { it.distanceSquared(center) } / group.size))
        }.sortedWith(compareByDescending<LabCluster> { it.count }.thenBy { it.center.l }.thenBy { it.center.a }.thenBy { it.center.b })
        return LabClustering(clusters, sqrt(clusters.sumOf { it.rms * it.rms * it.count } / points.size))
    }
}

object BackgroundPalette {
    private data class Point(val x: Int, val y: Int, val side: Int, val color: LabColor)
    private fun average(points: List<Point>) = LabColor(points.sumOf { it.color.l } / points.size,
        points.sumOf { it.color.a } / points.size, points.sumOf { it.color.b } / points.size)

    fun prepare(sampling: BackgroundSampling, region: ImageRegion, colors: LabColorSpace,
        config: RenderConfig = RenderConfig(), checkCancelled: () -> Unit = {}): PaletteDecision {
        if (sampling !is BackgroundSampling.Ready) return PaletteDecision(null, PaletteFallback.SAMPLING_FAILED)
        require(sampling.samples.size in 32..512 && sampling.samples.all { it.argb ushr 24 == 255 })
        if (sampling.edgeRejectedFraction > .50) return PaletteDecision(null, PaletteFallback.EDGE_DENSITY)
        val points = sampling.samples.sortedWith(compareBy({ it.y }, { it.x }, { it.side }, { it.argb }))
            .map { Point(it.x, it.y, it.side, colors.fromArgb(it.argb)) }
        val initial = LabKMeans.cluster(points.map { it.color }, 2, checkCancelled)
        val overallCenter = average(points)
        val overallSpread = sqrt(points.sumOf { it.color.distanceSquared(overallCenter) } / points.size)
        val sideCenters = points.groupBy { it.side }.values.filter { it.size >= 16 }.map(::average)
        val differingSides = sideCenters.any { a -> sideCenters.any { b -> a.distanceSquared(b) > 144 } }
        val clustered = if (overallSpread > config.totalRms && differingSides)
            LabKMeans.cluster(points.map { it.color }, 3, checkCancelled) else initial
        val fits = GradientAxis.entries.mapNotNull { axis ->
            checkCancelled()
            fit(points, region, axis, sampling, config)
        }
        val best = fits.minByOrNull { it.second }
        if (best != null && best.first.start.distanceSquared(best.first.end) > 1.0)
            return PaletteDecision(best.first, clusters = clustered.clusters.size)
        val main = clustered.clusters.first()
        if (main.count.toDouble() / points.size >= config.mainFraction && main.rms <= config.clusterRms) {
            return PaletteDecision(BackgroundField.Uniform(main.center), clusters = clustered.clusters.size,
                uniformReason = if (overallSpread > config.totalRms || differingSides) "面板边界证据不足，采用可靠主色" else null)
        }
        return PaletteDecision(null, PaletteFallback.COMPLEX_BACKGROUND, clustered.clusters.size)
    }

    private fun fit(points: List<Point>, r: ImageRegion, axis: GradientAxis,
        sampling: BackgroundSampling.Ready, config: RenderConfig): Pair<BackgroundField.Linear, Double>? {
        val low = if (axis == GradientAxis.X) r.left else r.top
        val high = if (axis == GradientAxis.X) r.right else r.bottom
        if (high - low < 8) return null
        val sides = if (axis == GradientAxis.X) setOf(0, 1) else setOf(2, 3)
        if (!sides.all { side -> sampling.connections.any { it.side == side && it.from <= low && it.until >= high } }) return null
        if (!sides.all { side -> points.count { it.side == side } >= 16 }) return null
        fun t(p: Point) = ((if (axis == GradientAxis.X) p.x else p.y) - low).toDouble() / (high - low - 1)
        if (points.minOf(::t) > .05 || points.maxOf(::t) < .95) return null
        val tm = points.sumOf(::t) / points.size
        val cm = average(points)
        val variance = points.sumOf { (t(it) - tm) * (t(it) - tm) }
        if (variance < 1e-9) return null
        val slope = LabColor(points.sumOf { (t(it) - tm) * (it.color.l - cm.l) } / variance,
            points.sumOf { (t(it) - tm) * (it.color.a - cm.a) } / variance,
            points.sumOf { (t(it) - tm) * (it.color.b - cm.b) } / variance)
        val start = LabColor(cm.l - tm * slope.l, cm.a - tm * slope.a, cm.b - tm * slope.b)
        val end = LabColor(start.l + slope.l, start.a + slope.a, start.b + slope.b)
        val rms = sqrt(points.sumOf { it.color.distanceSquared(start.mix(end, t(it))) } / points.size)
        if (rms > config.fitRms) return null
        val zones = (0..3).map { i ->
            val group = points.filter { (t(it).coerceIn(0.0, .999999) * 4).toInt() == i }
            if (group.size < 16) return null
            val center = average(group)
            val residual = sqrt(group.sumOf { it.color.distanceSquared(center) } / group.size)
            if (residual > config.clusterRms) return null
            BackgroundZone(i / 4.0, (i + 1) / 4.0, center, group.size)
        }
        if (zones.zipWithNext().any { (a, b) -> a.center.distanceSquared(b.center) > config.adjacentZoneDelta * config.adjacentZoneDelta }) return null
        return BackgroundField.Linear(axis, start, end, java.util.Collections.unmodifiableList(zones)) to rms
    }
}
