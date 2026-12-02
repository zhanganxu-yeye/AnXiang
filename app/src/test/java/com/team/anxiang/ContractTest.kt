package com.team.anxiang

import com.team.anxiang.data.model.*
import org.junit.Assert.*
import org.junit.Test

class ContractTest {
    @Test fun rotatedAndMirroredDimensions() {
        val raw = PixelSize(80, 120)
        for (orientation in ImageOrientation.entries) {
            val expected = if (orientation.exif in 5..8) PixelSize(120, 80) else raw
            assertEquals(expected, orientation.uprightSize(raw))
        }
    }

    @Test fun clipsAtExclusiveEdge() {
        val size = PixelSize(80, 120)
        assertEquals(ImageRegion(79, 119, 80, 120), ImageRegion(79, 119, 92, 140).clippedTo(size))
        assertNull(ImageRegion(80, 10, 92, 11).clippedTo(size))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTransparentMask() {
        RedactionItem("mask", listOf(ImageRegion(1, 2, 3, 4)), colorArgb = 0x55000000)
    }

    @Test fun sampleFieldRetainsBothOccurrences() {
        val spans = listOf(
            OcrSpan("a", "演示市", ImageRegion(8, 12, 60, 30), 0, "synthetic"),
            OcrSpan("b", "演示市", ImageRegion(8, 90, 60, 108), 1, "synthetic"),
        )
        val field = FieldEntity(
            "city", "演示市", "演示市", FieldType.REGION, null,
            spans.map { it.id }.toSet(), spans.map { it.region }, "合成地区标签示例", EvidenceStatus.SUPPORTED,
        )
        assertEquals(setOf("a", "b"), field.sourceSpanIds)
        assertEquals(2, field.regions.size)
    }
}
