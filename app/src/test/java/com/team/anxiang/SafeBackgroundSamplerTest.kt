package com.team.anxiang

import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.PixelSize
import com.team.anxiang.sampling.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class SafeBackgroundSamplerTest {
    private val size = PixelSize(240, 200)
    private val target = ImageRegion(80, 80, 160, 110)
    private val lightness = Lightness { (it and 255) * 100.0 / 255 }
    private fun index(regions: List<ImageRegion> = listOf(target)) = SamplingExclusions.build(size, regions)!!

    @Test fun whiteAndDarkBackgroundsProvideOpaqueSamplesFromMultipleSides() {
        for (color in listOf(0xFFFFFFFF.toInt(), 0xFF101010.toInt())) {
            val result = SafeBackgroundSampler(size, PixelReader { _, _ -> color }, lightness, index()).around(target)
            assertTrue(result is BackgroundSampling.Ready)
            val samples = (result as BackgroundSampling.Ready).samples
            assertTrue(samples.size in 32..512)
            assertTrue(samples.map { it.side }.distinct().size >= 2)
            assertTrue(samples.all { it.argb == color })
        }
    }

    @Test fun auditorRejectsAnyReadOfTextCodeDisabledMaskOrDeletedHistory() {
        val forbidden = listOf(target, ImageRegion(70, 60, 180, 72), ImageRegion(30, 60, 60, 140),
            ImageRegion(180, 75, 220, 120), ImageRegion(65, 120, 175, 130))
        val exclusions = index(forbidden)
        var reads = 0
        val reader = PixelReader { x, y ->
            assertTrue(x in 0 until size.width && y in 0 until size.height)
            assertFalse(forbidden.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom })
            reads++
            0xFFFFFFFF.toInt()
        }
        val result = SafeBackgroundSampler(size, reader, lightness, exclusions).around(target)
        assertTrue(result is BackgroundSampling.Ready)
        assertTrue(reads > 0)
    }

    @Test fun fullyExcludedImageReadsZeroPixelsAndStopsWithCandidateBudget() {
        var reads = 0
        val budget = SamplingBudget()
        val sampler = SafeBackgroundSampler(size, PixelReader { _, _ -> reads++; 0 }, lightness,
            index(listOf(ImageRegion(0, 0, size.width, size.height))), budget)
        repeat(20) { assertTrue(sampler.around(target) is BackgroundSampling.Fallback) }
        assertEquals(0, reads)
        assertEquals(65536, budget.checked)
    }

    @Test fun edgeChangesAndTransparencyAreRejected() {
        for (reader in listOf(PixelReader { x, _ -> if (x % 2 == 0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() },
            PixelReader { _, _ -> 0xAAFFFFFF.toInt() })) {
            val result = SafeBackgroundSampler(size, reader, lightness, index()).around(target)
            assertEquals(BackgroundSampling.Fallback(SamplingFallback.INSUFFICIENT_BACKGROUND), result)
        }
    }

    @Test fun imageBoundaryAndOneSidedBackgroundCannotInventReliableSamples() {
        val corner = ImageRegion(0, 0, 230, 200)
        val result = SafeBackgroundSampler(size, PixelReader { x, y ->
            assertTrue(x in 0 until size.width && y in 0 until size.height)
            0xFFFFFFFF.toInt()
        }, lightness, index(listOf(corner))).around(corner)
        assertTrue(result is BackgroundSampling.Fallback)
    }

    @Test fun secondRingFindsBackgroundBehindDenseFirstRing() {
        val covered = listOf(ImageRegion(65, 65, 175, 125))
        val result = SafeBackgroundSampler(size, PixelReader { _, _ -> 0xFFFFFFFF.toInt() }, lightness, index(covered)).around(target)
        assertTrue(result is BackgroundSampling.Ready)
    }

    @Test fun manualSelectionMustNotIntersectExclusionsBeforeAnyRead() {
        var reads = 0
        val sampler = SafeBackgroundSampler(size, PixelReader { _, _ -> reads++; 0xFFFFFFFF.toInt() }, lightness, index())
        assertEquals(BackgroundSampling.Fallback(SamplingFallback.UNSAFE_SELECTION), sampler.selected(target))
        assertEquals(0, reads)
        val valid = sampler.selected(ImageRegion(10, 10, 45, 45))
        assertTrue(valid is BackgroundSampling.Ready)
        assertTrue(reads > 0)
    }

    @Test fun manualSelectionNeighborFeaturesAlsoRespectExclusions() {
        val block = ImageRegion(48, 10, 80, 80)
        val forbidden = index(listOf(block))
        var reads = 0
        val result = SafeBackgroundSampler(size, PixelReader { x, y ->
            assertFalse(x >= block.left && x < block.right && y >= block.top && y < block.bottom)
            reads++; 0xFFFFFFFF.toInt()
        }, lightness, forbidden).selected(ImageRegion(10, 10, 46, 45))
        assertTrue(result is BackgroundSampling.Ready)
        assertTrue(reads > 0)
    }

    @Test fun sampleBudgetIsSharedByAllMasks() {
        val budget = SamplingBudget()
        val sampler = SafeBackgroundSampler(size, PixelReader { _, _ -> 0xFFFFFFFF.toInt() }, lightness, index(), budget)
        var fallback = false
        repeat(100) { if (sampler.around(target) is BackgroundSampling.Fallback) fallback = true }
        assertTrue(fallback)
        assertTrue(budget.accepted <= 16384)
        assertTrue(budget.checked <= 65536)
    }

    @Test fun cancellationStopsBeforeReadingPixels() {
        var reads = 0
        try {
            SafeBackgroundSampler(size, PixelReader { _, _ -> reads++; 0 }, lightness, index(),
                checkCancelled = { throw java.util.concurrent.CancellationException() }).around(target)
            fail("Expected cancellation")
        } catch (_: java.util.concurrent.CancellationException) { assertEquals(0, reads) }
    }

    @Test fun intervalUnionMatchesIndependentPixelOracle() {
        val random = Random(90210)
        val small = PixelSize(40, 40)
        repeat(40) {
            val regions = List(30) {
                val x = random.nextInt(40)
                val y = random.nextInt(40)
                ImageRegion(x, y, random.nextInt(x + 1, 42), random.nextInt(y + 1, 42))
            }
            val index = SamplingExclusions.build(small, regions, padding = 0)!!
            for (y in 0 until 40) for (x in 0 until 40) {
                val expected = x in 1..38 && y in 1..38 && regions.none {
                    it.left < x + 2 && it.right > x - 1 && it.top < y + 2 && it.bottom > y - 1
                }
                assertEquals(expected, index.allowsNeighborhood(x, y))
            }
        }
    }

    @Test fun excessiveIntervalConstructionReturnsExplicitFallbackSignal() {
        val regions = List(2000) { i -> ImageRegion(0, i, 200, i + 2001) }
        assertNull(SamplingExclusions.build(PixelSize(300, 5000), regions))
    }

    @Test fun manualHistoryOnlyGrowsAndOverflowRemainsLatched() {
        val history = ManualExclusionHistory(2)
        history.record(listOf(target))
        val revision = history.revision
        history.record(listOf(target))
        assertEquals(revision, history.revision)
        history.record(listOf(ImageRegion(1, 1, 4, 4)))
        assertEquals(2, history.snapshot().size)
        history.record(listOf(ImageRegion(5, 5, 8, 8)))
        assertTrue(history.overflow)
        val overflowRevision = history.revision
        history.record(emptyList())
        assertEquals(overflowRevision, history.revision)
        assertTrue(history.snapshot().contains(target))
    }

    @Test fun continuousFeaturesAreAuditedAndDoNotBridgeASharpPanelBoundary() {
        var reads = 0
        val sampler = SafeBackgroundSampler(size, PixelReader { x, y ->
            assertFalse(x in target.left until target.right && y in target.top until target.bottom)
            reads++
            if (x < 120) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        }, lightness, index())
        val result = sampler.around(target) as BackgroundSampling.Ready
        assertTrue(reads > 0)
        assertFalse(result.connections.any { it.side == 0 || it.side == 1 })
        assertTrue(result.samples.size <= 512)
    }
}
