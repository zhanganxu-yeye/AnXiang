package com.team.anxiang

import com.team.anxiang.data.model.*
import com.team.anxiang.render.*
import com.team.anxiang.sampling.*
import org.junit.Assert.*
import org.junit.Test

class BackgroundPaletteTest {
    // A controlled Lab fixture adapter: pure tests exercise math; Android tests use ColorUtils.
    private val colors = object : LabColorSpace {
        override fun fromArgb(argb: Int) = LabColor((argb and 255) / 2.0, 0.0, 0.0)
        override fun toArgb(color: LabColor) = 0xFF000000.toInt() or (color.l * 2).toInt()
    }
    private val region = ImageRegion(40, 40, 168, 80)
    private fun ready(values: List<Int>) = BackgroundSampling.Ready(values.mapIndexed { i, value ->
        BackgroundSample(40 + i % 128, if (i % 2 == 0) 30 else 90, 0xFF000000.toInt() or value, i % 2)
    })

    @Test fun oneAndNearlyIdenticalColorsDoNotForceTwoClusters() {
        val single = LabKMeans.cluster(List(100) { LabColor(99.0, 0.0, 0.0) }, 2)
        assertEquals(1, single.clusters.size)
        assertEquals(0.0, single.totalRms, 0.0)
        val near = LabKMeans.cluster(List(100) { LabColor(99.0 + it % 3 * .1, 0.0, 0.0) }, 3)
        assertEquals(1, near.clusters.size)
    }
    @Test fun clusteringIsDeterministicAndPreservesAllWeights() {
        val points = List(200) { LabColor(if (it % 4 == 0) 10.0 else 90.0, 0.0, 0.0) }
        val result = LabKMeans.cluster(points, 2)
        assertEquals(result, LabKMeans.cluster(points.reversed(), 2))
        assertEquals(200, result.clusters.sumOf { it.count })
        assertEquals(150, result.clusters.first().count)
        assertEquals(90.0, result.clusters.first().center.l, 0.0)
    }
    @Test fun threeDistinctModesRemainBoundedWithoutEmptyClusterLoops() {
        val result = LabKMeans.cluster(List(300) { LabColor((it % 3) * 40.0, 0.0, 0.0) }, 3)
        assertEquals(3, result.clusters.size)
        assertEquals(0.0, result.totalRms, 0.0)
    }
    @Test fun clusteringPropagatesCancellation() {
        try {
            LabKMeans.cluster(List(100) { LabColor(it.toDouble(), 0.0, 0.0) }, 2) { throw java.util.concurrent.CancellationException() }
            fail("Expected cancellation")
        } catch (_: java.util.concurrent.CancellationException) { }
    }
    @Test fun flatWhiteAndDarkHaveReliableUniformFields() {
        for (value in listOf(10, 200)) {
            val palette = BackgroundPalette.prepare(ready(List(128) { value }), region, colors)
            assertEquals(BackgroundField.Uniform(LabColor(value / 2.0, 0.0, 0.0)), palette.field)
            assertNull(palette.fallback)
        }
    }
    @Test fun balancedPanelsWithoutContinuityDoNotInterpolate() {
        val sampling = ready(List(128) { if (it % 2 == 0) 20 else 200 })
        val palette = BackgroundPalette.prepare(sampling, region, colors)
        assertNull(palette.field)
        assertEquals(PaletteFallback.COMPLEX_BACKGROUND, palette.fallback)
    }
    @Test fun reliableDominantPanelCanUseUniformButNeverInventAnInternalBoundary() {
        val palette = BackgroundPalette.prepare(ready(List(200) { if (it % 5 == 0) 20 else 180 }), region, colors)
        assertTrue(palette.field is BackgroundField.Uniform)
        assertNotNull(palette.uniformReason)
    }
    @Test fun strongEdgeDensityAndSamplingFailureForceFixedColor() {
        assertEquals(PaletteFallback.EDGE_DENSITY, BackgroundPalette.prepare(ready(List(128) { 200 }).copy(edgeRejectedFraction = .51), region, colors).fallback)
        assertEquals(PaletteFallback.SAMPLING_FAILED, BackgroundPalette.prepare(
            BackgroundSampling.Fallback(SamplingFallback.UNSAFE_SELECTION), region, colors).fallback)
    }
    private fun gradient(axis: GradientAxis, connections: Boolean = true): BackgroundSampling.Ready {
        val points = buildList {
            for (i in 0 until 128) {
                val x = region.left + i
                val y = region.top + i * (region.bottom - region.top - 1) / 127
                val value = 120 + i * 32 / 127
                if (axis == GradientAxis.X) {
                    add(BackgroundSample(x, 30, 0xFF000000.toInt() or value, 0))
                    add(BackgroundSample(x, 90, 0xFF000000.toInt() or value, 1))
                } else {
                    add(BackgroundSample(30, y, 0xFF000000.toInt() or value, 2))
                    add(BackgroundSample(180, y, 0xFF000000.toInt() or value, 3))
                }
            }
        }
        val sides = if (axis == GradientAxis.X) 0..1 else 2..3
        val from = if (axis == GradientAxis.X) region.left else region.top
        val until = if (axis == GradientAxis.X) region.right else region.bottom
        return BackgroundSampling.Ready(points, connections = if (connections) sides.map { SafeBackgroundConnection(it, from, until) } else emptyList())
    }
    @Test fun continuousLinearGradientProducesFourReliableZonesAlongSupportedAxis() {
        for (axis in GradientAxis.entries) {
            val field = BackgroundPalette.prepare(gradient(axis), region, colors).field as BackgroundField.Linear
            assertEquals(axis, field.axis)
            assertEquals(4, field.zones.size)
            assertTrue(field.zones.all { it.sampleCount >= 16 })
            assertTrue(field.end.l > field.start.l)
        }
    }
    @Test fun sameGradientSamplesWithoutAConnectedSafeRunCannotEnableInterpolation() {
        assertFalse(BackgroundPalette.prepare(gradient(GradientAxis.X, false), region, colors).field is BackgroundField.Linear)
    }
    @Test fun nonlinearAndCrossPanelSamplesFailLinearFit() {
        val source = gradient(GradientAxis.X)
        val modified = source.copy(samples = source.samples.map { it.copy(argb = 0xFF000000.toInt() or if (it.x < 104) 20 else 200) })
        assertFalse(BackgroundPalette.prepare(modified, region, colors).field is BackgroundField.Linear)
    }
    @Test fun noiseIsBoundedDeterministicAndIndependentOfIterationOrder() {
        val values = (0..20).map { GridTexture.lightnessNoise(481L, it, 9, 3.0) }
        assertTrue(values.all { it in -3.0..3.0 })
        assertTrue(values.distinct().size > 10)
        assertEquals(values, (20 downTo 0).map { GridTexture.lightnessNoise(481L, it, 9, 3.0) }.reversed())
        assertNotEquals(values, (0..20).map { GridTexture.lightnessNoise(482L, it, 9, 3.0) })
    }
    @Test fun snapshotCopiesMutableInputsAndSeedsAreFrozen() {
        val regions = mutableListOf(region)
        val fields = mutableSetOf("field")
        val masks = mutableListOf(RedactionItem("one", regions, fields))
        val exclusions = mutableListOf(region)
        val key = RenderKey("session", 1, 2, 3, 4, 5)
        val snapshot = RenderSnapshot.create(key, PixelSize(300, 200), masks, exclusions, true, false)
        regions.clear(); fields.clear(); masks.clear(); exclusions.clear()
        assertEquals(region, snapshot.items.single().regions.single())
        assertEquals(setOf("field"), snapshot.items.single().entityIds)
        assertEquals(listOf(region), snapshot.exclusions)
        assertNotNull(snapshot.items.single().renderSeed)
        assertEquals(key, snapshot.key)
    }
}
