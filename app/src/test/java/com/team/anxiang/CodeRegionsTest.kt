package com.team.anxiang

import com.team.anxiang.data.model.*
import com.team.anxiang.detection.*
import com.team.anxiang.review.RectangleCoverage
import com.team.anxiang.review.EditHistory
import org.junit.Assert.*
import org.junit.Test

class CodeRegionsTest {
    @Test fun tiledScansCoverLongAndLargeImagesInOriginalCoordinates() {
        for (size in listOf(PixelSize(1080, 12000), PixelSize(4000, 3000), PixelSize(40, 40))) {
            val tiles = codeTiles(size)
            assertTrue(tiles.size <= 64)
            assertTrue(tiles.all { it.right - it.left <= 1536 && it.bottom - it.top <= 1536 })
            assertTrue(RectangleCoverage.fullyCovered(ImageRegion(0, 0, size.width, size.height), tiles))
        }
    }
    @Test(expected = IllegalArgumentException::class) fun oversizedScanRefusesPartialSuccess() {
        codeTiles(PixelSize(16000, 16000))
    }
    @Test fun overlappingCodeCandidatesMergeToConservativeUnion() {
        val candidates = listOf(CodeRegion("", ImageRegion(10, 10, 110, 110), 1),
            CodeRegion("", ImageRegion(12, 11, 112, 111), 1), CodeRegion("", ImageRegion(200, 200, 250, 250), 2))
        val result = mergeCodeRegions(candidates)
        assertEquals(2, result.size)
        assertEquals(ImageRegion(10, 10, 112, 111), result[0].region)
        assertEquals(result, mergeCodeRegions(candidates.reversed()))
    }
    @Test fun protectionMarginClipsAndProducesIndependentSpatialRequirements() {
        val size = PixelSize(300, 300)
        val code = CodeRegion("one", ImageRegion(0, 0, 100, 100), 256)
        assertEquals(ImageRegion(0, 0, 105, 105), code.protection(size))
        val item = code.suggestion(size)
        assertTrue(item.entityIds.isEmpty())
        assertEquals(RedactionSource.AUTOMATIC, item.source)
        assertTrue(CodeProtectionReview.uncovered(listOf(code), size, listOf(item)).isEmpty())
        assertEquals(setOf("one"), CodeProtectionReview.uncovered(listOf(code), size, listOf(item.copy(enabled = false))))
        assertEquals(setOf("one"), CodeProtectionReview.uncovered(listOf(code), size,
            listOf(item.copy(regions = listOf(code.region)))))
    }
    @Test fun multipleManualMasksCanSatisfyCodeProtectionWithoutCodeId() {
        val size = PixelSize(300, 300)
        val code = CodeRegion("one", ImageRegion(10, 10, 30, 30), 1)
        val masks = listOf(RedactionItem("a", listOf(ImageRegion(6, 6, 20, 34))),
            RedactionItem("b", listOf(ImageRegion(20, 6, 34, 34))))
        assertTrue(CodeProtectionReview.uncovered(listOf(code), size, masks).isEmpty())
    }
    @Test fun backgroundSelectionParticipatesInUndoAndRedoWithoutFakePrivacyOperation() {
        val history = EditHistory()
        val context = ShareContext(null, null, null, ContextSource.UNKNOWN, "test")
        val selection = ImageRegion(1, 1, 30, 30)
        assertTrue(history.commit(emptyList(), context, selection))
        assertTrue(history.current.overrides.isEmpty())
        assertEquals(selection, history.current.backgroundSelection)
        assertTrue(history.undo())
        assertNull(history.current.backgroundSelection)
        assertTrue(history.redo())
        assertEquals(selection, history.current.backgroundSelection)
    }
    @Test fun minorDetectionJitterKeepsIdentityForExplicitUserChoices() {
        val previous = listOf(CodeRegion("cancelled", ImageRegion(10, 10, 50, 50), 1))
        val next = listOf(CodeRegion("jitter", ImageRegion(11, 12, 51, 52), 1),
            CodeRegion("new", ImageRegion(100, 100, 150, 150), 1))
        val result = retainCodeIdentities(previous, next)
        assertEquals(listOf("cancelled", "new"), result.map { it.id })
        assertEquals(next.map { it.region }, result.map { it.region })
    }
}
