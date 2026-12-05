package com.team.anxiang

import com.team.anxiang.data.Outcome
import com.team.anxiang.data.model.*
import com.team.anxiang.entity.RuleEntityExtractor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RuleEntityExtractorTest {
    @Test fun keepsOriginalEvidenceAndMasksOnlySeparateValueBox() = runBlocking {
        val label = span("label", "电话", 20, 50, 0)
        val value = span("phone", "１３８****５６７８", 145, 39, 1)
        val fields = extract(label, value, span("name", "收件人：小安", 20, 92, 2))
        val phone = fields.first()
        assertEquals(FieldType.PHONE, phone.type)
        assertEquals("138****5678", phone.normalizedValue)
        assertTrue(phone.rawText.contains(value.rawText))
        assertEquals(setOf(label.id, value.id), phone.sourceSpanIds)
        assertEquals(listOf(value.region), phone.regions)
        assertEquals(FieldType.NAME, fields.last().type)
    }

    @Test fun leavesUnlabeledNamesAndOrderNumbersForReview() = runBlocking {
        val fields = extract(span("logo", "人", 20, 30, 0), span("number", "1245784329", 20, 80, 1))
        assertTrue(fields.all { it.status == EvidenceStatus.NEEDS_REVIEW && it.type == FieldType.UNKNOWN })
    }

    private suspend fun extract(vararg spans: OcrSpan) =
        (RuleEntityExtractor().extract(spans.toList()) as Outcome.Success).value

    private fun span(id: String, text: String, left: Int, top: Int, order: Int) =
        OcrSpan(id, text, ImageRegion(left, top, left + 95, top + 27), order, "test")
}
