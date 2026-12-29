package com.team.anxiang

import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.review.RectangleCoverage
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RectangleCoverageTest {
    @Test fun adjacentPartialMasksJointlyCoverTarget() {
        val target = ImageRegion(0, 0, 10, 10)
        assertTrue(RectangleCoverage.fullyCovered(target,
            listOf(ImageRegion(0, 0, 5, 10), ImageRegion(5, 0, 10, 10))))
    }

    @Test fun overlapCannotHideOnePixelGapDespiteEnoughSummedArea() {
        val target = ImageRegion(0, 0, 10, 10)
        val covers = listOf(ImageRegion(0, 0, 8, 10), ImageRegion(0, 0, 9, 10))
        assertEquals(90L, RectangleCoverage.coveredArea(target, covers))
        assertFalse(RectangleCoverage.fullyCovered(target, covers))
    }

    @Test fun outlyingMasksAreIntersectedAndTouchingEdgesDoNotCover() {
        val target = ImageRegion(2, 2, 4, 4)
        assertFalse(RectangleCoverage.fullyCovered(target, listOf(ImageRegion(4, 2, 6, 4))))
        assertTrue(RectangleCoverage.fullyCovered(target, listOf(ImageRegion(0, 0, 10, 10))))
        assertEquals(0L, RectangleCoverage.coveredArea(target, emptyList()))
    }

    @Test fun largeAreasUseLongWithoutIntegerOverflow() {
        val r = ImageRegion(0, 0, Int.MAX_VALUE, Int.MAX_VALUE)
        assertEquals(Int.MAX_VALUE.toLong() * Int.MAX_VALUE, RectangleCoverage.unionArea(listOf(r, r)))
    }

    @Test fun thousandRandomCasesMatchIndependentPixelEnumeration() {
        val rng = Random(20261229)
        fun rectangle(): ImageRegion {
            val x = rng.nextInt(12)
            val y = rng.nextInt(12)
            return ImageRegion(x, y, rng.nextInt(x + 1, 14), rng.nextInt(y + 1, 14))
        }
        repeat(1000) {
            val target = rectangle()
            val covers = List(rng.nextInt(12)) { rectangle() }
            var expectedCovered = 0L
            var expectedUnion = 0L
            for (y in 0 until 14) for (x in 0 until 14) {
                val covered = covers.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
                if (covered) {
                    expectedUnion++
                    if (x >= target.left && x < target.right && y >= target.top && y < target.bottom)
                        expectedCovered++
                }
            }
            assertEquals(expectedUnion, RectangleCoverage.unionArea(covers))
            assertEquals(expectedCovered, RectangleCoverage.coveredArea(target, covers))
            assertEquals(expectedCovered == RectangleCoverage.area(target), RectangleCoverage.fullyCovered(target, covers))
        }
    }
}
